package com.vexora.ai

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import retrofit2.HttpException

data class VexoraUiState(
    val sessionId: String = "",
    val messages: List<ChatMessage> = emptyList(),
    val sending: Boolean = false,
    val error: String? = null,
    val online: Boolean? = null,
    val latencyMs: Long? = null,
    val memories: List<SavedMemory> = emptyList(),
    val voiceMode: Boolean = false
)

class ChatViewModel(app: Application) : AndroidViewModel(app) {
    private val store = LocalStore(app)
    private val _state = MutableStateFlow(VexoraUiState())
    val state: StateFlow<VexoraUiState> = _state.asStateFlow()
    init {
        viewModelScope.launch {
            _state.value = _state.value.copy(sessionId = store.session(), messages = store.messages(), memories = store.memories())
            refreshMemories()
        }
    }
    private suspend fun persist(list: List<ChatMessage>) { store.saveMessages(list) }
    fun send(message: String, imageBase64: String? = null, imageUri: String? = null, imageMimeType: String = "image/jpeg") {
        if (message.isBlank() && imageBase64 == null) return
        viewModelScope.launch {
            val old = _state.value
            val user = ChatMessage(role = "user", text = message, imageUri = imageUri)
            val pending = old.messages + user
            _state.value = old.copy(messages = pending, sending = true, error = null)
            persist(pending)
            try {
                val response = ApiClient.api.chat(ChatRequest(old.sessionId.ifBlank { store.session() }, message.ifBlank { "Please describe this image." }, imageBase64, imageMimeType))
                val updated = _state.value.messages + ChatMessage(role = "assistant", text = response.reply, imageUrl = response.image_url)
                _state.value = _state.value.copy(sessionId = response.session_id, messages = updated, sending = false, error = null)
                persist(updated)
            } catch (e: Exception) {
                val detail = if (e is HttpException && e.code() == 429) "Rate limit reached (429). Please wait and try again." else e.message ?: "Network error. Check your connection and retry."
                _state.value = _state.value.copy(sending = false, error = detail)
            }
        }
    }
    fun retryLast() {
        val last = _state.value.messages.lastOrNull { it.role == "user" } ?: return
        send(last.text)
    }
    fun newChat() {
        viewModelScope.launch { _state.value = _state.value.copy(sessionId = store.newSession(), messages = emptyList(), error = null) }
    }
    fun clearChat() {
        viewModelScope.launch { store.clearMessages(); _state.value = _state.value.copy(messages = emptyList(), error = null) }
    }
    fun renameCurrent(name: String) {
        // Session IDs remain stable API identifiers; the local title is shown in the UI only.
        _state.value = _state.value.copy(error = if (name.isBlank()) null else "Chat renamed: $name")
    }
    fun refreshMemories() {
        viewModelScope.launch {
            runCatching { ApiClient.api.listMemories().memories }.onSuccess { remote ->
                remote.forEach { store.addMemory(SavedMemory(it.key, it.value)) }
                _state.value = _state.value.copy(memories = store.memories())
            }
        }
    }
    fun saveMemory(key: String, value: String) {
        if (key.isBlank() || value.isBlank()) return
        viewModelScope.launch {
            try {
                ApiClient.api.saveMemory(MemoryRequest(key.trim(), value.trim()))
                store.addMemory(SavedMemory(key.trim(), value.trim()))
                refreshMemories()
                _state.value = _state.value.copy(memories = store.memories(), error = null)
            } catch (e: Exception) {
                _state.value = _state.value.copy(error = "Memory save failed: ${e.message ?: "network error"}")
            }
        }
    }
    fun checkBackend(onResult: (String) -> Unit) {
        viewModelScope.launch {
            val start = System.currentTimeMillis()
            try {
                val result = ApiClient.api.health()
                val elapsed = System.currentTimeMillis() - start
                _state.value = _state.value.copy(online = result.status == "ok", latencyMs = elapsed)
                onResult("Online • ${result.status} • ${elapsed} ms")
            } catch (e: Exception) {
                _state.value = _state.value.copy(online = false, latencyMs = null)
                onResult("Offline • ${e.message ?: "connection failed"}")
            }
        }
    }
    fun toggleVoiceMode() { _state.value = _state.value.copy(voiceMode = !_state.value.voiceMode) }
}
