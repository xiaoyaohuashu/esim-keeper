package im.angry.openeuicc.keeper

import android.content.DialogInterface
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import androidx.core.view.isVisible
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import im.angry.easyeuicc.R
import im.angry.openeuicc.UnprivilegedOpenEuiccApplication
import im.angry.openeuicc.core.EuiccChannel
import im.angry.openeuicc.ui.EuiccManagementFragment
import im.angry.openeuicc.util.newInstanceEuicc
import kotlinx.coroutines.flow.MutableStateFlow
import net.typeblog.lpac_jni.LocalProfileInfo
import net.typeblog.lpac_jni.ProfileClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.time.LocalDate
import kotlin.math.abs
import im.angry.openeuicc.common.R as CommonR

/** SDK 34 has wallpaper colors, and text is only really measured with native graphics. */
@RunWith(RobolectricTestRunner::class)
@Config(application = UnprivilegedOpenEuiccApplication::class, sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeeperCardTest {
    class ExposedFragment : EuiccManagementFragment() {
        fun turnOff(profile: LocalProfileInfo) = switchProfile(profile, false)
    }

    private val today = LocalDate.of(2026, 12, 13)
    private val layouts = listOf(CommonR.layout.euicc_profile, R.layout.keeper_record_item)

    /** Its ICCID belongs to no single country. */
    private val unknownIccid = "8901" + "0".repeat(15)

    private fun ready(vararg records: KeeperRecord) = KeeperState.Ready(records.toList(), true, false)

    @Suppress("DEPRECATION")
    private fun launch(qualifiers: String = "w411dp-h914dp-xxhdpi", fontScale: Float = 1f): KeeperRecordsActivity {
        RuntimeEnvironment.setQualifiers("zh-rCN-$qualifiers")
        val activity = Robolectric.buildActivity(KeeperRecordsActivity::class.java).setup().get()
        val configuration = Configuration(activity.resources.configuration)
        configuration.fontScale = fontScale
        activity.resources.updateConfiguration(configuration, null)
        return activity
    }

    private fun inflate(activity: KeeperRecordsActivity, layout: Int): FrameLayout =
        FrameLayout(activity).also { activity.layoutInflater.inflate(layout, it) }

    private fun bind(root: View, state: KeeperState, iccid: String?, provider: String) = bindKeeperCard(
        root.requireViewById(R.id.keeper_card), state, iccid, provider, today, onEdit = {}, onRenew = {}, onError = {}
    )

    private fun layOut(root: View) {
        val width = root.resources.displayMetrics.widthPixels
        root.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        )
        root.layout(0, 0, width, root.measuredHeight)
    }

    private fun shown(view: View): List<String> = when {
        !view.isVisible -> listOf()
        view is ViewGroup -> view.children.toList().flatMap { shown(it) }
        view is TextView && view.text.isNotEmpty() -> listOf(view.text.toString())
        else -> listOf()
    }

    @Test
    fun `a card shows what is known, and nothing of the eSIM it showed before`() {
        val hongKong = record().copy(
            phone = "+85251234567", expiry = today.plusDays(49), cycleDays = 365, method = KeepMethod.USAGE
        )
        val card = inflate(launch(), CommonR.layout.euicc_profile)

        fun check(clickable: Boolean, state: KeeperState, iccid: String?, provider: String, vararg texts: String) {
            bind(card, ready(hongKong), ICCID_A, "Club")
            assertEquals(
                listOf(
                    "🇭🇰", "消费保号", "Club · 香港", "+852 51234567",
                    "剩余 49 天", "· 365 天周期", "(2027-01-31)", "已续期"
                ),
                shown(card)
            )
            bind(card, state, iccid, provider)
            assertEquals(texts.toList(), shown(card))
            assertEquals(clickable, card.requireViewById<View>(R.id.keeper_card).isClickable)
        }

        val maxis = arrayOf("🇲🇾", "Maxis · 马来西亚")
        val cycleOnly = record().copy(expiry = null)
        check(true, ready(), unknownIccid, "", "设置号码与到期日")
        check(true, ready(cycleOnly), ICCID_A, "Maxis", *maxis, "+60100000000", "30 天周期")
        check(
            true, ready(cycleOnly.copy(phone = "", cycleDays = null)), ICCID_A, "Maxis",
            *maxis, "未填号码", "未设置到期"
        )
        check(true, KeeperState.Error, ICCID_A, "Maxis", *maxis, "保号记录读取失败，点此处理")
        check(false, KeeperState.Loading, ICCID_A, "Maxis", *maxis)
        check(false, ready(hongKong), null, "Maxis", "Maxis")
        check(true, ready(), ICCID_A, "Other", "🇲🇾", "O", "Other · 马来西亚", "设置号码与到期日")
    }

    @Test
    fun `a known provider has its logo, others their initial`() {
        val card = inflate(launch(), CommonR.layout.euicc_profile)
        val logo = card.requireViewById<TextView>(R.id.keeper_logo)
        // Views are recycled, so go back and forth
        val number = card.requireViewById<TextView>(R.id.keeper_primary)
        for (phone in listOf("+60100000000", "", "+60100000000")) {
            bind(card, ready(record().copy(phone = phone)), ICCID_A, "")
            assertEquals(phone.isNotEmpty(), number.compoundDrawablesRelative[0] != null)
        }
        for ((provider, letter) in listOf("Other" to "O", "DITO Telecommunity" to "", "Other" to "O", "maxis" to "")) {
            bind(card, ready(), ICCID_A, provider)
            assertTrue(logo.isVisible)
            assertEquals(provider, letter, logo.text.toString())
            assertEquals(provider, letter.isEmpty(), logo.background is BitmapDrawable)
            assertEquals(provider, letter.isEmpty(), logo.backgroundTintList == null)
        }
        bind(card, ready(), ICCID_A, "")
        assertFalse(logo.isVisible)
    }

    @Test
    fun `important texts are thicker whatever the font can do`() {
        val card = inflate(launch(), CommonR.layout.euicc_profile)
        repeat(2) { bind(card, ready(record()), ICCID_A, "Maxis") }
        for (id in listOf(CommonR.id.name, CommonR.id.state, R.id.keeper_remaining, R.id.keeper_renew)) {
            val text = card.requireViewById<TextView>(id)
            assertEquals(Paint.Style.FILL_AND_STROKE, text.paint.style)
            assertEquals(text.textSize * 0.02f, text.paint.strokeWidth, 0.01f)
        }
        assertEquals(Paint.Style.FILL, card.requireViewById<TextView>(R.id.keeper_primary).paint.style)
    }

    @Test
    fun `the switch doesn't move by itself, and the eSIM in use can't be turned off`() {
        val activity = launch()
        val card = inflate(activity, CommonR.layout.euicc_profile)
        val switch = card.requireViewById<CompoundButton>(R.id.keeper_switch)
        var confirmed = 0

        fun tap(enabled: Boolean, canDisable: Boolean, button: Int): String {
            bindKeeperSwitch(card, "HK", enabled) {
                activity.confirmSwitch("HK", enabled, "DITO", canDisable) { confirmed++ }
            }
            assertFalse(switch.isClickable)
            card.requireViewById<View>(R.id.keeper_switch_area).performClick()
            assertEquals(enabled, switch.isChecked)
            assertEquals(enabled, card.requireViewById<View>(CommonR.id.state).isActivated)
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            val message = dialog.requireViewById<TextView>(android.R.id.message).text.toString()
            dialog.getButton(button).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            return message
        }

        tap(enabled = true, canDisable = false, DialogInterface.BUTTON_POSITIVE)
        tap(enabled = true, canDisable = true, DialogInterface.BUTTON_NEGATIVE)
        assertEquals(0, confirmed)
        tap(enabled = true, canDisable = true, DialogInterface.BUTTON_POSITIVE)
        assertEquals(1, confirmed)
        // What gets turned off must be named
        assertTrue("DITO" in tap(enabled = false, canDisable = false, DialogInterface.BUTTON_POSITIVE))
        assertEquals(2, confirmed)
    }

    /** Checked again where it's done, no matter what was asked before. */
    @Test
    fun `turning off the eSIM in use is refused even without the dialog`() {
        val fragment = newInstanceEuicc(ExposedFragment::class.java, 0, 0, EuiccChannel.SecureElementId.DEFAULT)
        EuiccManagementFragment::class.java.getDeclaredField("disableSafeguardFlow")
            .apply { isAccessible = true }
            .set(fragment, MutableStateFlow(false))
        val profile = LocalProfileInfo(
            iccid = ICCID_A, state = LocalProfileInfo.State.Enabled, name = "DITO", nickName = "",
            providerName = "DITO", isdpAID = "", profileClass = ProfileClass.Operational
        )
        // Going any further would throw, as this fragment has no views
        assertFalse(fragment.turnOff(profile))
    }

    /** Fails if a text is cut off, or if anything in a row overlaps, sticks out or isn't centered. */
    private fun checkRows(group: ViewGroup, where: String) {
        val views = group.children.filter { it.isVisible }.toList()
        if (group is ConstraintLayout || (group as? LinearLayout)?.orientation == LinearLayout.HORIZONTAL) {
            var end = group.paddingLeft
            for (view in views.sortedBy { it.left }) {
                assertTrue("$where: overlaps: $view", view.left >= end)
                assertTrue("$where: not centered: $view", abs(view.top + view.bottom - group.height) <= 2)
                end = view.right
            }
            assertTrue("$where: too wide: $group", end <= group.width - group.paddingRight)
        }
        for (view in views) {
            if (view is ViewGroup) checkRows(view, where)
            if (view !is TextView || view.text.isEmpty()) continue
            val height = view.height - view.compoundPaddingTop - view.compoundPaddingBottom
            assertTrue("$where: too low: $view", view.layout.height <= height)
            // The others may be shortened
            if (view.ellipsize != null) continue
            val width = view.width - view.compoundPaddingLeft - view.compoundPaddingRight
            assertTrue("$where: too narrow: $view", view.layout.getLineWidth(0) <= width + 1)
        }
    }

    @Test
    fun `nothing is cut off or overlaps on narrow screens or with large text`() {
        val records = listOf(
            record().copy(
                phone = "+639171234567", expiry = today.minusDays(100), cycleDays = 365, method = KeepMethod.TOP_UP
            ),
            record().copy(
                phone = "1".repeat(MAX_PHONE_LENGTH), expiry = null, cycleDays = null, method = KeepMethod.USAGE
            ),
            record().copy(expiry = null)
        )
        for (width in listOf(360, 411)) for (fontScale in listOf(1f, 1.3f)) {
            val activity = launch("w${width}dp-h800dp-xxhdpi", fontScale)
            // Otherwise the checks below would pass no matter what
            val sample = TextView(activity).apply { textSize = 11f }
            assertEquals(99 * fontScale, sample.paint.measureText("已续期"), 4f)

            for (layout in layouts) for ((index, record) in records.withIndex()) {
                val where = "${width}dp × $fontScale, record $index"
                val card = inflate(activity, layout)
                card.findViewById<TextView>(CommonR.id.name)?.text = "DITO 菲律宾主力卡长期保号"
                card.findViewById<TextView>(CommonR.id.state)?.setText(CommonR.string.profile_state_disabled)
                card.findViewById<TextView>(R.id.keeper_item_name)?.text = "DITO 菲律宾主力卡长期保号"
                card.findViewById<TextView>(R.id.keeper_item_iccid)?.text = "ICCID 尾号 0001"
                bind(card, ready(record), ICCID_A, "Maxis Broadband")
                layOut(card)
                checkRows(card, where)
                val number = card.requireViewById<TextView>(R.id.keeper_primary)
                assertEquals(where, index == 1, number.layout.getEllipsisCount(0) > 0)
            }
        }
    }

    @Test
    fun `without a provider and country, the number is at the start`() {
        val card = inflate(launch(), R.layout.keeper_record_item)
        bind(card, ready(record(unknownIccid)), unknownIccid, "")
        layOut(card)
        val rest = card.requireViewById<View>(R.id.keeper_info_rest)
        assertEquals((rest.parent as View).paddingLeft, rest.left)
    }

    /** Wallpaper colors once made the cards look the same as the page. */
    @Test
    fun `cards have a visible border`() {
        for ((mode, background) in listOf(
            "notnight" to android.R.color.system_background_light, "night" to android.R.color.system_background_dark
        )) {
            val activity = launch("w411dp-h914dp-$mode-xxhdpi")
            for (layout in layouts) {
                val card = inflate(activity, layout).getChildAt(0) as MaterialCardView
                val dynamic = MaterialColors.getColor(card, android.R.attr.colorBackground)
                assertEquals("$mode: wallpaper colors are on", activity.getColor(background), dynamic)
                val page = (activity.window.decorView.background as GradientDrawable).color!!.defaultColor
                if (mode == "notnight") assertEquals(0xFFEEEFF3.toInt(), page)
                assertTrue(card.strokeWidth > 0)
                val border = card.strokeColorStateList!!.defaultColor
                for (other in listOf(page, card.cardBackgroundColor.defaultColor))
                    assertTrue("$mode: $border on $other", ColorUtils.calculateContrast(border, other) >= 1.4)
            }
        }
    }
}
