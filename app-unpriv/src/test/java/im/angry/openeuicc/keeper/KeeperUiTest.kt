package im.angry.openeuicc.keeper

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.textfield.TextInputLayout
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.android.material.tabs.TabLayout
import im.angry.easyeuicc.R
import im.angry.openeuicc.UnprivilegedOpenEuiccApplication
import kotlinx.coroutines.runBlocking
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
import java.time.LocalDate
import im.angry.openeuicc.common.R as CommonR

@RunWith(RobolectricTestRunner::class)
@Config(application = UnprivilegedOpenEuiccApplication::class, qualifiers = "w411dp-h914dp")
class KeeperUiTest {
    private fun await(what: String, condition: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(20)
        }
        throw AssertionError("Timed out: $what")
    }

    @Test
    fun `add a record by hand, see it, then renew is offered`() {
        // Otherwise saving waits for the answer to a permission request
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(*KeeperCalendar.PERMISSIONS)
        val activity = Robolectric.buildActivity(KeeperRecordsActivity::class.java).setup().get()
        val list = activity.requireViewById<RecyclerView>(R.id.keeper_list)
        await("empty message") { activity.requireViewById<View>(R.id.keeper_message).visibility == View.VISIBLE }

        KeeperEditFragment.newInstance(null, "", lockIccid = false)
            .show(activity.supportFragmentManager, KeeperEditFragment.TAG)
        shadowOf(Looper.getMainLooper()).idle()
        val fragment = activity.supportFragmentManager.findFragmentByTag(KeeperEditFragment.TAG) as KeeperEditFragment
        val view = fragment.requireView()
        await("form ready") { activity.keeperRepository.state.value is KeeperState.Ready }
        view.requireViewById<EditText>(R.id.keeper_name).setText("测试卡")
        view.requireViewById<EditText>(R.id.keeper_phone).setText("+60100000000")
        view.requireViewById<EditText>(R.id.keeper_iccid).setText("8960 0000 0000 0000 001")
        val save = { view.requireViewById<Toolbar>(CommonR.id.toolbar).menu.performIdentifierAction(R.id.keeper_save, 0) }
        val phone = view.requireViewById<EditText>(R.id.keeper_phone)
        phone.setText("+639171234567")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("+63 9171234567", phone.text.toString())
        assertEquals("菲律宾", view.requireViewById<TextInputLayout>(R.id.keeper_phone_layout).helperText?.toString())
        val expiry = view.requireViewById<EditText>(R.id.keeper_expiry)
        val expiryLayout = view.requireViewById<TextInputLayout>(R.id.keeper_expiry_layout)
        view.requireViewById<EditText>(R.id.keeper_cycle).setText("30")
        view.requireViewById<View>(R.id.keeper_method_usage).performClick()
        expiry.setText("20990230")
        save()
        assertEquals("日期不对，例如 20261231", expiryLayout.error?.toString())
        expiry.setText("20990105")
        assertEquals(null, expiryLayout.error)
        assertEquals("2099年1月5日", expiryLayout.helperText?.toString())
        save()
        await("record listed") { list.adapter!!.itemCount == 1 }

        val repository = activity.keeperRepository
        val saved = (repository.state.value as KeeperState.Ready).records.single()
        assertEquals(LocalDate.of(2099, 1, 5), saved.expiry)
        assertEquals(KeepMethod.USAGE, saved.method)
        assertEquals("+63 9171234567", saved.phone)
        for ((days, text) in listOf(10L to "剩余 10 天", 7L to "剩余 7 天", 0L to "今天到期", -3L to "已过期 3 天")) {
            runBlocking {
                repository.upsert(ICCID_A, record().copy(expiry = LocalDate.now().plusDays(days)))
            }
            await(text) {
                list.findViewHolderForAdapterPosition(0)?.itemView
                    ?.findViewById<TextView>(R.id.keeper_remaining)?.text?.toString() == text
            }
        }
        val item = list.findViewHolderForAdapterPosition(0)!!.itemView
        assertEquals("+60100000000", item.requireViewById<TextView>(R.id.keeper_primary).text.toString())
        assertTrue(item.requireViewById<View>(R.id.keeper_renew).isShown)
    }

    @Test
    fun `free space`() {
        val context = RuntimeEnvironment.getApplication()
        assertEquals("剩余容量约 300 KB（由卡提供，仅供参考）", freeSpaceText(context, 307_300))
        for (bytes in listOf(null, 0, -1)) assertEquals("剩余容量：这张卡没有提供", freeSpaceText(context, bytes))
    }

    /** The layout replaces one from app-common, where the IDs are looked up. */
    @Test
    fun `profile row has every view the original one has`() {
        val activity = Robolectric.buildActivity(KeeperRecordsActivity::class.java).setup().get()
        val row = activity.layoutInflater.inflate(CommonR.layout.euicc_profile, FrameLayout(activity), false)
        for (id in listOf(
            CommonR.id.iccid, CommonR.id.name, CommonR.id.state, CommonR.id.provider, CommonR.id.profile_class_label,
            CommonR.id.profile_class, CommonR.id.profile_sequence_number
        )) row.requireViewById<TextView>(id)
        row.requireViewById<ImageButton>(CommonR.id.profile_menu)
        // The fragment finds the card this way
        val card = row.requireViewById<ViewGroup>(CommonR.id.profile_extra).parent as View
        assertEquals(R.id.keeper_card, card.id)
    }

    /** These are replaced as well, or changed in app-common. A bad attribute only shows up here. */
    @Test
    fun `main screen can be created`() {
        val activity = Robolectric.buildActivity(KeeperRecordsActivity::class.java).setup().get()
        val main = activity.layoutInflater.inflate(CommonR.layout.activity_main, FrameLayout(activity), false)
        assertTrue(main.requireViewById<View>(CommonR.id.main_tabs) is TabLayout)
        for (id in listOf(CommonR.id.toolbar, CommonR.id.toolbar_spacer, CommonR.id.loading, CommonR.id.view_pager))
            main.requireViewById<View>(id)
        val page = activity.layoutInflater.inflate(CommonR.layout.fragment_euicc, FrameLayout(activity), false)
        assertTrue(page.requireViewById<View>(CommonR.id.fab) is ExtendedFloatingActionButton)
    }

    @Test
    fun `deleting is refused unless protection was turned off for that very profile`() {
        fun ready(vararg records: KeeperRecord) = KeeperState.Ready(records.toList(), true, false)
        assertFalse(KeeperState.Loading.allowsDeleting(ICCID_A))
        assertFalse(KeeperState.Error.allowsDeleting(ICCID_A))
        assertFalse(ready().allowsDeleting(ICCID_A))
        assertFalse(ready(record()).allowsDeleting(ICCID_A))
        assertFalse(ready(record(ICCID_B, protected = false)).allowsDeleting(ICCID_A))
        assertFalse(ready(record(protected = false)).allowsDeleting(""))
        assertTrue(ready(record(protected = false)).allowsDeleting(ICCID_A))
    }
}
