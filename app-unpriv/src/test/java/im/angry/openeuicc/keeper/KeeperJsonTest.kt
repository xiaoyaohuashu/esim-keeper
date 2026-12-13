package im.angry.openeuicc.keeper

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

internal const val ICCID_A = "8960000000000000001"
internal const val ICCID_B = "89630000000000000025"

internal fun record(iccid: String = ICCID_A, protected: Boolean = true, name: String = "测试卡") =
    KeeperRecord(iccid, name, "+60100000000", LocalDate.of(2027, 1, 2), 30, protected)

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class KeeperJsonTest {
    private fun item(iccid: String = ICCID_A, extra: String = ""","expiry":"2027-01-02","cycleDays":30""") =
        """{"iccid":"$iccid","name":"a","phone":""$extra}"""

    private fun backup(vararg items: String, format: String = "esim-keeper", version: Int = 1) =
        """{"format":"$format","version":$version,"records":[${items.joinToString(",")}]}"""

    @Test
    fun `method is kept, optional, and checked`() {
        val records = listOf(
            record(), record(ICCID_B).copy(method = KeepMethod.USAGE)
        )
        assertEquals(records, decodeStore(encodeStore(records)))
        assertEquals(records, decodeBackup(encodeBackup(records)))
        assertEquals(null, decodeBackup(backup(item())).single().method)
        assertThrows(KeeperException::class.java) { decodeBackup(backup(item(extra = ""","method":"x""""))) }
    }

    @Test
    fun `iccid normalization`() {
        assertEquals(ICCID_A, normalizeIccid(" 8960 0000 0000 0000 001F "))
        assertEquals(ICCID_A, normalizeIccid("${ICCID_A}f"))
        for (length in 16..22)
            assertEquals(length in 18..20, normalizeIccid("1".repeat(length)) != null)
        assertNull(normalizeIccid(""))
        assertNull(normalizeIccid("٨".repeat(19)))
        assertNull(normalizeIccid("896000000000000000A"))
    }

    @Test
    fun `store round trip`() {
        val records = listOf(record(), record(ICCID_B, protected = false).copy(phone = "", expiry = null, cycleDays = null))
        assertEquals(records, decodeStore(encodeStore(records)))
        assertEquals(emptyList<KeeperRecord>(), decodeStore(null))
    }

    @Test
    fun `protection is only off when explicitly false`() {
        for (value in listOf("", ""","deleteProtected":null""", ""","deleteProtected":"false"""", ""","deleteProtected":0"""))
            assertTrue(decodeStore("[${item(extra = value)}]").single().deleteProtected)
        assertFalse(decodeStore("[${item(extra = ""","deleteProtected":false""")}]").single().deleteProtected)
    }

    @Test
    fun `damaged data is refused without leaking it`() {
        val bad = listOf(
            "", "corrupted", "{}", "[1]", "[${item()},${item()}]", "[${item(ICCID_A.dropLast(5))}]",
            "[${item(extra = ""","expiry":"2027-01-02"""")}]",
            "[${item(extra = ""","expiry":"2027-02-30","cycleDays":30""")}]",
            "[${item(extra = ""","expiry":"2027-01-02","cycleDays":0""")}]",
            "[${item()}"
        )
        for (raw in bad) {
            val e = assertThrows(raw, KeeperException::class.java) { decodeStore(raw) }
            assertNull(e.cause)
            assertFalse(e.message!!.contains(ICCID_A.take(6)))
        }
    }

    @Test
    fun `backup round trip never carries protection`() {
        val text = encodeBackup(listOf(record(protected = false)))
        assertFalse(text.contains("deleteProtected"))
        assertEquals(listOf(record()), decodeBackup(text))
        val forged = backup(item(extra = ""","deleteProtected":false"""))
        assertTrue(decodeBackup(forged).single().deleteProtected)
    }

    @Test
    fun `foreign or oversized backups are refused`() {
        assertThrows(KeeperException::class.java) { decodeBackup(backup(item(), format = "other")) }
        assertThrows(KeeperException::class.java) { decodeBackup(backup(item(), version = 2)) }
        assertThrows(KeeperException::class.java) { decodeBackup("[]") }
        val many = Array(MAX_RECORDS + 1) { item("%019d".format(it)) }
        assertThrows(KeeperException::class.java) { decodeBackup(backup(*many)) }
        assertEquals(MAX_RECORDS, decodeBackup(backup(*many.copyOf(MAX_RECORDS).requireNoNulls())).size)
    }

    @Test
    fun `import keeps local protection and local-only records`() {
        val local = listOf(record(ICCID_A, protected = false, name = "旧"), record("1".repeat(19)))
        val merged = mergeImport(local, listOf(record(ICCID_A, name = "新"), record(ICCID_B)))
        assertEquals(listOf(record(ICCID_A, protected = false, name = "新"), local[1], record(ICCID_B)), merged)
    }
}
