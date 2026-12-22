package com.vexora.ai

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import retrofit2.HttpException
import java.io.IOException

data class VexoraUiState(
    val sessionId: String = "",
    val sessions: List<ChatSession> = emptyList(),
    val currentTitle: String = "New chat",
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
            val id = store.session()
            val sessions = store.sessions()
            _state.value = _state.value.copy(
                sessionId = id,
                sessions = sessions,
                currentTitle = sessions.firstOrNull { it.id == id }?.title ?: "New chat",
                messages = store.messages(id),
                memories = store.memories()
            )
            refreshMemories()
        }
    }

    private suspend fun persist(sessionId: String, list: List<ChatMessage>) {
        store.saveMessages(sessionId, list)
        _state.value = _state.value.copy(sessions = store.sessions())
    }

    private data class PendingChatRequest(
        val message: String,
        val imageBase64: String?,
        val imageUri: String?,
        val imageMimeType: String,
        val fileName: String?,
        val fileBase64: String?,
        val fileMimeType: String?
    )

    private var lastRequest: PendingChatRequest? = null

    fun send(message: String, imageBase64: String? = null, imageUri: String? = null, imageMimeType: String = "image/jpeg", fileName: String? = null, fileBase64: String? = null, fileMimeType: String? = null) {
        if (message.isBlank() && imageBase64 == null && fileBase64 == null) return
        if (_state.value.sending) return
        val submission = PendingChatRequest(message, imageBase64, imageUri, imageMimeType, fileName, fileBase64, fileMimeType)
        lastRequest = submission
        viewModelScope.launch {
            val sessionId = _state.value.sessionId.ifBlank { store.session() }
            if (_state.value.sessionId.isBlank()) {
                _state.value = _state.value.copy(sessionId = sessionId)
            }
            val previousMessages = if (_state.value.sessionId == sessionId) _state.value.messages else store.messages(sessionId)
            val user = ChatMessage(
                role = "user",
                text = message.ifBlank { fileName?.let { "Attached: $it" } ?: if (imageBase64 != null) "Image attached" else "" },
                imageUri = imageUri
            )
            val pending = previousMessages + user
            if (_state.value.sessionId == sessionId) {
                _state.value = _state.value.copy(sessionId = sessionId, messages = pending, sending = true, error = null)
            } else {
                _state.value = _state.value.copy(sending = true, error = null)
            }
            persist(sessionId, pending)
            try {
                val response = ApiClient.api.chat(ChatRequest(sessionId, message, imageBase64, imageMimeType, fileName, fileBase64, fileMimeType))
                val updated = pending + ChatMessage(role = "assistant", text = response.reply, imageUrl = response.image_url)
                persist(sessionId, updated)
                _state.value = if (_state.value.sessionId == sessionId) {
                    _state.value.copy(messages = updated, sending = false, error = null, online = true)
                } else {
                    _state.value.copy(sending = false, online = true)
                }
            } catch (e: Exception) {
                val detail = when {
                    e is HttpException && e.code() == 429 -> "Rate limit reached (429). Please wait and try again."
                    e is HttpException && e.code() == 413 -> "Attachment is too large. Choose a file under 8 MB."
                    e is HttpException && e.code() == 415 -> "This file type is not supported by the current backend provider."
                    e is IOException -> "You appear to be offline. Check your connection and retry."
                    e is HttpException -> "Request failed (${e.code()}): ${e.response()?.errorBody()?.string() ?: e.message()}"
                    else -> e.message ?: "Network error. Check your connection and retry."
                }
                if (_state.value.sessionId == sessionId) {
                    _state.value = _state.value.copy(sending = false, online = false, error = detail)
                } else {
                    _state.value = _state.value.copy(sending = false, online = false)
                }
            }
        }
    }

    fun retryLast() {
        val current = _state.value
        val last = current.messages.lastOrNull { it.role == "user" } ?: return
        val retry = lastRequest ?: PendingChatRequest(last.text, null, last.imageUri, "image/jpeg", null, null, null)
        viewModelScope.launch {
            val cleaned = current.messages.dropLast(1)
            _state.value = _state.value.copy(messages = cleaned, error = null)
            persist(current.sessionId, cleaned)
            send(retry.message, retry.imageBase64, retry.imageUri, retry.imageMimeType, retry.fileName, retry.fileBase64, retry.fileMimeType)
        }
    }

    fun newChat() {
        lastRequest = null
        viewModelScope.launch {
            val id = store.newSession()
            _state.value = _state.value.copy(sessionId = id, sessions = store.sessions(), currentTitle = "New chat", messages = emptyList(), error = null)
        }
    }

    fun openSession(id: String) {
        lastRequest = null
        viewModelScope.launch {
            val messages = store.openSession(id)
            val sessions = store.sessions()
            _state.value = _state.value.copy(sessionId = id, sessions = sessions, currentTitle = sessions.firstOrNull { it.id == id }?.title ?: "New chat", messages = messages, error = null)
        }
    }

    fun clearChat() {
        val id = _state.value.sessionId
        viewModelScope.launch {
            store.clearMessages(id)
            _state.value = _state.value.copy(messages = emptyList(), error = null)
            persist(id, emptyList())
        }
    }

    fun renameCurrent(name: String) {
        val clean = name.trim().take(60)
        if (clean.isBlank()) return
        val id = _state.value.sessionId
        viewModelScope.launch {
            store.renameSession(id, clean)
            _state.value = _state.value.copy(currentTitle = clean, sessions = store.sessions(), error = null)
        }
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
