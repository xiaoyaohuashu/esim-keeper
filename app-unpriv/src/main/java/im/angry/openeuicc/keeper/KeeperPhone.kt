package im.angry.openeuicc.keeper

import com.google.i18n.phonenumbers.NumberParseException
import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.google.i18n.phonenumbers.Phonenumber.PhoneNumber
import java.util.Locale

/** [text] is like `+63 9171234567`, [country] is a Chinese name, [region] is like `PH`. */
data class RecognizedPhone(val text: String, val country: String, val region: String)

private val util
    get() = PhoneNumberUtil.getInstance()

/**
 * Works offline. Returns null unless [raw] is a valid number of a known country, so it's never a guess based on
 * the calling code alone. Numbers without a calling code are taken as being from where the eSIM is.
 */
fun recognizePhone(raw: String, iccid: String): RecognizedPhone? {
    val number = raw.trim()
    if (number.none { it.isDigit() }) return null
    val digits = number.filter { it.isDigit() }
    val parsed = when {
        '+' in number || '＋' in number -> parse(number, null)
        digits.startsWith("00") -> parse("+" + digits.drop(2), null)
        else -> iccidRegion(iccid)?.let { parse(number, it) } ?: parse("+$digits", null)
    } ?: return null
    val region = util.getRegionCodeForNumber(parsed) ?: return null
    val country = countryName(region) ?: return null
    return RecognizedPhone("+${parsed.countryCode} ${util.getNationalSignificantNumber(parsed)}", country, region)
}

/** Chinese name of a region like `HK`, or null if unknown. */
fun countryName(region: String): String? {
    val name = Locale("", region).getDisplayCountry(Locale.SIMPLIFIED_CHINESE).removeSuffix("特别行政区")
    if (name.isEmpty() || name == region) return null
    return if (name == "中国") name else name.removePrefix("中国")
}

/** [region] is two letters, each of which has its own character. */
fun flagEmoji(region: String): String =
    region.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")

/**
 * The phone number is more reliable than the ICCID, where +1 and +7 are shared by several countries.
 * Numbers that belong to no country have a region like `001`, which has no flag.
 */
fun esimRegion(phone: RecognizedPhone?, iccid: String): String? =
    (phone?.region ?: iccidRegion(iccid)?.takeIf { it != "US" && it != "RU" })
        ?.takeIf { it.length == 2 && countryName(it) != null }

private fun parse(number: String, region: String?): PhoneNumber? = try {
    util.parse(number, region).takeIf { util.isValidNumber(it) }
} catch (_: NumberParseException) {
    null
}

/** An ICCID is `89` followed by the calling code of the issuer's country. */
private fun iccidRegion(iccid: String): String? {
    val issuer = normalizeIccid(iccid)?.takeIf { it.startsWith("89") }?.drop(2) ?: return null
    return (1..3).map { util.getRegionCodeForCountryCode(issuer.take(it).toInt()) }
        .firstOrNull { it != "ZZ" && it != "001" }
}
