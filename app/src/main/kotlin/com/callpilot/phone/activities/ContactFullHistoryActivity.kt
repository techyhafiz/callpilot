package com.callpilot.phone.activities

import android.os.Bundle
import android.provider.CallLog.Calls
import android.text.format.DateFormat
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallMade
import androidx.compose.material.icons.automirrored.outlined.CallMissed
import androidx.compose.material.icons.automirrored.outlined.CallReceived
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.callpilot.phone.extensions.startCallWithConfirmationCheck
import com.callpilot.phone.helpers.RecentsHelper
import com.callpilot.phone.models.RecentCall
import com.callpilot.phone.ui.components.PilotGroup
import com.callpilot.phone.ui.components.PilotHeading
import com.callpilot.phone.ui.components.RelayAvatar
import com.callpilot.phone.ui.components.RelayFlowRow
import com.callpilot.phone.ui.settings.SettingsListPage
import com.callpilot.phone.ui.theme.RelayTextTokens
import com.callpilot.phone.ui.theme.RelayTheme
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.helpers.PERMISSION_READ_CALL_LOG
import java.util.Date
import java.util.Locale

class ContactFullHistoryActivity : SimpleActivity() {
    private lateinit var seedCall: RecentCall
    private var calls by mutableStateOf<List<RecentCall>?>(null)
    private var canRead by mutableStateOf(false)
    private var loadVersion = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        seedCall = getSeedCall() ?: run {
            finish()
            return
        }
        enableEdgeToEdge()
        setContent { RelayTheme { CallHistory() } }
    }

    override fun onResume() {
        super.onResume()
        if (::seedCall.isInitialized) loadCallHistory()
    }

    private fun loadCallHistory() {
        val version = ++loadVersion
        canRead = hasPermission(PERMISSION_READ_CALL_LOG)
        if (!canRead) {
            calls = null
            return
        }
        RecentsHelper(this).getRecentCallsForNumber(seedCall) { matches ->
            runOnUiThread {
                if (isDestroyed || isFinishing || loadVersion != version) return@runOnUiThread
                calls = matches.ifEmpty {
                    if (intent.hasExtra(ContactCallHistoryActivity.EXTRA_CALL_ID)) listOf(seedCall) else emptyList()
                }.sortedByDescending { it.startTS }
            }
        }
    }

    private fun RecentCall.date() = Date(if (startTS > 10_000_000_000L) startTS else startTS * 1000L)

    private fun RecentCall.kind(): String = when (type) {
        Calls.OUTGOING_TYPE -> "Outgoing"
        Calls.INCOMING_TYPE, Calls.ANSWERED_EXTERNALLY_TYPE -> "Incoming"
        Calls.BLOCKED_TYPE -> "Blocked"
        Calls.REJECTED_TYPE -> "Declined"
        Calls.MISSED_TYPE -> "Missed"
        Calls.VOICEMAIL_TYPE -> "Voicemail"
        else -> "Call"
    }

    @Composable
    private fun CallHistory() {
        var filter by rememberSaveable { mutableStateOf("All") }
        val name = seedCall.name.ifBlank { seedCall.phoneNumber.ifBlank { "Unknown caller" } }
        val missed = setOf("Missed", "Blocked", "Declined")
        val dayGroups = remember(calls, filter) {
            val date = DateFormat.getMediumDateFormat(this)
            calls.orEmpty().filter {
                when (filter) {
                    "All" -> true
                    "Missed" -> it.kind() in missed
                    else -> filter == it.kind()
                }
            }.groupBy { date.format(it.date()) }
        }
        SettingsListPage("Call history", back = { finish() }) {
            item {
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RelayAvatar(seedCall.photoUri, name, size = 58.dp)
                    Column(Modifier.weight(1f)) {
                        Text(name, style = RelayTextTokens.headlineMd)
                        if (name != seedCall.phoneNumber) Text(seedCall.phoneNumber, style = RelayTextTokens.bodyMd)
                    }
                }
            }
            if (!canRead) {
                item {
                    Button(onClick = { handlePermission(PERMISSION_READ_CALL_LOG) { if (it) loadCallHistory() } }) {
                        Text("Allow access to call history")
                    }
                }
            } else {
                item {
                    RelayFlowRow(Modifier.fillMaxWidth()) {
                        listOf("All", "Incoming", "Outgoing", "Missed").forEach { option ->
                            FilterChip(selected = filter == option, onClick = { filter = option }, label = { Text(option) })
                        }
                    }
                }
                if (calls == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                else if (dayGroups.isEmpty()) item {
                    Text(if (filter == "All") "No calls yet" else "No ${filter.lowercase()} calls",
                        Modifier.padding(vertical = 16.dp), style = RelayTextTokens.bodyLg)
                }
                dayGroups.forEach { (date, group) ->
                    item { PilotHeading(date) }
                    items(group) { entry -> HistoryEntry(entry, entry.kind() in missed) }
                }
            }
        }
    }

    @Composable
    private fun HistoryEntry(call: RecentCall, missed: Boolean) {
        val time = DateFormat.getTimeFormat(this).format(call.date())
        val details = listOfNotNull(
            time, if (missed || call.duration <= 0) null else String.format(Locale.getDefault(), "%d:%02d", call.duration / 60, call.duration % 60),
            if (call.simID != -1) "SIM ${call.simID}" else null,
        )
        PilotGroup {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(when {
                    missed -> Icons.AutoMirrored.Outlined.CallMissed
                    call.type == Calls.OUTGOING_TYPE -> Icons.AutoMirrored.Outlined.CallMade
                    else -> Icons.AutoMirrored.Outlined.CallReceived
                }, null, tint = if (missed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text(call.kind(), style = RelayTextTokens.titleMd)
                    Text(details.joinToString(" · "), style = RelayTextTokens.bodyMd)
                    if (call.phoneNumber != seedCall.phoneNumber) Text(call.phoneNumber, style = RelayTextTokens.bodyMd)
                }
                if (!call.isUnknownNumber && call.phoneNumber.any(Char::isDigit)) {
                    IconButton(onClick = { startCallWithConfirmationCheck(call.phoneNumber, call.name) }) {
                        Icon(Icons.Outlined.Call, "Call ${call.phoneNumber}", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }

    private fun getSeedCall(): RecentCall? {
        if (!intent.hasExtra(ContactCallHistoryActivity.EXTRA_CALL_ID) &&
            intent.getStringExtra(ContactCallHistoryActivity.EXTRA_PHONE_NUMBER).isNullOrBlank()
        ) {
            return null
        }

        return RecentCall(
            id = intent.getIntExtra(ContactCallHistoryActivity.EXTRA_CALL_ID, 0),
            phoneNumber = intent.getStringExtra(ContactCallHistoryActivity.EXTRA_PHONE_NUMBER).orEmpty(),
            name = intent.getStringExtra(ContactCallHistoryActivity.EXTRA_NAME).orEmpty(),
            photoUri = intent.getStringExtra(ContactCallHistoryActivity.EXTRA_PHOTO_URI).orEmpty(),
            startTS = intent.getLongExtra(ContactCallHistoryActivity.EXTRA_START_TS, 0L),
            duration = intent.getIntExtra(ContactCallHistoryActivity.EXTRA_DURATION, 0),
            type = intent.getIntExtra(ContactCallHistoryActivity.EXTRA_TYPE, Calls.INCOMING_TYPE),
            simID = intent.getIntExtra(ContactCallHistoryActivity.EXTRA_SIM_ID, -1),
            simColor = intent.getIntExtra(ContactCallHistoryActivity.EXTRA_SIM_COLOR, -1),
            specificNumber = intent.getStringExtra(ContactCallHistoryActivity.EXTRA_SPECIFIC_NUMBER).orEmpty(),
            specificType = intent.getStringExtra(ContactCallHistoryActivity.EXTRA_SPECIFIC_TYPE).orEmpty(),
            isUnknownNumber = intent.getBooleanExtra(ContactCallHistoryActivity.EXTRA_IS_UNKNOWN_NUMBER, false),
        )
    }
}
