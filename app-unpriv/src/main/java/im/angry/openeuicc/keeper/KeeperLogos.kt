package im.angry.openeuicc.keeper

import im.angry.easyeuicc.R

/** The names that cards are known to, or likely to, report for a provider. */
private val LOGOS = listOf(
    R.drawable.keeper_logo_maxis to listOf("maxis"),
    R.drawable.keeper_logo_hotlink to listOf("hotlink"),
    R.drawable.keeper_logo_celcomdigi to listOf("celcomdigi", "celcom", "digi"),
    R.drawable.keeper_logo_umobile to listOf("u mobile", "umobile"),
    R.drawable.keeper_logo_unifi to listOf("unifi"),
    R.drawable.keeper_logo_redone to listOf("redone"),
    R.drawable.keeper_logo_tunetalk to listOf("tune talk", "tunetalk"),
    R.drawable.keeper_logo_club to listOf("club", "clubsim", "the club"),
    R.drawable.keeper_logo_csl to listOf("csl"),
    R.drawable.keeper_logo_1010 to listOf("1o1o", "1010"),
    R.drawable.keeper_logo_three to listOf("3", "3hk", "three", "hutchison"),
    R.drawable.keeper_logo_smartone to listOf("smartone"),
    R.drawable.keeper_logo_chinamobile to listOf("china mobile", "cmcc", "cmhk", "cmlink", "中国移动", "中國移動"),
    R.drawable.keeper_logo_unicom to listOf("china unicom", "unicom", "cuniq", "中国联通", "中國聯通"),
    R.drawable.keeper_logo_chinatelecom to listOf("china telecom", "ctexcel", "中国电信", "中國電信"),
    R.drawable.keeper_logo_chunghwa to listOf("chunghwa", "cht", "中華電信"),
    R.drawable.keeper_logo_taiwanmobile to listOf("taiwan mobile", "twm", "台灣大哥大"),
    R.drawable.keeper_logo_fareastone to listOf("far eastone", "fareastone", "fet", "遠傳"),
    R.drawable.keeper_logo_dito to listOf("dito"),
    R.drawable.keeper_logo_globe to listOf("globe"),
    R.drawable.keeper_logo_gomo to listOf("gomo"),
    R.drawable.keeper_logo_smart to listOf("smart"),
    R.drawable.keeper_logo_singtel to listOf("singtel"),
    R.drawable.keeper_logo_starhub to listOf("starhub"),
    R.drawable.keeper_logo_m1 to listOf("m1"),
    R.drawable.keeper_logo_simba to listOf("simba"),
    R.drawable.keeper_logo_ais to listOf("ais"),
    R.drawable.keeper_logo_true to listOf("true", "truemove"),
    R.drawable.keeper_logo_dtac to listOf("dtac"),
    R.drawable.keeper_logo_telkomsel to listOf("telkomsel"),
    R.drawable.keeper_logo_xl to listOf("xl"),
    R.drawable.keeper_logo_viettel to listOf("viettel"),
    R.drawable.keeper_logo_jio to listOf("jio"),
    R.drawable.keeper_logo_airtel to listOf("airtel"),
    R.drawable.keeper_logo_softbank to listOf("softbank"),
    R.drawable.keeper_logo_docomo to listOf("docomo", "ntt docomo"),
    R.drawable.keeper_logo_au to listOf("au", "kddi"),
    R.drawable.keeper_logo_rakuten to listOf("rakuten"),
    R.drawable.keeper_logo_skt to listOf("sk telecom", "sktelecom", "skt"),
    R.drawable.keeper_logo_kt to listOf("kt"),
    R.drawable.keeper_logo_lgu to listOf("lg u+", "lgu+", "lg uplus"),
    R.drawable.keeper_logo_giffgaff to listOf("giffgaff"),
    R.drawable.keeper_logo_vodafone to listOf("vodafone"),
    R.drawable.keeper_logo_ee to listOf("ee"),
    R.drawable.keeper_logo_o2 to listOf("o2"),
    R.drawable.keeper_logo_lebara to listOf("lebara"),
    R.drawable.keeper_logo_lyca to listOf("lyca", "lycamobile"),
    R.drawable.keeper_logo_orange to listOf("orange"),
    R.drawable.keeper_logo_tmobile to listOf("t-mobile", "tmobile", "telekom", "deutsche telekom"),
    R.drawable.keeper_logo_att to listOf("at&t"),
    R.drawable.keeper_logo_verizon to listOf("verizon"),
    R.drawable.keeper_logo_ultra to listOf("ultra", "ultra mobile"),
    R.drawable.keeper_logo_tello to listOf("tello"),
    R.drawable.keeper_logo_telstra to listOf("telstra"),
    R.drawable.keeper_logo_optus to listOf("optus"),
    R.drawable.keeper_logo_airalo to listOf("airalo"),
    R.drawable.keeper_logo_nomad to listOf("nomad"),
    R.drawable.keeper_logo_holafly to listOf("holafly"),
    R.drawable.keeper_logo_redteago to listOf("redteago", "redtea"),
    R.drawable.keeper_logo_saily to listOf("saily"),
    R.drawable.keeper_logo_ubigi to listOf("ubigi", "transatel")
)

private fun Char.isAsciiWord() = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'

/**
 * Logo of a provider, or null if it isn't known. [name] may go on after the part we know, like in
 * "DITO Telecommunity", but only with another word: "SmarTone" is not "Smart".
 */
fun providerLogo(name: String): Int? {
    val trimmed = name.trim()
    return LOGOS.find { (_, names) ->
        names.any { known ->
            trimmed.startsWith(known, ignoreCase = true) &&
                    !(known.last().isAsciiWord() && trimmed.getOrNull(known.length)?.isAsciiWord() == true)
        }
    }?.first
}
