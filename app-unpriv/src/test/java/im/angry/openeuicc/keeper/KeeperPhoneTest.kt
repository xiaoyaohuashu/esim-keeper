package im.angry.openeuicc.keeper

import im.angry.easyeuicc.R
import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class KeeperPhoneTest {
    private val malaysian = "8960000000000000001"
    private val philippine = "8963000000000000001"

    private fun check(raw: String, text: String, country: String, iccid: String = "") =
        assertEquals(raw, text to country, recognizePhone(raw, iccid)?.let { it.text to it.country })

    @Test
    fun `calling code gives the country`() {
        check("+639171234567", "+63 9171234567", "菲律宾")
        check("+60 12-345 6789", "+60 123456789", "马来西亚")
        check("+85251234567", "+852 51234567", "香港")
        check("+8613800138000", "+86 13800138000", "中国")
        check("+447400123456", "+44 7400123456", "英国")
        check("\u202a+639171234567\u202c", "+63 9171234567", "菲律宾")
    }

    @Test
    fun `countries sharing a calling code are told apart`() {
        check("+12012010123", "+1 2012010123", "美国")
        check("+15062345678", "+1 5062345678", "加拿大")
    }

    @Test
    fun `plus sign may be missing`() {
        check("639171234567", "+63 9171234567", "菲律宾")
        check("639171234567", "+63 9171234567", "菲律宾", philippine)
        check("00639171234567", "+63 9171234567", "菲律宾", malaysian)
        check("85251234567", "+852 51234567", "香港", malaysian)
    }

    @Test
    fun `local numbers use the country of the eSIM`() {
        check("09171234567", "+63 9171234567", "菲律宾", philippine)
        check("012-345 6789", "+60 123456789", "马来西亚", malaysian)
        check("51234567", "+852 51234567", "香港", "8985200000000000001")
    }

    @Test
    fun `numbers saved by 0_3_0 with more spaces are rewritten`() {
        check("+63 917 123 4567", "+63 9171234567", "菲律宾")
    }

    @Test
    fun `anything else is left alone`() {
        for (raw in listOf("", "+", "abc", "+63", "+6391712", "123", "+999123456789", "09171234567"))
            assertEquals(raw, null, recognizePhone(raw, ""))
    }

    @Test
    fun `flag of an eSIM`() {
        assertEquals("🇭🇰", flagEmoji("HK"))
        assertEquals("中国", countryName("CN"))
        assertEquals("HK", esimRegion(recognizePhone("+85251234567", ""), philippine))
        assertEquals("PH", esimRegion(null, philippine))
        // Shared by several countries, or not a country at all
        for (prefix in listOf("8901", "8970")) assertEquals(null, esimRegion(null, prefix + "0".repeat(15)))
        assertEquals(null, esimRegion(RecognizedPhone("+800 12345678", "世界", "001"), philippine))
    }

    @Test
    fun `logo of a provider`() {
        val logos = mapOf(
            "Maxis" to R.drawable.keeper_logo_maxis, " club sim " to R.drawable.keeper_logo_club,
            "DITO Telecommunity" to R.drawable.keeper_logo_dito, "Smart" to R.drawable.keeper_logo_smart,
            "SmarTone" to R.drawable.keeper_logo_smartone, "CelcomDigi" to R.drawable.keeper_logo_celcomdigi,
            "O2-UK" to R.drawable.keeper_logo_o2, "中国移动香港" to R.drawable.keeper_logo_chinamobile,
            "China Mobile HK" to R.drawable.keeper_logo_chinamobile, "LG U+" to R.drawable.keeper_logo_lgu,
            "Australia SIM" to null, "Eesti" to null, "M1ndful" to null, "Other" to null, "" to null
        )
        for ((name, logo) in logos) assertEquals(name, logo, providerLogo(name))
    }
}
