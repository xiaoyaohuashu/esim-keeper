package im.angry.openeuicc.keeper

import android.content.Context
import android.content.res.ColorStateList
import android.view.View
import android.widget.CompoundButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.color.MaterialColors
import im.angry.easyeuicc.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate
import im.angry.openeuicc.common.R as CommonR

private const val URGENT_DAYS = 7

private val LOGO_COLORS = intArrayOf(
    0xFF546E7A.toInt(), 0xFF6D4C41.toInt(), 0xFFAD1457.toInt(), 0xFF673AB7.toInt(), 0xFFC62828.toInt(),
    0xFF1565C0.toInt(), 0xFF00838F.toInt(), 0xFF2E7D32.toInt(), 0xFFBF360C.toInt()
)

/**
 * Binds everything but the name and the switch. [iccid] is null if the card reported an invalid one.
 * Views are recycled, so every property that depends on the record must be set on every call.
 */
fun bindKeeperCard(
    card: View,
    state: KeeperState,
    iccid: String?,
    providerName: String,
    today: LocalDate,
    onEdit: () -> Unit,
    onRenew: (KeeperRecord) -> Unit,
    onError: () -> Unit
) {
    val context = card.context
    val flag = card.requireViewById<TextView>(R.id.keeper_flag)
    val badge = card.requireViewById<TextView>(R.id.keeper_method_badge)
    val provider = card.requireViewById<TextView>(CommonR.id.provider)
    val primary = card.requireViewById<TextView>(R.id.keeper_primary)
    val status = card.requireViewById<TextView>(R.id.keeper_status)
    val expiryRow = card.requireViewById<View>(CommonR.id.profile_extra)

    listOf(
        CommonR.id.name, R.id.keeper_item_name, R.id.keeper_method_badge, CommonR.id.state,
        R.id.keeper_status, R.id.keeper_remaining, R.id.keeper_renew
    ).forEach { card.findViewById<TextView>(it)?.embolden() }

    val usable = iccid != null && state !is KeeperState.Loading
    val record = (state as? KeeperState.Ready)?.records?.find { it.iccid == iccid }
    val expiry = record?.expiry
    val phone = record?.let { recognizePhone(it.phone, it.iccid) }
    val region = iccid?.let { esimRegion(phone, it) }

    flag.isVisible = region != null
    flag.text = region?.let { flagEmoji(it) }
    badge.isVisible = record?.method != null
    record?.method?.let { badge.setText(it.label) }

    bindLogo(card.requireViewById(R.id.keeper_logo), providerName)
    provider.text = listOfNotNull(providerName.trim().ifEmpty { null }, region?.let { countryName(it) })
        .joinToString(" · ")
    provider.isVisible = provider.text.isNotEmpty()

    primary.isVisible = record != null
    primary.text = record?.let { (phone?.text ?: it.phone).ifEmpty { context.getString(R.string.keeper_no_phone) } }
    primary.setCompoundDrawablesRelativeWithIntrinsicBounds(
        if (record?.phone.isNullOrEmpty()) 0 else R.drawable.ic_keeper_phone, 0, 0, 0
    )
    status.isVisible = usable && expiry == null
    status.text = when {
        state is KeeperState.Error -> context.getString(R.string.keeper_error)
        record == null -> context.getString(R.string.keeper_set_up)
        record.cycleDays == null -> context.getString(R.string.keeper_no_expiry)
        else -> context.getString(R.string.keeper_cycle_days, record.cycleDays)
    }
    card.requireViewById<View>(R.id.keeper_divider_1).isVisible =
        provider.isVisible && (primary.isVisible || status.isVisible)
    card.requireViewById<View>(R.id.keeper_divider_2).isVisible = primary.isVisible && status.isVisible

    expiryRow.isVisible = expiry != null
    if (record != null && expiry != null) bindExpiryRow(expiryRow, record, expiry, today, onRenew)

    card.setOnClickListener { if (state is KeeperState.Error) onError() else onEdit() }
    // Setting a listener makes it clickable, so this has to come last
    card.isClickable = usable
}

private fun bindExpiryRow(
    row: View, record: KeeperRecord, expiry: LocalDate, today: LocalDate, onRenew: (KeeperRecord) -> Unit
) {
    val context = row.context
    val remaining = row.requireViewById<TextView>(R.id.keeper_remaining)
    val days = remainingDays(expiry, today)
    remaining.text = when {
        days > 0 -> context.getString(R.string.keeper_remaining, days)
        days == 0L -> context.getString(R.string.keeper_today)
        else -> context.getString(R.string.keeper_expired, -days)
    }
    val color = if (days <= URGENT_DAYS) MaterialColors.getColor(row, androidx.appcompat.R.attr.colorError)
    else context.getColor(R.color.keeper_ok)
    remaining.setTextColor(color)
    TextViewCompat.setCompoundDrawableTintList(remaining, ColorStateList.valueOf(color))

    row.requireViewById<TextView>(R.id.keeper_cycle_text).text =
        context.getString(R.string.keeper_expiry_cycle, record.cycleDays)
    row.requireViewById<TextView>(R.id.keeper_expiry_text).text =
        context.getString(R.string.keeper_expiry_date, expiry.toString())
    row.requireViewById<View>(R.id.keeper_renew).setOnClickListener { onRenew(record) }
}

/** If there's no logo of the provider, its initial, always in the same color for the same [name]. */
private fun bindLogo(logo: TextView, name: String) {
    val known = providerLogo(name)
    logo.text = if (known != null) null else name.firstOrNull { it.isLetterOrDigit() }?.uppercase()
    logo.isVisible = known != null || logo.text.isNotEmpty()
    logo.setBackgroundResource(known ?: R.drawable.keeper_logo)
    logo.backgroundTintList =
        if (known != null) null else ColorStateList.valueOf(LOGO_COLORS[name.hashCode().mod(LOGO_COLORS.size)])
}

/** The switch only shows what the card has reported. Tapping it calls [onTap] and doesn't move it. */
fun bindKeeperSwitch(card: View, name: String, enabled: Boolean, onTap: () -> Unit) {
    card.requireViewById<View>(CommonR.id.state).isActivated = enabled
    card.requireViewById<CompoundButton>(R.id.keeper_switch).isChecked = enabled
    val area = card.requireViewById<View>(R.id.keeper_switch_area)
    area.contentDescription =
        card.context.getString(if (enabled) R.string.keeper_switch_is_on else R.string.keeper_switch_is_off, name)
    area.setOnClickListener { onTap() }
}

/**
 * Calls [onConfirm] only if the user agrees, and never if [name] is in use but must not be disabled.
 * [activeName] is the eSIM that turning on [name] would turn off, if there is one.
 */
fun Context.confirmSwitch(
    name: String, enabled: Boolean, activeName: String?, canDisable: Boolean, onConfirm: () -> Unit
) {
    val dialog = AlertDialog.Builder(this, CommonR.style.AlertDialogTheme)
    if (enabled && !canDisable) {
        dialog.setTitle(R.string.keeper_switch_refused_title)
            .setMessage(R.string.keeper_switch_refused)
            .setPositiveButton(android.R.string.ok, null)
            .show()
        return
    }
    val message = when {
        enabled -> getString(R.string.keeper_switch_off)
        activeName != null -> getString(R.string.keeper_switch_on_replacing, activeName)
        else -> getString(R.string.keeper_switch_on)
    }
    dialog.setTitle(getString(if (enabled) R.string.keeper_switch_off_title else R.string.keeper_switch_on_title, name))
        .setMessage(message)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(android.R.string.ok) { _, _ -> onConfirm() }
        .show()
}

val KeepMethod.label
    get() = when (this) {
        KeepMethod.TOP_UP -> R.string.keeper_method_top_up
        KeepMethod.USAGE -> R.string.keeper_method_usage
    }

fun FragmentActivity.confirmRenew(record: KeeperRecord) {
    val expiry = record.expiry ?: return
    val newExpiry = renewedExpiry(expiry, record.cycleDays ?: return, LocalDate.now())
    AlertDialog.Builder(this, CommonR.style.AlertDialogTheme)
        .setTitle(R.string.keeper_renew)
        .setMessage(getString(R.string.keeper_renew_message, record.name, expiry.toString(), newExpiry.toString()))
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(android.R.string.ok) { _, _ ->
            val context = applicationContext
            lifecycleScope.launch {
                context.reportingErrors {
                    context.showSaveResult(keeperRepository.renew(record.iccid, expiry, newExpiry))
                }
            }
        }
        .show()
}

fun Context.showSaveResult(result: SaveResult, usesCalendar: Boolean = true) {
    val resId = when {
        !usesCalendar || result == SaveResult.OK -> R.string.keeper_saved
        result == SaveResult.CALENDAR_OFF -> R.string.keeper_saved_calendar_off
        else -> R.string.keeper_saved_calendar_failed
    }
    Toast.makeText(this, resId, Toast.LENGTH_LONG).show()
}

/** Returns whether [block] succeeded. The user is told why if it didn't. */
suspend fun Context.reportingErrors(block: suspend () -> Unit): Boolean = try {
    block()
    true
} catch (e: CancellationException) {
    throw e
} catch (e: KeeperException) {
    Toast.makeText(this, e.message, Toast.LENGTH_LONG).show()
    false
} catch (_: Exception) {
    Toast.makeText(this, R.string.keeper_failed, Toast.LENGTH_LONG).show()
    false
}

/** [bytes] is null if it couldn't be read; some cards report zero instead of not supporting it. */
fun freeSpaceText(context: Context, bytes: Int?): String =
    if (bytes == null || bytes <= 0) context.getString(R.string.keeper_free_space_unknown)
    else context.getString(R.string.keeper_free_space, bytes / 1024)
