package im.angry.openeuicc.keeper

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import androidx.core.os.bundleOf
import androidx.core.widget.doAfterTextChanged
import androidx.core.widget.doOnTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputLayout
import im.angry.easyeuicc.R
import im.angry.openeuicc.ui.BaseMaterialDialogFragment
import im.angry.openeuicc.util.*
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import im.angry.openeuicc.common.R as CommonR

class KeeperEditFragment : BaseMaterialDialogFragment() {
    companion object {
        const val TAG = "KeeperEditFragment"

        private const val FIELD_ICCID = "iccid"
        private const val FIELD_DEFAULT_NAME = "defaultName"
        private const val FIELD_CARD_ICCID = "cardIccid"
        private const val STATE_FILLED = "filled"

        /** Sent after saving if the eSIM on the card has a different name, with the two fields below. */
        const val RESULT_RENAME_ON_CARD = "renameOnCard"
        const val RESULT_ICCID = "iccid"
        const val RESULT_NAME = "name"

        private const val MIN_PASTED_LENGTH = 6

        /**
         * [iccid] is null for a new record. If the eSIM was read from the card, [cardIccid] is exactly
         * what the card reported, and [defaultName] is its name there.
         */
        fun newInstance(iccid: String?, defaultName: String, cardIccid: String? = null) = KeeperEditFragment().apply {
            arguments = bundleOf(
                FIELD_ICCID to iccid,
                FIELD_DEFAULT_NAME to defaultName,
                FIELD_CARD_ICCID to cardIccid
            )
        }
    }

    private lateinit var toolbar: Toolbar
    private lateinit var name: EditText
    private lateinit var phone: EditText
    private lateinit var phoneLayout: TextInputLayout
    private lateinit var iccid: EditText
    private lateinit var cycle: EditText
    private lateinit var expiry: EditText
    private lateinit var expiryLayout: TextInputLayout
    private lateinit var method: MaterialButtonToggleGroup
    private lateinit var protect: MaterialSwitch

    private var filled = false
    private var saving = false

    private val originalIccid
        get() = requireArguments().getString(FIELD_ICCID)

    private val cardIccid
        get() = requireArguments().getString(FIELD_CARD_ICCID)

    private val repository
        get() = requireContext().keeperRepository

    // The record is saved no matter what the user chose
    private val requestPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { save() }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val view = inflater.inflate(R.layout.keeper_edit, container, false)
        toolbar = view.requireViewById(CommonR.id.toolbar)
        name = view.requireViewById(R.id.keeper_name)
        phone = view.requireViewById(R.id.keeper_phone)
        phoneLayout = view.requireViewById(R.id.keeper_phone_layout)
        iccid = view.requireViewById(R.id.keeper_iccid)
        cycle = view.requireViewById(R.id.keeper_cycle)
        expiry = view.requireViewById(R.id.keeper_expiry)
        expiryLayout = view.requireViewById(R.id.keeper_expiry_layout)
        method = view.requireViewById(R.id.keeper_method)
        protect = view.requireViewById(R.id.keeper_protect)
        toolbar.inflateMenu(R.menu.keeper_edit)
        return view
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        toolbar.apply {
            setTitle(R.string.keeper_records)
            setNavigationOnClickListener { dismiss() }
            setOnMenuItemClickListener {
                when (it.itemId) {
                    R.id.keeper_save -> requestPermissionsAndSave()
                    R.id.keeper_delete_record -> confirmDelete()
                }
                true
            }
        }
        iccid.isEnabled = cardIccid == null
        filled = savedInstanceState?.getBoolean(STATE_FILLED) ?: false
        expiry.doAfterTextChanged { showExpiry() }
        phone.doOnTextChanged { _, _, _, count -> onPhoneChanged(pasted = count >= MIN_PASTED_LENGTH) }
        phone.setOnFocusChangeListener { _, hasFocus -> if (!hasFocus) formatPhone() }
        iccid.doAfterTextChanged { onPhoneChanged(pasted = false) }
        protect.setOnClickListener { if (!protect.isChecked) confirmUnprotect() }

        viewLifecycleOwner.lifecycleScope.launch {
            val record = repository.state.filterIsInstance<KeeperState.Ready>().first()
                .records.find { it.iccid == originalIccid }
            toolbar.menu.findItem(R.id.keeper_delete_record).isVisible = record != null
            if (!filled) fill(record)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_FILLED, filled)
    }

    override fun onResume() {
        super.onResume()
        setWidthPercent(95)
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog =
        super.onCreateDialog(savedInstanceState).also { it.setCanceledOnTouchOutside(false) }

    private fun fill(record: KeeperRecord?) {
        filled = true
        iccid.setText(originalIccid)
        name.setText(record?.name ?: requireArguments().getString(FIELD_DEFAULT_NAME))
        phone.setText(record?.phone)
        cycle.setText(record?.cycleDays?.toString())
        expiry.setText(record?.expiry?.toString())
        when (record?.method) {
            KeepMethod.TOP_UP -> method.check(R.id.keeper_method_top_up)
            KeepMethod.USAGE -> method.check(R.id.keeper_method_usage)
            null -> method.clearChecked()
        }
        protect.isChecked = record?.deleteProtected ?: true
    }

    private fun recognizedPhone() = recognizePhone(phone.text.toString(), iccid.text.toString())

    private fun onPhoneChanged(pasted: Boolean) {
        phoneLayout.helperText = recognizedPhone()?.country
        // Not while typing, where moving the digits around would be in the way
        if (pasted) phone.post { formatPhone() }
    }

    private fun formatPhone() {
        val text = recognizedPhone()?.text ?: return
        if (text == phone.text.toString()) return
        phone.setText(text)
        phone.setSelection(phone.length())
    }

    /** Repeats the typed date in full, so that a typo is noticed before saving. */
    private fun showExpiry() {
        val date = parseTypedDate(expiry.text.toString())
        expiryLayout.error = null
        expiryLayout.helperText =
            if (date == null) getString(R.string.keeper_expiry_example)
            else getString(R.string.keeper_expiry_typed, date.year, date.monthValue, date.dayOfMonth)
    }

    private fun confirmUnprotect() {
        protect.isChecked = true
        AlertDialog.Builder(requireContext(), CommonR.style.AlertDialogTheme)
            .setMessage(R.string.keeper_unprotect_confirm)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> protect.isChecked = false }
            .show()
    }

    private fun requestPermissionsAndSave() {
        if (!filled || saving) return
        if (expiry.text.isNotBlank() && parseTypedDate(expiry.text.toString()) == null) {
            expiryLayout.error = getString(R.string.keeper_expiry_invalid)
            expiry.requestFocus()
            return
        }
        val calendarEnabled = (repository.state.value as? KeeperState.Ready)?.calendarEnabled == true
        if (expiry.text.isNotBlank() && calendarEnabled && !repository.calendar.hasPermission())
            requestPermissions.launch(KeeperCalendar.PERMISSIONS)
        else
            save()
    }

    private fun save() {
        val record = KeeperRecord(
            iccid = iccid.text.toString(),
            name = name.text.toString(),
            phone = recognizedPhone()?.text ?: phone.text.toString(),
            expiry = parseTypedDate(expiry.text.toString()),
            cycleDays = cycle.text.toString().toIntOrNull(),
            deleteProtected = protect.isChecked,
            method = when (method.checkedButtonId) {
                R.id.keeper_method_top_up -> KeepMethod.TOP_UP
                R.id.keeper_method_usage -> KeepMethod.USAGE
                else -> null
            }
        )
        runAndDismiss(usesCalendar = record.expiry != null) {
            repository.upsert(originalIccid, record).also { renameOnCard(record.name.trim()) }
        }
    }

    private fun renameOnCard(newName: String) {
        val cardIccid = cardIccid ?: return
        if (newName == requireArguments().getString(FIELD_DEFAULT_NAME)) return
        parentFragmentManager.setFragmentResult(
            RESULT_RENAME_ON_CARD, bundleOf(RESULT_ICCID to cardIccid, RESULT_NAME to newName)
        )
    }

    private fun confirmDelete() {
        val iccid = originalIccid ?: return
        AlertDialog.Builder(requireContext(), CommonR.style.AlertDialogTheme)
            .setTitle(R.string.keeper_delete_record)
            .setMessage(R.string.keeper_delete_record_confirm)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.keeper_delete_record) { _, _ ->
                runAndDismiss(usesCalendar = false) { repository.deleteRecord(iccid) }
            }
            .show()
    }

    private fun runAndDismiss(usesCalendar: Boolean, block: suspend () -> SaveResult) {
        if (saving) return
        saving = true
        val context = requireContext().applicationContext
        lifecycleScope.launch {
            val success = context.reportingErrors { context.showSaveResult(block(), usesCalendar) }
            saving = false
            if (success) dismissAllowingStateLoss()
        }
    }
}
