package im.angry.openeuicc.ui

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.lifecycleScope
import com.google.android.material.tabs.TabLayout
import im.angry.easyeuicc.R
import im.angry.openeuicc.keeper.KeeperRecordsActivity
import im.angry.openeuicc.keeper.emboldenTabs
import im.angry.openeuicc.keeper.keeperRepository
import im.angry.openeuicc.util.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import im.angry.openeuicc.common.R as CommonR

class UnprivilegedMainActivity : MainActivity(), UnprivilegedEuiccContextMarker {
    private val stk by lazy {
        SIMToolkit(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requireViewById<TabLayout>(CommonR.id.main_tabs).emboldenTabs()
        if (runBlocking { !preferenceRepository.skipQuickCompatibilityFlow.first() }) {
            startActivity(Intent(this, QuickCompatibilityActivity::class.java))
        }
    }

    override fun onStart() {
        super.onStart()
        lifecycleScope.launch { keeperRepository.syncIfNeeded() }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        super.onCreateOptionsMenu(menu)
        menuInflater.inflate(R.menu.activity_main_unprivileged, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            R.id.compatibility_check -> {
                startActivity(Intent(this, QuickCompatibilityActivity::class.java))
                true
            }

            R.id.keeper_records -> {
                startActivity(Intent(this, KeeperRecordsActivity::class.java))
                true
            }

            else -> super.onOptionsItemSelected(item)
        }

    override fun buildShortcuts() = buildList {
        addAll(super.buildShortcuts())
        val context = this@UnprivilegedMainActivity
        fun addShortcut(intent: Intent, index: Int, label: String) {
            val id = "stk_slot_$index"
            val icon = packageManager.getActivityIcon(intent)
            val shortcut = ShortcutInfoCompat.Builder(context, id)
                .setShortLabel(label)
                .setIcon(IconCompat.createWithBitmap(icon.toBitmap()))
                .setIntent(intent)
                .build()
            add(shortcut)
        }
        for ((index, intent) in stk.intents.withIndex()) {
            if (stk.isSelection(intent ?: continue)) {
                val label = getString(R.string.shortcut_sim_toolkit)
                addShortcut(intent, index, label)
                break
            }
            val label = getString(R.string.shortcut_sim_toolkit_with_slot, index)
            addShortcut(intent, index, label)
        }
    }
}
