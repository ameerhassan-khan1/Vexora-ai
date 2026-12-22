package com.vexora.ai

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.first
import java.util.UUID

private val Context.vexoraStore by preferencesDataStore("vexora_local")
data class ChatMessage(val id: String = UUID.randomUUID().toString(), val role: String, val text: String, val imageUri: String? = null, val imageUrl: String? = null, val clientMessageId: String? = null)
data class SavedMemory(val key: String, val value: String)
data class ChatSession(val id: String, val title: String, val updatedAt: Long = System.currentTimeMillis())

class LocalStore(private val context: Context) {
    private val gson = Gson()
    private val sessionKey = stringPreferencesKey("session_id")
    private val sessionsKey = stringPreferencesKey("sessions_index")
    private val memoriesKey = stringPreferencesKey("saved_memories")
    private fun messagesKey(id: String) = stringPreferencesKey("chat_$id")

    private inline fun <reified T> decode(raw: String?): T? = runCatching {
        if (raw.isNullOrBlank()) null else gson.fromJson<T>(raw, object : TypeToken<T>() {}.type)
    }.getOrNull()

    suspend fun sessions(): List<ChatSession> {
        val prefs = context.vexoraStore.data.first()
        return decode<List<ChatSession>>(prefs[sessionsKey]) ?: emptyList()
    }

    suspend fun session(): String {
        val prefs = context.vexoraStore.data.first()
        val existing = prefs[sessionKey]
        if (!existing.isNullOrBlank()) {
            val index = decode<List<ChatSession>>(prefs[sessionsKey]).orEmpty()
            if (index.none { it.id == existing }) {
                context.vexoraStore.edit { it[sessionsKey] = gson.toJson(listOf(ChatSession(existing, "New chat")) + index) }
            }
            return existing
        }
        return newSession()
    }

    suspend fun newSession(): String {
        val id = UUID.randomUUID().toString()
        context.vexoraStore.edit { prefs ->
            val index = decode<List<ChatSession>>(prefs[sessionsKey]).orEmpty()
            prefs[sessionKey] = id
            prefs[messagesKey(id)] = "[]"
            prefs[sessionsKey] = gson.toJson((listOf(ChatSession(id, "New chat")) + index).take(50))
        }
        return id
    }

    suspend fun openSession(id: String): List<ChatMessage> {
        context.vexoraStore.edit { it[sessionKey] = id }
        return messages(id)
    }

    suspend fun saveMessages(sessionId: String, messages: List<ChatMessage>) {
        context.vexoraStore.edit { prefs ->
            prefs[messagesKey(sessionId)] = gson.toJson(messages.takeLast(100))
            val index = decode<List<ChatSession>>(prefs[sessionsKey]).orEmpty()
            val current = index.find { it.id == sessionId } ?: ChatSession(sessionId, "New chat")
            val inferred = messages.firstOrNull { it.role == "user" }?.text?.take(36)?.ifBlank { current.title } ?: current.title
            val title = if (current.title == "New chat") inferred else current.title
            prefs[sessionsKey] = gson.toJson((listOf(current.copy(title = title, updatedAt = System.currentTimeMillis())) + index.filterNot { it.id == sessionId }).take(50))
        }
    }

    suspend fun messages(sessionId: String): List<ChatMessage> {
        val raw = context.vexoraStore.data.first()[messagesKey(sessionId)]
        return decode<List<ChatMessage>>(raw).orEmpty()
    }

    suspend fun mergeCloudSession(sessionId: String, title: String, cloudMessages: List<ChatMessage>) {
        context.vexoraStore.edit { prefs ->
            val local = decode<List<ChatMessage>>(prefs[messagesKey(sessionId)]).orEmpty()
            if (local.isEmpty() && cloudMessages.isNotEmpty()) {
                prefs[messagesKey(sessionId)] = gson.toJson(cloudMessages.takeLast(100))
            }
            val index = decode<List<ChatSession>>(prefs[sessionsKey]).orEmpty()
            val current = index.find { it.id == sessionId } ?: ChatSession(sessionId, title)
            val safeTitle = if (current.title == "New chat") title else current.title
            prefs[sessionsKey] = gson.toJson(
                (listOf(current.copy(title = safeTitle, updatedAt = System.currentTimeMillis())) + index.filterNot { it.id == sessionId })
                    .distinctBy { it.id }.take(50)
            )
        }
    }

    suspend fun renameSession(sessionId: String, title: String) {
        context.vexoraStore.edit { prefs ->
            val index = decode<List<ChatSession>>(prefs[sessionsKey]).orEmpty()
            val current = index.find { it.id == sessionId } ?: ChatSession(sessionId, title)
            prefs[sessionsKey] = gson.toJson((listOf(current.copy(title = title, updatedAt = System.currentTimeMillis())) + index.filterNot { it.id == sessionId }).take(50))
        }
    }

    suspend fun deleteSession(sessionId: String) {\n        context.vexoraStore.edit { prefs ->\n            val index = decode<List<ChatSession>>(prefs[sessionsKey]).orEmpty()\n            prefs[sessionsKey] = gson.toJson(index.filterNot { it.id == sessionId })\n            prefs.remove(messagesKey(sessionId))\n            if (prefs[sessionKey] == sessionId) prefs.remove(sessionKey)\n        }\n    }\n\n    suspend fun memories(): List<SavedMemory> {
        val raw = context.vexoraStore.data.first()[memoriesKey]
        return decode<List<SavedMemory>>(raw).orEmpty()
    }

    suspend fun addMemory(memory: SavedMemory) {
        context.vexoraStore.edit { prefs ->
            val list = decode<List<SavedMemory>>(prefs[memoriesKey]).orEmpty()
            prefs[memoriesKey] = gson.toJson(list.filterNot { it.key == memory.key } + memory)
        }
    }

    suspend fun clearMessages(sessionId: String) {
        context.vexoraStore.edit { it[messagesKey(sessionId)] = "[]" }
    }
}
