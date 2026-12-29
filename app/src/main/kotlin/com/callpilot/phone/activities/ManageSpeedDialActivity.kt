package com.callpilot.phone.activities

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.callpilot.phone.ai.mcp.McpSyncEvents
import com.callpilot.phone.dialogs.SelectContactDialog
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import com.callpilot.phone.extensions.config
import com.callpilot.phone.extensions.getNameToDisplay
import com.callpilot.phone.helpers.ContactsCache
import com.callpilot.phone.models.SpeedDial
import com.callpilot.phone.ui.settings.SpeedDialPage
import com.callpilot.phone.ui.theme.RelayTheme
import com.google.gson.Gson
import org.fossify.commons.dialogs.RadioGroupDialog
import org.fossify.commons.extensions.getPhoneNumberTypeText
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.PERMISSION_READ_CONTACTS
import org.fossify.commons.models.PhoneNumber
import org.fossify.commons.models.RadioItem

class ManageSpeedDialActivity : SimpleActivity() {
    private var shortcuts by mutableStateOf<List<SpeedDial>>(emptyList())
    private var loading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        shortcuts = config.getSpeedDialValues().sortedBy { it.id }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                McpSyncEvents.speedDialRevision.drop(1).collect {
                    shortcuts = config.getSpeedDialValues().sortedBy { it.id }
                }
            }
        }
        setContent {
            RelayTheme {
                SpeedDialPage(
                    entries = shortcuts,
                    assign = ::chooseContact,
                    remove = { ids ->
                        save(shortcuts.map { if (it.id in ids) SpeedDial(it.id, "", "") else it })
                    },
                    back = { finish() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        shortcuts = config.getSpeedDialValues().sortedBy { it.id }
    }

    private fun save(updated: List<SpeedDial>) {
        config.speedDial = Gson().toJson(updated)
        shortcuts = updated
    }

    private fun chooseContact(entry: SpeedDial) {
        if (loading) return
        loading = true
        handlePermission(PERMISSION_READ_CONTACTS) { granted ->
            if (!granted) {
                loading = false
                toast(org.fossify.commons.R.string.no_contacts_permission)
                return@handlePermission
            }
            ContactsCache.getContacts(this) { contacts ->
                runOnUiThread {
                    loading = false
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (contacts.isEmpty()) {
                        toast(org.fossify.commons.R.string.no_contacts_found)
                        return@runOnUiThread
                    }
                    SelectContactDialog(this, contacts) { person ->
                        val numbers = person.phoneNumbers.filter { it.value.isNotBlank() }
                        val assign: (PhoneNumber) -> Unit = { number ->
                            val updated = entry.copy(displayName = person.getNameToDisplay(this),
                                number = number.value, type = number.type, label = number.label)
                            save(shortcuts.map { if (it.id == entry.id) updated else it })
                        }
                        when (numbers.size) {
                            0 -> toast(org.fossify.commons.R.string.no_phone_number_found)
                            1 -> assign(numbers.first())
                            else -> {
                                val options = numbers.mapIndexed { index, item ->
                                    RadioItem(index, "${item.value} (${getPhoneNumberTypeText(item.type, item.label)})", item)
                                }
                                RadioGroupDialog(this, ArrayList(options), checkedItemId = numbers.indexOfFirst { it.value == entry.number }) {
                                    assign(it as PhoneNumber)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
