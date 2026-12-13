@file:Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")

package im.angry.openeuicc.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.RecyclerView
import im.angry.easyeuicc.R
import im.angry.openeuicc.core.EuiccChannel
import im.angry.openeuicc.keeper.*
import im.angry.openeuicc.util.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import net.typeblog.lpac_jni.LocalProfileInfo
import java.time.LocalDate
import im.angry.openeuicc.common.R as CommonR


class UnprivilegedEuiccManagementFragment : EuiccManagementFragment() {
    companion object {
        const val TAG = "UnprivilegedEuiccManagementFragment"

        fun newInstance(
            slotId: Int,
            portId: Int,
            seId: EuiccChannel.SecureElementId
        ): EuiccManagementFragment =
            newInstanceEuicc(UnprivilegedEuiccManagementFragment::class.java, slotId, portId, seId)
    }

    private val stk by lazy {
        SIMToolkit(requireContext())
    }

    private val keeper by lazy {
        requireContext().keeperRepository
    }

    @SuppressLint("NotifyDataSetChanged")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // Not by replacing the string, as the translations in app-common would still win
        view.requireViewById<TextView>(CommonR.id.fab).apply {
            setText(R.string.keeper_add_esim)
            embolden()
        }
        val profileList = view.requireViewById<RecyclerView>(CommonR.id.profile_list)
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Only rebinds the rows; does not touch the card
                keeper.state.collect { profileList.adapter?.notifyDataSetChanged() }
            }
        }
    }

    override fun onProfileRowBound(extra: ViewGroup, profile: LocalProfileInfo) {
        val card = extra.parent as View
        val iccid = normalizeIccid(profile.iccid)
        bindKeeperCard(
            card, keeper.state.value, iccid, profile.providerName, LocalDate.now(),
            onEdit = {
                KeeperEditFragment.newInstance(iccid, profile.displayName, lockIccid = true)
                    .show(childFragmentManager, KeeperEditFragment.TAG)
            },
            onRenew = { requireActivity().confirmRenew(it) },
            onError = { startActivity(Intent(requireContext(), KeeperRecordsActivity::class.java)) }
        )
        bindKeeperSwitch(card, profile.displayName, profile.isEnabled) { askToSwitch(profile) }
    }

    private fun askToSwitch(profile: LocalProfileInfo) {
        requireContext().confirmSwitch(
            profile.displayName, profile.isEnabled, enabledProfile?.displayName, canDisableActiveProfile
        ) {
            // The fragment may be gone by now, e.g. because a USB reader was attached
            if (isAdded && !switchProfile(profile, !profile.isEnabled))
                Toast.makeText(requireContext(), R.string.keeper_busy, Toast.LENGTH_SHORT).show()
        }
    }

    /** Every chip has its own storage. Cards only report what's left, not the total. */
    override suspend fun onCreateFooterViews(parent: ViewGroup, profiles: List<LocalProfileInfo>): List<View> {
        val free = try {
            withEuiccChannel { it.lpa.euiccInfo2?.freeNvram }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val view = layoutInflater.inflate(R.layout.keeper_free_space, parent, false) as TextView
        view.text = freeSpaceText(view.context, free)
        return super.onCreateFooterViews(parent, profiles) + view
    }

    /** Deleting is refused unless the user has explicitly turned off protection for this profile. */
    override fun populatePopupWithProfileActions(popup: PopupMenu, profile: LocalProfileInfo) {
        super.populatePopupWithProfileActions(popup, profile)
        val delete = popup.menu.findItem(CommonR.id.delete)
        delete.isVisible = delete.isVisible && keeper.state.value.allowsDeleting(profile.iccid)

        popup.menu.add(R.string.keeper_copy_iccid).setOnMenuItemClickListener {
            requireContext().getSystemService(ClipboardManager::class.java)!!
                .setPrimaryClip(ClipData.newPlainText("iccid", profile.iccid))
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2)
                Toast.makeText(requireContext(), CommonR.string.toast_iccid_copied, Toast.LENGTH_SHORT).show()
            true
        }
    }

    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        super.onCreateOptionsMenu(menu, inflater)
        inflater.inflate(R.menu.fragment_sim_toolkit, menu)
    }

    override fun onPrepareOptionsMenu(menu: Menu) {
        super.onPrepareOptionsMenu(menu)
        // Erasing the whole chip is intentionally unavailable in this app
        menu.findItem(CommonR.id.euicc_memory_reset).isVisible = false
        menu.findItem(R.id.open_sim_toolkit).apply {
            intent = stk[slotId]
            isVisible = intent != null
        }
    }

    override fun onOptionsItemSelected(item: MenuItem) = when (item.itemId) {
        R.id.open_sim_toolkit -> {
            SIMToolkit.getDisabledPackageName(item.intent)?.also { packageName ->
                val label = requireContext().packageManager.getApplicationLabel(packageName)
                val message = getString(R.string.toast_prompt_to_enable_sim_toolkit, label)
                Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
            }
            super.onOptionsItemSelected(item) // handling intent
        }

        CommonR.id.euicc_memory_reset -> true

        else -> super.onOptionsItemSelected(item)
    }
}

private fun PackageManager.getApplicationLabel(packageName: String): CharSequence =
    getApplicationLabel(getApplicationInfo(packageName, 0))
