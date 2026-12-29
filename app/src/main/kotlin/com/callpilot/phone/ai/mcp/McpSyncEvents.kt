package com.callpilot.phone.ai.mcp

import android.content.Context
import com.callpilot.phone.ai.AiCallSessionManager
import com.callpilot.phone.helpers.ContactsCache
import com.callpilot.phone.helpers.RecentsHelper
import com.callpilot.phone.models.Events
import com.callpilot.phone.widgets.CallPilotWidgetUpdater
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.greenrobot.eventbus.EventBus

/**
 * Lightweight process-wide revision bus so non-StateFlow Android stores
 * (`config`/`baseConfig`, `ContactsContract`, blocked numbers, speed dial,
 * dictionary) trigger immediate reactive UI refreshes whenever updated via MCP
 * or Home Screen widgets.
 */
object McpSyncEvents {
    private val _shieldsRevision = MutableStateFlow(0L)
    val shieldsRevision: StateFlow<Long> = _shieldsRevision.asStateFlow()

    private val _speedDialRevision = MutableStateFlow(0L)
    val speedDialRevision: StateFlow<Long> = _speedDialRevision.asStateFlow()

    private val _contactsRevision = MutableStateFlow(0L)
    val contactsRevision: StateFlow<Long> = _contactsRevision.asStateFlow()

    private val _dictionaryRevision = MutableStateFlow(0L)
    val dictionaryRevision: StateFlow<Long> = _dictionaryRevision.asStateFlow()

    fun notifyShieldsChanged(context: Context, invalidateCallLog: Boolean = false) {
        val appCtx = context.applicationContext ?: context
        if (invalidateCallLog) {
            runCatching { RecentsHelper(appCtx).invalidateCache() }
            runCatching { EventBus.getDefault().post(Events.RefreshCallLog) }
        }
        _shieldsRevision.update { it + 1L }
        runCatching { CallPilotWidgetUpdater.refreshAll(appCtx) }
    }

    fun notifySpeedDialChanged() {
        _speedDialRevision.update { it + 1L }
    }

    fun notifyContactsChanged(context: Context, contactId: Long = -1L) {
        val appCtx = context.applicationContext ?: context
        runCatching { ContactsCache.invalidate() }
        runCatching { RecentsHelper(appCtx).invalidateCache() }
        runCatching { EventBus.getDefault().post(Events.ContactsUpdated(contactId)) }
        _contactsRevision.update { it + 1L }
    }

    fun notifyDictionaryChanged(context: Context) {
        val appCtx = context.applicationContext ?: context
        runCatching { AiCallSessionManager.refreshVocabularyFromSettings(appCtx) }
        _dictionaryRevision.update { it + 1L }
    }

    fun resetForTests() {
        _shieldsRevision.value = 0L
        _speedDialRevision.value = 0L
        _contactsRevision.value = 0L
        _dictionaryRevision.value = 0L
    }
}
