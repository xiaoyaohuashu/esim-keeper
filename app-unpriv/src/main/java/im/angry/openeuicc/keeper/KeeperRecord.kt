package im.angry.openeuicc.keeper

import java.time.LocalDate

/** What has to be done in every cycle to keep the number. [key] is how it is stored. */
enum class KeepMethod(val key: String) {
    TOP_UP("topUp"),
    USAGE("usage")
}

/** User-maintained information about one eSIM. Contains personal data, so never log an instance of this. */
data class KeeperRecord(
    val iccid: String,
    val name: String,
    val phone: String,
    val expiry: LocalDate?,
    val cycleDays: Int?,
    val deleteProtected: Boolean = true,
    val method: KeepMethod? = null
)

/** [message] is shown to the user. It must never contain user data, and must not carry a cause that does. */
class KeeperException(message: String) : Exception(message)

const val MAX_RECORDS = 100
const val MAX_CYCLE_DAYS = 3650
const val MAX_NAME_LENGTH = 50
const val MAX_PHONE_LENGTH = 32

private val ICCID_PATTERN = Regex("^[0-9]{18,20}$")

/** Returns null if [raw] is not a valid ICCID. Padding (`F`) at the end is removed. */
fun normalizeIccid(raw: String): String? =
    raw.filterNot { it.isWhitespace() }.trimEnd('F', 'f').takeIf { ICCID_PATTERN.matches(it) }

fun KeeperRecord.validated(): KeeperRecord {
    val record = copy(
        iccid = normalizeIccid(iccid) ?: throw KeeperException("ICCID 应为 18–20 位数字"),
        name = name.trim(),
        phone = phone.trim()
    )
    if (record.name.isEmpty() || record.name.length > MAX_NAME_LENGTH)
        throw KeeperException("名称应为 1–$MAX_NAME_LENGTH 个字")
    if (record.phone.length > MAX_PHONE_LENGTH)
        throw KeeperException("手机号码太长")
    if (record.cycleDays != null && record.cycleDays !in 1..MAX_CYCLE_DAYS)
        throw KeeperException("周期应为 1–$MAX_CYCLE_DAYS 天")
    if (record.expiry != null && record.expiry.year !in 2000..2100)
        throw KeeperException("到期日不正确")
    if (record.expiry != null && record.cycleDays == null)
        throw KeeperException("请填写周期天数")
    return record
}
