package com.vexora.ai

import android.app.Application
import android.os.BatteryManager
import android.os.Build
import android.content.IntentFilter
import java.util.Locale
import android.content.Intent
import android.net.Uri
import android.util.Base64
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
import java.security.MessageDigest
import java.security.SecureRandom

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
    val authError: String? = null,
    val deviceStatus: String? = null,
    val vexoraId: String? = null,
    val ownerRequests: List<OwnerDeviceRequest> = emptyList(),
    val ownerError: String? = null
)

class ChatViewModel(app: Application) : AndroidViewModel(app) {
    private val store = LocalStore(app)
    private val tokenStore = TokenStore(app)
    private val _state = MutableStateFlow(VexoraUiState())
    val state: StateFlow<VexoraUiState> = _state.asStateFlow()

    init {
        ApiClient.setTokenProvider { tokenStore.accessToken() }
        ApiClient.setDeviceIdProvider {
            val prefs = app.getSharedPreferences("vexora_device", android.content.Context.MODE_PRIVATE)
            prefs.getString("device_id", null) ?: UUID.randomUUID().toString().also {
                prefs.edit().putString("device_id", it).apply()
            }
        }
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
                runCatching { registerDeviceInternal() }
                runCatching { syncCloudHistoryInternal() }
                refreshMemories()
            }
        }
    }

    /**
     * Refresh an expired Supabase access token once, then retry the same
     * idempotent API operation. Refresh tokens remain encrypted in TokenStore.
     */
    private suspend fun <T> withAuthRetry(request: suspend () -> T): T {
        try {
            return request()
        } catch (error: HttpException) {
            if (error.code() != 401) throw error
            val refreshToken = tokenStore.refreshToken() ?: throw error
            if (BuildConfig.SUPABASE_PUBLISHABLE_KEY.isBlank()) throw error
            val refreshed = try {
                ApiClient.authApi.refresh(
                    BuildConfig.SUPABASE_PUBLISHABLE_KEY,
                    RefreshCredentials(refreshToken)
                )
            } catch (refreshError: Exception) {
                if (refreshError is HttpException && refreshError.code() in listOf(400, 401, 403)) {
                    tokenStore.clear()
                    _state.value = _state.value.copy(
                        isAuthenticated = false,
                        authError = "Your session expired. Please sign in again."
                    )
                }
                throw error
            }
            val access = refreshed.access_token
            if (access.isNullOrBlank()) {
                tokenStore.clear()
                _state.value = _state.value.copy(
                    isAuthenticated = false,
                    authError = "Your session expired. Please sign in again."
                )
                throw error
            }
            tokenStore.save(access, refreshed.refresh_token ?: refreshToken)
            _state.value = _state.value.copy(isAuthenticated = true, authError = null)
            return request()
        }
    }

    private suspend fun registerDeviceInternal() {
        val app = getApplication<Application>()
        val prefs = app.getSharedPreferences("vexora_device", android.content.Context.MODE_PRIVATE)
        val deviceId = prefs.getString("device_id", null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("device_id", it).apply()
        }
        val countryCode = (prefs.getString("country_code", null) ?: Locale.getDefault().country).uppercase(Locale.ROOT)
        if (!countryCode.matches(Regex("^[A-Z]{2}$"))) {
            _state.value = _state.value.copy(deviceStatus = "country_required", authError = "Set your phone's region before requesting device approval.")
            return
        }
        val battery = app.getSystemService(android.content.Context.BATTERY_SERVICE) as? BatteryManager
        val batteryPercent = battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }
        val batteryIntent = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val batteryStatus = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = batteryStatus == BatteryManager.BATTERY_STATUS_CHARGING || batteryStatus == BatteryManager.BATTERY_STATUS_FULL
        val payload = DeviceRegistrationRequest(
            device_id = deviceId,
            device_name = "${Build.MANUFACTURER} ${Build.MODEL}".take(120),
            android_version = Build.VERSION.RELEASE,
            app_version = BuildConfig.VERSION_NAME,
            battery_percent = batteryPercent,
            is_charging = isCharging,
            country_code = countryCode
        )
        try {
            val result = withAuthRetry { ApiClient.api.registerDevice(payload) }
            _state.value = _state.value.copy(deviceStatus = result.status, vexoraId = result.vexora_id)
            if (result.status != "approved") {
                _state.value = _state.value.copy(error = "This device is ${result.status}. Vexora access will be available after Owner approval.")
            }
        } catch (e: Exception) {
            _state.value = _state.value.copy(deviceStatus = "request_failed", error = "Device approval request failed: ${e.message ?: "network error"}")
        }
    }

    fun registerDevice() {
        if (!_state.value.isAuthenticated) return
        viewModelScope.launch { registerDeviceInternal() }
    }

    fun updateCountryCode(value: String) {
        val normalized = value.trim().uppercase(Locale.ROOT)
        if (!normalized.matches(Regex("^[A-Z]{2}$"))) {
            _state.value = _state.value.copy(error = "Enter a valid two-letter country code, such as PK or IN.")
            return
        }
        getApplication<Application>().getSharedPreferences("vexora_device", android.content.Context.MODE_PRIVATE)
            .edit().putString("country_code", normalized).apply()
        _state.value = _state.value.copy(error = null)
        registerDevice()
    }

    fun loadOwnerRequests() {
        if (!_state.value.isAuthenticated) return
        viewModelScope.launch {
            try {
                val result = withAuthRetry { ApiClient.api.ownerDeviceRequests() }
                _state.value = _state.value.copy(ownerRequests = result.requests, ownerError = null)
            } catch (e: Exception) {
                val detail = if (e is HttpException) e.response()?.errorBody()?.string() ?: e.message() else e.message
                _state.value = _state.value.copy(ownerError = detail ?: "Could not load Owner requests.")
            }
        }
    }

    fun decideDevice(requestId: String, status: String) {
        if (status !in setOf("approved", "rejected", "revoked")) return
        viewModelScope.launch {
            try {
                withAuthRetry { ApiClient.api.decideDevice(requestId, DeviceDecisionRequest(status)) }
                loadOwnerRequests()
            } catch (e: Exception) {
                val detail = if (e is HttpException) e.response()?.errorBody()?.string() ?: e.message() else e.message
                _state.value = _state.value.copy(ownerError = detail ?: "Could not update device access.")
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
                val response = withAuthRetry { ApiClient.api.chat(ChatRequest(sessionId, message, imageBase64, imageMimeType, fileName, fileBase64, fileMimeType, submission.clientMessageId)) }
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

    fun editMessage(messageId: String, updatedText: String) {
        val clean = updatedText.trim()
        if (clean.isBlank()) return
        val sessionId = _state.value.sessionId
        viewModelScope.launch {
            val current = _state.value.messages
            val updated = current.map { message ->
                if (message.id == messageId && message.role == "user") message.copy(text = clean) else message
            }
            if (updated == current) return@launch
            _state.value = _state.value.copy(messages = updated, error = null)
            persist(sessionId, updated)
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

    fun renameSession(sessionId: String, name: String) {\n        val clean = name.trim().take(60)\n        if (clean.isBlank()) return\n        viewModelScope.launch {\n            store.renameSession(sessionId, clean)\n            _state.value = _state.value.copy(\n                currentTitle = if (_state.value.sessionId == sessionId) clean else _state.value.currentTitle,\n                sessions = store.sessions(), error = null\n            )\n        }\n    }\n\n    fun deleteSession(sessionId: String) {\n        viewModelScope.launch {\n            store.deleteSession(sessionId)\n            val remaining = store.sessions()\n            if (_state.value.sessionId == sessionId) {\n                val next = remaining.firstOrNull()\n                if (next != null) {\n                    val messages = store.openSession(next.id)\n                    _state.value = _state.value.copy(sessionId = next.id, currentTitle = next.title, messages = messages, sessions = remaining, error = null)\n                } else {\n                    val id = store.newSession()\n                    _state.value = _state.value.copy(sessionId = id, currentTitle = "New chat", messages = emptyList(), sessions = store.sessions(), error = null)\n                }\n            } else _state.value = _state.value.copy(sessions = remaining)\n        }\n    }\n\n    fun renameCurrent(name: String) {
        val clean = name.trim().take(60)
        if (clean.isBlank()) return
        val id = _state.value.sessionId
        viewModelScope.launch {
            store.renameSession(id, clean)
            _state.value = _state.value.copy(currentTitle = clean, sessions = store.sessions(), error = null)
        }
    }

    private suspend fun syncCloudHistoryInternal() {
        val remoteSessions = withAuthRetry { ApiClient.api.listSessions() }.sessions
        remoteSessions.forEach { remote ->
            val remoteMessages = withAuthRetry { ApiClient.api.listSessionMessages(remote.session_id) }.messages.map { item ->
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
                registerDeviceInternal()
                runCatching { syncCloudHistoryInternal() }
                refreshMemories()
            } catch (e: Exception) {
                val message = if (e is HttpException) e.response()?.errorBody()?.string() ?: e.message() else e.message
                _state.value = _state.value.copy(authBusy = false, authError = message ?: "Authentication failed.")
            }
        }
    }

    fun startOAuth(provider: String) {
        if (BuildConfig.SUPABASE_PUBLISHABLE_KEY.isBlank()) {
            _state.value = _state.value.copy(authError = "Supabase publishable key is missing from this build.")
            return
        }
        if (provider != "google" && provider != "github") return
        try {
            val verifierBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val verifier = Base64.encodeToString(verifierBytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
            val challenge = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
            tokenStore.saveOAuthVerifier(verifier)
            val authUrl = Uri.parse(BuildConfig.SUPABASE_URL).buildUpon()
                .appendPath("auth").appendPath("v1").appendPath("authorize")
                .appendQueryParameter("provider", provider)
                .appendQueryParameter("redirect_to", "vexora://auth/callback")
                .appendQueryParameter("code_challenge", challenge)
                .appendQueryParameter("code_challenge_method", "s256")
                .appendQueryParameter("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
                .build()
            getApplication<Application>().startActivity(Intent(Intent.ACTION_VIEW, authUrl).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            _state.value = _state.value.copy(authError = null)
        } catch (e: Exception) {
            tokenStore.clearOAuthVerifier()
            _state.value = _state.value.copy(authError = "Could not open social sign-in: " + (e.message ?: "unknown error"))
        }
    }

    fun completeOAuthCallback(uri: Uri) {
        val error = uri.getQueryParameter("error_description") ?: uri.getQueryParameter("error")
        if (!error.isNullOrBlank()) {
            tokenStore.clearOAuthVerifier()
            _state.value = _state.value.copy(authBusy = false, authError = error)
            return
        }
        val code = uri.getQueryParameter("code")
        val verifier = tokenStore.oauthVerifier()
        if (code.isNullOrBlank() || verifier.isNullOrBlank()) {
            _state.value = _state.value.copy(authBusy = false, authError = "Social sign-in callback is incomplete. Please try again.")
            return
        }
        viewModelScope.launch {
            _state.value = _state.value.copy(authBusy = true, authError = null)
            try {
                val result = ApiClient.authApi.exchangePkce(BuildConfig.SUPABASE_PUBLISHABLE_KEY, PkceCredentials(auth_code = code, code_verifier = verifier))
                val access = result.access_token
                if (access.isNullOrBlank()) throw IllegalStateException(result.error_description ?: result.msg ?: "No access token was returned.")
                tokenStore.save(access, result.refresh_token)
                _state.value = _state.value.copy(isAuthenticated = true, authBusy = false, authError = null, error = null)
                registerDeviceInternal()
                runCatching { syncCloudHistoryInternal() }
                refreshMemories()
            } catch (e: Exception) {
                val detail = if (e is HttpException) e.response()?.errorBody()?.string() ?: e.message() else e.message
                _state.value = _state.value.copy(authBusy = false, authError = detail ?: "Social sign-in failed.")
            } finally {
                tokenStore.clearOAuthVerifier()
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
            runCatching { withAuthRetry { ApiClient.api.listMemories() }.memories }.onSuccess { remote ->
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
                withAuthRetry { ApiClient.api.saveMemory(MemoryRequest(key.trim(), value.trim())) }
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
