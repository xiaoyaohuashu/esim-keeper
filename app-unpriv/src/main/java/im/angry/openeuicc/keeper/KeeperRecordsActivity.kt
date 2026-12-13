package im.angry.openeuicc.keeper

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import im.angry.easyeuicc.R
import im.angry.openeuicc.util.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import im.angry.openeuicc.common.R as CommonR

/** Works without access to any card, so that records stay available even if none can be read. */
class KeeperRecordsActivity : AppCompatActivity() {
    companion object {
        private const val MAX_BACKUP_BYTES = 1024 * 1024
    }

    private lateinit var calendarStatus: TextView
    private lateinit var message: TextView

    private val adapter = RecordAdapter()

    private val state
        get() = keeperRepository.state.value

    private val calendarOn
        get() = (state as? KeeperState.Ready)?.calendarEnabled == true && keeperRepository.calendar.hasPermission()

    private val requestPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (keeperRepository.calendar.hasPermission()) enableCalendar() else showPermissionDenied()
        }

    private val createBackup =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
            if (it != null) export(it)
        }

    private val openBackup =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) {
            if (it != null) import(it)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_keeper_records)
        setSupportActionBar(requireViewById(CommonR.id.toolbar))
        supportActionBar!!.setDisplayHomeAsUpEnabled(true)

        calendarStatus = requireViewById(R.id.keeper_calendar_status)
        message = requireViewById(R.id.keeper_message)
        val list = requireViewById<RecyclerView>(R.id.keeper_list)
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter

        setupRootViewSystemBarInsets(
            window.decorView.rootView, arrayOf(
                this::activityToolbarInsetHandler,
                mainViewPaddingInsetHandler(list)
            )
        )

        lifecycleScope.launch {
            // Collecting again on every start also updates the remaining days and the permission status
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { keeperRepository.syncIfNeeded() }
                keeperRepository.state.collect { update(it) }
            }
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun update(state: KeeperState) {
        val ready = state as? KeeperState.Ready
        adapter.records = ready?.records.orEmpty().sortedBy { it.expiry ?: LocalDate.MAX }
        adapter.notifyDataSetChanged()

        message.isVisible = state is KeeperState.Error || ready?.records?.isEmpty() == true
        message.setText(if (state is KeeperState.Error) R.string.keeper_error_long else R.string.keeper_empty)
        calendarStatus.isVisible = ready != null
        calendarStatus.setText(
            when {
                !calendarOn -> R.string.keeper_calendar_off
                ready?.calendarDirty == true -> R.string.keeper_calendar_pending
                else -> R.string.keeper_calendar_on
            }
        )
        invalidateOptionsMenu()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        super.onCreateOptionsMenu(menu)
        menuInflater.inflate(R.menu.activity_keeper_records, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        val ready = state is KeeperState.Ready
        menu.findItem(R.id.keeper_add).isVisible = ready
        menu.findItem(R.id.keeper_export).isVisible = ready
        menu.findItem(R.id.keeper_calendar_toggle).isVisible = ready
        menu.findItem(R.id.keeper_calendar_toggle)
            .setTitle(if (calendarOn) R.string.keeper_calendar_disable else R.string.keeper_calendar_enable)
        menu.findItem(R.id.keeper_import).isVisible = state !is KeeperState.Loading
        menu.findItem(R.id.keeper_import)
            .setTitle(if (state is KeeperState.Error) R.string.keeper_restore else R.string.keeper_import)
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> finish()
            R.id.keeper_add -> edit(null)
            R.id.keeper_calendar_toggle -> toggleCalendar()
            R.id.keeper_export -> confirm(R.string.keeper_export_note) {
                val date = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)
                createBackup.launch("esim-keeper-backup-$date.json")
            }
            // Not all file managers know about application/json
            R.id.keeper_import -> openBackup.launch(arrayOf("*/*"))
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun edit(record: KeeperRecord?) =
        KeeperEditFragment.newInstance(record?.iccid, record?.name.orEmpty(), lockIccid = false)
            .show(supportFragmentManager, KeeperEditFragment.TAG)

    private fun confirm(messageId: Int, action: () -> Unit) = confirm(getString(messageId), action)

    private fun confirm(message: String, action: () -> Unit) {
        AlertDialog.Builder(this, CommonR.style.AlertDialogTheme)
            .setMessage(message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> action() }
            .show()
    }

    private fun toggleCalendar() {
        when {
            calendarOn -> confirm(R.string.keeper_calendar_disable_confirm) {
                lifecycleScope.launch {
                    reportingErrors { keeperRepository.setCalendarEnabled(false) }
                }
            }

            keeperRepository.calendar.hasPermission() -> enableCalendar()
            else -> requestPermissions.launch(KeeperCalendar.PERMISSIONS)
        }
    }

    private fun enableCalendar() {
        lifecycleScope.launch {
            reportingErrors { showSaveResult(keeperRepository.setCalendarEnabled(true)) }
        }
    }

    private fun showPermissionDenied() {
        AlertDialog.Builder(this, CommonR.style.AlertDialogTheme)
            .setMessage(R.string.keeper_calendar_denied)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.keeper_open_settings) { _, _ ->
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
            }
            .show()
    }

    private fun export(uri: Uri) {
        lifecycleScope.launch {
            val success = reportingErrors {
                val records = (state as? KeeperState.Ready)?.records
                    ?: throw KeeperException(getString(R.string.keeper_failed))
                withContext(Dispatchers.IO) {
                    val output = contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
                    output.use { it.write(encodeBackup(records).encodeToByteArray()) }
                }
            }
            if (success) Toast.makeText(applicationContext, R.string.keeper_exported, Toast.LENGTH_LONG).show()
        }
    }

    private fun import(uri: Uri) {
        lifecycleScope.launch {
            reportingErrors {
                val imported = withContext(Dispatchers.IO) { decodeBackup(readBackup(uri)) }
                val ready = state as? KeeperState.Ready
                val text = if (ready == null) {
                    getString(R.string.keeper_restore_confirm, imported.size)
                } else {
                    val existing = ready.records.mapTo(HashSet()) { it.iccid }
                    val overwritten = imported.count { it.iccid in existing }
                    getString(R.string.keeper_import_confirm, imported.size - overwritten, overwritten)
                }
                confirm(text) {
                    lifecycleScope.launch {
                        reportingErrors {
                            showSaveResult(
                                keeperRepository.importRecords(imported, overwriteCorrupt = ready == null),
                                usesCalendar = imported.any { it.expiry != null }
                            )
                        }
                    }
                }
            }
        }
    }

    private fun readBackup(uri: Uri): String {
        val input = contentResolver.openInputStream(uri) ?: throw IOException()
        return input.use {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = it.read(buffer)
                if (count == -1) break
                output.write(buffer, 0, count)
                if (output.size() > MAX_BACKUP_BYTES)
                    throw KeeperException(getString(R.string.keeper_file_too_large))
            }
            output.toByteArray().decodeToString()
        }
    }

    private class RecordViewHolder(root: View) : RecyclerView.ViewHolder(root) {
        val name: TextView = root.requireViewById(R.id.keeper_item_name)
        val iccid: TextView = root.requireViewById(R.id.keeper_item_iccid)
        val card: View = root.requireViewById(R.id.keeper_card)
    }

    private inner class RecordAdapter : RecyclerView.Adapter<RecordViewHolder>() {
        var records = listOf<KeeperRecord>()

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            RecordViewHolder(layoutInflater.inflate(R.layout.keeper_record_item, parent, false))

        override fun onBindViewHolder(holder: RecordViewHolder, position: Int) {
            val record = records[position]
            holder.name.text = record.name
            holder.iccid.text = getString(R.string.keeper_iccid_tail, record.iccid.takeLast(4))
            bindKeeperCard(
                holder.card, state, record.iccid, providerName = "", LocalDate.now(),
                onEdit = { edit(record) },
                onRenew = { confirmRenew(it) },
                onError = {}
            )
        }

        override fun getItemCount() = records.size
    }
}
