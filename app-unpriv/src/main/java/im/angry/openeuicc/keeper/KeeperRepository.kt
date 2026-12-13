package im.angry.openeuicc.keeper

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import im.angry.openeuicc.OpenEuiccApplication
import im.angry.openeuicc.di.UnprivilegedAppContainer
import im.angry.openeuicc.util.displayName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.typeblog.lpac_jni.LocalProfileInfo
import java.time.LocalDate

internal val RECORDS = stringPreferencesKey("records")
internal val CALENDAR_ENABLED = booleanPreferencesKey("calendar_enabled")
internal val CALENDAR_DIRTY = booleanPreferencesKey("calendar_dirty")
internal val CALENDAR_LAYOUT = intPreferencesKey("calendar_layout")

/** Increase whenever events are written differently, so that existing ones are rewritten after an update. */
internal const val CURRENT_CALENDAR_LAYOUT = 3

private val Context.keeperStore: DataStore<Preferences> by preferencesDataStore(
    name = "keeper",
    // Deliberately not valid JSON: a damaged file must show up as an error, not as an empty list
    corruptionHandler = ReplaceFileCorruptionHandler { preferencesOf(RECORDS to "corrupted") }
)

val Context.keeperRepository: KeeperRepository
    get() = ((applicationContext as OpenEuiccApplication).appContainer as UnprivilegedAppContainer).keeperRepository

sealed interface KeeperState {
    data object Loading : KeeperState
    data object Error : KeeperState
    data class Ready(
        val records: List<KeeperRecord>,
        val calendarEnabled: Boolean,
        val calendarDirty: Boolean
    ) : KeeperState
}

/** Null as well while records are unavailable. */
fun KeeperState.recordOf(iccid: String): KeeperRecord? {
    val normalized = normalizeIccid(iccid) ?: return null
    return (this as? KeeperState.Ready)?.records?.find { it.iccid == normalized }
}

/** There's only one name: the one in the record, or the one on the card if there's no record. */
fun KeeperState.nameOf(profile: LocalProfileInfo): String = recordOf(profile.iccid)?.name ?: profile.displayName

/** Everything is protected by default, including profiles without a record and while records are unavailable. */
fun KeeperState.allowsDeleting(iccid: String): Boolean = recordOf(iccid)?.deleteProtected == false

/** The records are saved in all of these cases; they only differ in what happened to the calendar. */
enum class SaveResult { OK, CALENDAR_OFF, CALENDAR_FAILED }

class KeeperRepository(
    context: Context,
    private val store: DataStore<Preferences> = context.keeperStore
) {
    companion object {
        private const val TAG = "KeeperRepository"
        private const val RETRY_DELAY_MILLIS = 2000L
    }

    val calendar = KeeperCalendar(context)

    private val mutex = Mutex()

    val state: StateFlow<KeeperState> = store.data
        .map { it.toState() }
        .retryWhen { _, _ ->
            emit(KeeperState.Error)
            delay(RETRY_DELAY_MILLIS)
            true
        }
        .stateIn(CoroutineScope(SupervisorJob() + Dispatchers.IO), SharingStarted.Eagerly, KeeperState.Loading)

    /** Replaces the record at [originalIccid], or adds a new one if there is none. */
    suspend fun upsert(originalIccid: String?, record: KeeperRecord) = update { records ->
        val validated = record.validated()
        val index = records.indexOfFirst { it.iccid == (originalIccid ?: validated.iccid) }
        if (records.withIndex().any { (i, it) -> i != index && it.iccid == validated.iccid })
            throw KeeperException("这个 ICCID 已经有记录了")
        if (index == -1) (records + validated).checkedSize()
        else records.toMutableList().also { it[index] = validated }
    }

    /** [expected] is the expiry date the user has seen, so that tapping twice doesn't renew twice. */
    suspend fun renew(iccid: String, expected: LocalDate, newExpiry: LocalDate) = update { records ->
        if (records.none { it.iccid == iccid && it.expiry == expected })
            throw KeeperException("记录已变化，请重试")
        records.map { if (it.iccid == iccid) it.copy(expiry = newExpiry).validated() else it }
    }

    suspend fun deleteRecord(iccid: String) = update { records ->
        records.filterNot { it.iccid == iccid }
    }

    /** With [overwriteCorrupt], unreadable existing data is replaced. Readable data is always merged. */
    suspend fun importRecords(imported: List<KeeperRecord>, overwriteCorrupt: Boolean) = locked {
        store.edit { prefs ->
            val local = try {
                decodeStore(prefs[RECORDS])
            } catch (e: KeeperException) {
                if (!overwriteCorrupt) throw e
                emptyList()
            }
            prefs.putRecords(mergeImport(local, imported))
        }
        syncCalendar()
    }

    suspend fun setCalendarEnabled(enabled: Boolean) = locked {
        if (!enabled && calendar.hasPermission()) calendar.deleteCalendar()
        store.edit {
            it[CALENDAR_ENABLED] = enabled
            it[CALENDAR_DIRTY] = true
        }
        syncCalendar()
    }

    /** Writes pending changes to the calendar, e.g. after permission was granted or an earlier failure. */
    suspend fun syncIfNeeded() = locked { syncCalendar() }

    private suspend fun update(transform: (List<KeeperRecord>) -> List<KeeperRecord>) = locked {
        store.edit { prefs -> prefs.putRecords(transform(decodeStore(prefs[RECORDS]))) }
        syncCalendar()
    }

    private fun MutablePreferences.putRecords(records: List<KeeperRecord>) {
        this[RECORDS] = encodeStore(records)
        this[CALENDAR_DIRTY] = true
    }

    private suspend fun locked(block: suspend () -> SaveResult): SaveResult =
        withContext(NonCancellable + Dispatchers.IO) { mutex.withLock { block() } }

    private suspend fun syncCalendar(): SaveResult = try {
        val state = store.data.first().toState()
        when {
            state !is KeeperState.Ready -> SaveResult.CALENDAR_FAILED
            !state.calendarEnabled || !calendar.hasPermission() -> SaveResult.CALENDAR_OFF
            !state.calendarDirty -> SaveResult.OK
            else -> {
                calendar.rewriteAll(state.records)
                store.edit {
                    it[CALENDAR_DIRTY] = false
                    it[CALENDAR_LAYOUT] = CURRENT_CALENDAR_LAYOUT
                }
                SaveResult.OK
            }
        }
    } catch (e: Exception) {
        // Only the class name, as messages from the provider may contain event data
        Log.e(TAG, "Failed to update calendar: ${e.javaClass.name}")
        SaveResult.CALENDAR_FAILED
    }

    private fun Preferences.toState(): KeeperState = try {
        KeeperState.Ready(
            records = decodeStore(this[RECORDS]),
            calendarEnabled = this[CALENDAR_ENABLED] ?: true,
            calendarDirty = this[CALENDAR_DIRTY] ?: false || this[CALENDAR_LAYOUT] != CURRENT_CALENDAR_LAYOUT
        )
    } catch (_: KeeperException) {
        KeeperState.Error
    }
}
