package im.angry.openeuicc.keeper

import android.app.Application
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class KeeperRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(Dispatchers.IO + Job())
    private lateinit var store: DataStore<Preferences>
    private lateinit var repository: KeeperRepository

    @Before
    fun setUp() {
        store = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "test.preferences_pb") }
        repository = KeeperRepository(RuntimeEnvironment.getApplication(), store)
    }

    @After
    fun tearDown() = scope.cancel()

    private suspend fun raw() = store.data.first()[RECORDS]
    private suspend fun records() = decodeStore(raw())
    private suspend fun awaitState(predicate: (KeeperState) -> Boolean) =
        withTimeout(10_000) { repository.state.first(predicate) }

    private fun assertRefused(block: suspend () -> Unit) {
        assertThrows(KeeperException::class.java) { runBlocking { block() } }
    }

    @Test
    fun `records are saved without calendar permission and stay pending`() = runBlocking {
        assertEquals(SaveResult.CALENDAR_OFF, repository.upsert(null, record()))
        val state = awaitState { it is KeeperState.Ready && it.records.isNotEmpty() } as KeeperState.Ready
        assertEquals(listOf(record()), state.records)
        assertTrue(state.calendarEnabled && state.calendarDirty)
    }

    @Test
    fun `events written by an older version are pending`() = runBlocking {
        store.edit { it[CALENDAR_DIRTY] = false }
        assertTrue((awaitState { it is KeeperState.Ready } as KeeperState.Ready).calendarDirty)
        store.edit { it[CALENDAR_LAYOUT] = CURRENT_CALENDAR_LAYOUT }
        awaitState { it is KeeperState.Ready && !it.calendarDirty }
        Unit
    }

    @Test
    fun `upsert replaces, moves and refuses duplicates`() = runBlocking {
        repository.upsert(ICCID_A, record(name = "一"))
        repository.upsert(ICCID_A, record(name = "二"))
        assertEquals(listOf(record(name = "二")), records())
        repository.upsert(ICCID_A, record(ICCID_B))
        assertEquals(listOf(record(ICCID_B)), records())
        repository.upsert(null, record(ICCID_A))
        assertRefused { repository.upsert(ICCID_A, record(ICCID_B)) }
        assertEquals(2, records().size)
    }

    @Test
    fun `renewing twice from the same screen only counts once`() = runBlocking {
        repository.upsert(null, record())
        val old = record().expiry!!
        repository.renew(ICCID_A, old, old.plusDays(30))
        assertRefused { repository.renew(ICCID_A, old, old.plusDays(30)) }
        assertEquals(old.plusDays(30), records().single().expiry)
    }

    @Test
    fun `damaged data is only overwritten by an explicit restore`() = runBlocking {
        store.edit { it[RECORDS] = "broken" }
        awaitState { it is KeeperState.Error }
        assertRefused { repository.upsert(null, record()) }
        assertRefused { repository.deleteRecord(ICCID_A) }
        assertRefused { repository.importRecords(listOf(record()), overwriteCorrupt = false) }
        assertEquals("broken", raw())
        repository.importRecords(listOf(record()), overwriteCorrupt = true)
        assertEquals(listOf(record()), records())
    }

    @Test
    fun `restore does not drop readable records`() = runBlocking {
        repository.upsert(null, record(protected = false))
        repository.importRecords(listOf(record(ICCID_B)), overwriteCorrupt = true)
        assertEquals(listOf(record(protected = false), record(ICCID_B)), records())
    }

    @Test
    fun `calendar operations only touch our calendar and contain no personal data`() {
        val now = LocalDate.of(2026, 12, 13).atTime(13, 0).atZone(ZoneId.of("Asia/Kuala_Lumpur"))
        val events = listOf(10L, 2L).map { "卡$it" to planReminder(now.toLocalDate().plusDays(it), now)!! }
        val operations = repository.calendar.buildOperations(42, events)

        assertTrue(operations[0].isDelete)
        assertEquals(Events.CONTENT_URI, operations[0].uri)
        val inserted = operations.drop(1)
        assertTrue(inserted.all { it.isInsert })
        // First event with three reminders, second one with only one left
        assertEquals(
            listOf(Events.CONTENT_URI) + List(3) { Reminders.CONTENT_URI } + Events.CONTENT_URI + Reminders.CONTENT_URI,
            inserted.map { it.uri }
        )
        val reminderOfSecond = operations[6].resolveValueBackReferences(
            Array(6) { android.content.ContentProviderResult(android.net.Uri.parse("content://x/${100 + it}")) }, 6
        )!!
        assertEquals(105L, reminderOfSecond.getAsLong(Reminders.EVENT_ID))
        assertEquals(1440, reminderOfSecond.getAsInteger(Reminders.MINUTES))
    }
}
