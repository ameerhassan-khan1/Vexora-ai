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
import java.net.SocketTimeoutException
import java.util.UUID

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
    val voiceMode: Boolean = false,
    val isAuthenticated: Boolean = false,
    val authBusy: Boolean = false,
    val authError: String? = null
)

class ChatViewModel(app: Application) : AndroidViewModel(app) {
    private val store = LocalStore(app)
    private val tokenStore = TokenStore(app)
    private val _state = MutableStateFlow(VexoraUiState())
    val state: StateFlow<VexoraUiState> = _state.asStateFlow()

    init {
        ApiClient.setTokenProvider { tokenStore.accessToken() }
        _state.value = _state.value.copy(isAuthenticated = !tokenStore.accessToken().isNullOrBlank())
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
            if (_state.value.isAuthenticated) {
                runCatching { syncCloudHistoryInternal() }
                refreshMemories()
            }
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
        val fileMimeType: String?,
        val clientMessageId: String
    )

    private var lastRequest: PendingChatRequest? = null

    fun send(message: String, imageBase64: String? = null, imageUri: String? = null, imageMimeType: String = "image/jpeg", fileName: String? = null, fileBase64: String? = null, fileMimeType: String? = null, clientMessageId: String = UUID.randomUUID().toString()) {
        if (message.isBlank() && imageBase64 == null && fileBase64 == null) return
        if (_state.value.sending) return
        val submission = PendingChatRequest(message, imageBase64, imageUri, imageMimeType, fileName, fileBase64, fileMimeType, clientMessageId)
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
                imageUri = imageUri,
                clientMessageId = clientMessageId
            )
            val pending = previousMessages + user
            if (_state.value.sessionId == sessionId) {
                _state.value = _state.value.copy(sessionId = sessionId, messages = pending, sending = true, error = null)
            } else {
                _state.value = _state.value.copy(sending = true, error = null)
            }
            persist(sessionId, pending)
            try {
                val response = ApiClient.api.chat(ChatRequest(sessionId, message, imageBase64, imageMimeType, fileName, fileBase64, fileMimeType, submission.clientMessageId))
                val updated = pending + ChatMessage(role = "assistant", text = response.reply, imageUrl = response.image_url, clientMessageId = submission.clientMessageId)
                persist(sessionId, updated)
                runCatching { syncCloudHistoryInternal() }
                _state.value = if (_state.value.sessionId == sessionId) {
                    _state.value.copy(messages = updated, sending = false, error = null, online = true)
                } else {
                    _state.value.copy(sending = false, online = true)
                }
            } catch (e: Exception) {
                val detail = when {
                    e is HttpException && e.code() == 401 -> "Your session expired. Please sign in again."
                    e is HttpException && e.code() == 429 -> "Rate limit reached (429). Please wait and try again."
                    e is SocketTimeoutException -> "The request timed out. Check your connection and retry."
                    e is HttpException && e.code() == 413 -> "Attachment is too large. Choose a file under 8 MB."
                    e is HttpException && e.code() == 415 -> "This file type is not supported by the current backend provider."
                    e is IOException -> "You appear to be offline. Check your connection and retry."
                    e is HttpException -> "Request failed (${e.code()}): ${e.response()?.errorBody()?.string() ?: e.message()}"
                    else -> e.message ?: "Network error. Check your connection and retry."
                }
                if (e is HttpException && e.code() == 401) {
                    tokenStore.clear()
                    _state.value = _state.value.copy(isAuthenticated = false, authError = detail)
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
        val retry = lastRequest ?: PendingChatRequest(last.text, null, last.imageUri, "image/jpeg", null, null, null, last.clientMessageId ?: UUID.randomUUID().toString())
        viewModelScope.launch {
            val cleaned = current.messages.dropLast(1)
            _state.value = _state.value.copy(messages = cleaned, error = null)
            persist(current.sessionId, cleaned)
            send(retry.message, retry.imageBase64, retry.imageUri, retry.imageMimeType, retry.fileName, retry.fileBase64, retry.fileMimeType, retry.clientMessageId)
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

    private suspend fun syncCloudHistoryInternal() {
        val remoteSessions = ApiClient.api.listSessions().sessions
        remoteSessions.forEach { remote ->
            val remoteMessages = ApiClient.api.listSessionMessages(remote.session_id).messages.map { item ->
                ChatMessage(role = item.role, text = item.content, clientMessageId = item.client_message_id)
            }
            store.mergeCloudSession(remote.session_id, remote.title, remoteMessages)
        }
        val sessions = store.sessions()
        _state.value = _state.value.copy(sessions = sessions)
        val currentId = _state.value.sessionId
        if (currentId.isNotBlank() && _state.value.messages.isEmpty()) {
            _state.value = _state.value.copy(messages = store.messages(currentId))
        }
    }

    fun syncCloudHistory() {
        if (!_state.value.isAuthenticated) return
        viewModelScope.launch {
            runCatching { syncCloudHistoryInternal() }.onFailure { error ->
                _state.value = _state.value.copy(error = "Cloud history sync failed: ${error.message ?: "network error"}")
            }
        }
    }

    fun authenticate(email: String, password: String, createAccount: Boolean = false) {
        if (email.isBlank() || password.length < 6) {
            _state.value = _state.value.copy(authError = "Enter a valid email and a password of at least 6 characters.")
            return
        }
        if (BuildConfig.SUPABASE_PUBLISHABLE_KEY.isBlank()) {
            _state.value = _state.value.copy(authError = "SUPABASE_PUBLISHABLE_KEY is not configured in the Android build.")
            return
        }
        viewModelScope.launch {
            _state.value = _state.value.copy(authBusy = true, authError = null)
            try {
                val credentials = AuthCredentials(email.trim(), password)
                val result = if (createAccount) ApiClient.authApi.signUp(BuildConfig.SUPABASE_PUBLISHABLE_KEY, credentials)
                    else ApiClient.authApi.signIn(BuildConfig.SUPABASE_PUBLISHABLE_KEY, credentials)
                val access = result.access_token
                if (access.isNullOrBlank()) {
                    _state.value = _state.value.copy(authBusy = false, authError = result.msg ?: "Check your email to confirm your account, then sign in.")
                    return@launch
                }
                tokenStore.save(access, result.refresh_token)
                _state.value = _state.value.copy(isAuthenticated = true, authBusy = false, authError = null, error = null)
                runCatching { syncCloudHistoryInternal() }
                refreshMemories()
            } catch (e: Exception) {
                val message = if (e is HttpException) e.response()?.errorBody()?.string() ?: e.message() else e.message
                _state.value = _state.value.copy(authBusy = false, authError = message ?: "Authentication failed.")
            }
        }
    }

    fun signOut() {
        tokenStore.clear()
        _state.value = _state.value.copy(isAuthenticated = false, authBusy = false, authError = null, memories = emptyList())
    }

    fun refreshMemories() {
        viewModelScope.launch {
            if (!_state.value.isAuthenticated) return@launch
            runCatching { ApiClient.api.listMemories().memories }.onSuccess { remote ->
                remote.forEach { store.addMemory(SavedMemory(it.key, it.value)) }
                _state.value = _state.value.copy(memories = store.memories())
            }
        }
    }

    fun saveMemory(key: String, value: String) {
        if (key.isBlank() || value.isBlank()) return
        if (!_state.value.isAuthenticated) { _state.value = _state.value.copy(authError = "Sign in to save memories."); return }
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
