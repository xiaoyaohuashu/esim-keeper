package im.angry.openeuicc.keeper

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.DateTimeException
import java.time.LocalDate

private const val BACKUP_FORMAT = "esim-keeper"
private const val BACKUP_VERSION = 1

fun encodeStore(records: List<KeeperRecord>): String =
    encodeRecords(records, withProtection = true).toString()

/** Null means nothing has ever been stored; anything unreadable throws, so it can't be mistaken for that. */
fun decodeStore(raw: String?): List<KeeperRecord> =
    if (raw == null) emptyList() else decoding("记录数据已损坏") { decodeRecords(JSONArray(raw)) }

/** Protection is left out on purpose: importing a file must not be able to turn it off. */
fun encodeBackup(records: List<KeeperRecord>): String = JSONObject()
    .put("format", BACKUP_FORMAT)
    .put("version", BACKUP_VERSION)
    .put("records", encodeRecords(records, withProtection = false))
    .toString(2)

fun decodeBackup(raw: String): List<KeeperRecord> = decoding("备份文件格式不正确") {
    val root = JSONObject(raw)
    if (root.getString("format") != BACKUP_FORMAT) throw KeeperException("这不是本 App 的备份文件")
    if (root.getInt("version") != BACKUP_VERSION) throw KeeperException("不支持这个版本的备份文件")
    decodeRecords(root.getJSONArray("records")).map { it.copy(deleteProtected = true) }
}

/** Imported records replace local ones with the same ICCID, but local protection settings always win. */
fun mergeImport(local: List<KeeperRecord>, imported: List<KeeperRecord>): List<KeeperRecord> {
    val merged = local.associateByTo(LinkedHashMap()) { it.iccid }
    for (record in imported) {
        merged[record.iccid] =
            record.copy(deleteProtected = merged[record.iccid]?.deleteProtected ?: true)
    }
    return merged.values.toList().checkedSize()
}

fun List<KeeperRecord>.checkedSize(): List<KeeperRecord> {
    if (size > MAX_RECORDS) throw KeeperException("最多只能保存 $MAX_RECORDS 条记录")
    return this
}

private fun encodeRecords(records: List<KeeperRecord>, withProtection: Boolean) = JSONArray().apply {
    for (record in records) {
        val item = JSONObject()
            .put("iccid", record.iccid)
            .put("name", record.name)
            .put("phone", record.phone)
            .put("expiry", record.expiry?.toString() ?: JSONObject.NULL)
            .put("cycleDays", record.cycleDays ?: JSONObject.NULL)
            .put("method", record.method?.key ?: JSONObject.NULL)
        if (withProtection) item.put("deleteProtected", record.deleteProtected)
        put(item)
    }
}

private fun decodeRecords(array: JSONArray): List<KeeperRecord> {
    val records = List(array.length()) { index ->
        val item = array.getJSONObject(index)
        KeeperRecord(
            iccid = item.getString("iccid"),
            name = item.getString("name"),
            phone = if (item.isNull("phone")) "" else item.getString("phone"),
            expiry = if (item.isNull("expiry")) null else LocalDate.parse(item.getString("expiry")),
            cycleDays = if (item.isNull("cycleDays")) null else item.getInt("cycleDays"),
            deleteProtected = item.opt("deleteProtected") != false,
            // Missing in data written before 0.2.0
            method = if (item.isNull("method")) null else item.getString("method").let { key ->
                KeepMethod.entries.find { it.key == key } ?: throw JSONException("method")
            }
        ).validated()
    }
    if (records.distinctBy { it.iccid }.size != records.size) throw KeeperException("数据中有重复的 ICCID")
    return records.checkedSize()
}

// Parser exceptions quote the input, which may then end up in logcat. Replace them entirely.
private inline fun <T> decoding(message: String, block: () -> T): T = try {
    block()
} catch (_: JSONException) {
    throw KeeperException(message)
} catch (_: DateTimeException) {
    throw KeeperException(message)
}
