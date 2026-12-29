package com.callpilot.phone.activities

import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.callpilot.phone.ai.mcp.McpSyncEvents
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import com.callpilot.phone.ui.settings.BlockedCaller
import com.callpilot.phone.ui.settings.BlockedCallersPage
import com.callpilot.phone.ui.settings.CallFilter
import com.callpilot.phone.ui.theme.RelayTheme
import android.os.Bundle
import android.widget.EditText
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.*
import org.fossify.commons.helpers.*
import org.fossify.commons.models.BlockedNumber
import com.callpilot.phone.R
import com.callpilot.phone.extensions.config

class ManageBlockedNumbersActivity : SimpleActivity() {
    private var blockedNumbers: List<BlockedNumber> = emptyList()
    private var entries by mutableStateOf<List<BlockedCaller>?>(null)
    private var filters by mutableStateOf(emptySet<CallFilter>())
    private var loadVersion = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                McpSyncEvents.shieldsRevision.drop(1).collect {
                    readFilters()
                    updateBlockedNumbers()
                }
            }
        }
        setContent {
            RelayTheme {
                BlockedCallersPage(
                    entries = entries, filters = filters, update = ::updateFilter,
                    add = { if (isPhonexaDefaultDialer()) showAddBlockedNumberDialog() else showDefaultDialerDialog() },
                    unblock = { number ->
                        blockedNumbers.firstOrNull { it.number == number }?.let(::askConfirmDeleteBlockedNumber)
                    },
                    back = { finish() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        readFilters()
        updateBlockedNumbers()
    }

    private fun readFilters() {
        filters = buildSet {
            if (config.blockUnknownNumbers) add(CallFilter.UNKNOWN)
            if (config.blockHiddenNumbers) add(CallFilter.HIDDEN)
            if (config.block140Telemarketers) add(CallFilter.PROMOTIONAL)
        }
    }

    private fun updateFilter(filter: CallFilter, enabled: Boolean) {
        fun save(value: Boolean) {
            when (filter) {
                CallFilter.UNKNOWN -> {
                    config.blockUnknownNumbers = value
                    if (value) config.jarvisAutoAnswerUnknownCalls = false
                }
                CallFilter.HIDDEN -> config.blockHiddenNumbers = value
                CallFilter.PROMOTIONAL -> config.block140Telemarketers = value
            }
            readFilters()
        }
        if (enabled && isQPlus() && !isCallScreeningRoleHeld()) {
            requestCallScreeningRole { granted ->
                val available = granted || (filter == CallFilter.PROMOTIONAL && isPhonexaDefaultDialer())
                save(available)
                if (!available) toast(org.fossify.commons.R.string.must_make_default_caller_id_app, length = android.widget.Toast.LENGTH_LONG)
            }
        } else save(enabled)
    }

    private fun updateBlockedNumbers() {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            val version = ++loadVersion
            val format = config.formatPhoneNumbers
            ensureBackgroundThread {
                getBlockedNumbersWithContact { numbers ->
                    val rows = numbers.map { caller ->
                        BlockedCaller(caller.number, if (format) caller.number.formatPhoneNumber() else caller.number, caller.contactName)
                    }
                    runOnUiThread {
                        if (!isDestroyed && !isFinishing && loadVersion == version) {
                            blockedNumbers = numbers
                            entries = rows
                        }
                    }
                }
            }
        }
    }

    private fun askConfirmDeleteBlockedNumber(blockedNumber: BlockedNumber) {
        if (!isPhonexaDefaultDialer()) {
            showDefaultDialerDialog()
            return
        }
        val message = String.format(getString(R.string.unblock_number_confirmation), blockedNumber.number)
        ConfirmationDialog(this, message) {
            ensureBackgroundThread {
                deleteBlockedNumber(blockedNumber.number)
                com.callpilot.phone.helpers.RecentsHelper(applicationContext).invalidateCache()
                org.greenrobot.eventbus.EventBus.getDefault().post(com.callpilot.phone.models.Events.RefreshCallLog)
                updateBlockedNumbers()
            }
        }
    }

    private fun showAddBlockedNumberDialog() {
        val dialogView = layoutInflater.inflate(org.fossify.commons.R.layout.dialog_add_blocked_number, null)
        val editText = dialogView.findViewById<EditText>(org.fossify.commons.R.id.add_blocked_number_edittext)

        getAlertDialogBuilder()
            .setTitle(R.string.add_a_blocked_number)
            .setView(dialogView)
            .setPositiveButton(org.fossify.commons.R.string.ok) { dialog, _ ->
                val number = editText?.text?.toString()?.trim().orEmpty()
                val isValidDialable = number.any { it.isDigit() } && number.all { it.isDigit() || it in "+#*()- ." }
                if (isValidDialable) {
                    if (blockedNumbers.any { it.number == number }) {
                        toast("Number is already blocked")
                        return@setPositiveButton
                    }
                    ensureBackgroundThread {
                        addBlockedNumber(number)
                        com.callpilot.phone.helpers.RecentsHelper(applicationContext).invalidateCache()
                        org.greenrobot.eventbus.EventBus.getDefault().post(com.callpilot.phone.models.Events.RefreshCallLog)
                        updateBlockedNumbers()
                    }
                } else {
                    toast(org.fossify.commons.R.string.invalid_destination)
                }
                dialog.dismiss()
            }
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .show()
    }
}
