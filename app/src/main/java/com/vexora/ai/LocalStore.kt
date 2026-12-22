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
data class ChatMessage(val id: String = UUID.randomUUID().toString(), val role: String, val text: String, val imageUri: String? = null, val imageUrl: String? = null)
data class SavedMemory(val key: String, val value: String)

class LocalStore(private val context: Context) {
    private val gson = Gson()
    private val sessionKey = stringPreferencesKey("session_id")
    private val messagesKey = stringPreferencesKey("recent_messages")
    private val memoriesKey = stringPreferencesKey("saved_memories")
    suspend fun session(): String {
        val prefs = context.vexoraStore.data.first()
        return prefs[sessionKey] ?: UUID.randomUUID().toString().also { id -> context.vexoraStore.edit { it[sessionKey] = id } }
    }
    suspend fun newSession(): String = UUID.randomUUID().toString().also { id -> context.vexoraStore.edit { it[sessionKey] = id; it[messagesKey] = "[]" } }
    suspend fun saveMessages(messages: List<ChatMessage>) { context.vexoraStore.edit { it[messagesKey] = gson.toJson(messages.takeLast(100)) } }
    suspend fun messages(): List<ChatMessage> {
        val raw = context.vexoraStore.data.first()[messagesKey] ?: return emptyList()
        return runCatching { gson.fromJson<List<ChatMessage>>(raw, object : TypeToken<List<ChatMessage>>() {}.type) ?: emptyList() }.getOrDefault(emptyList())
    }
    suspend fun memories(): List<SavedMemory> {
        val raw = context.vexoraStore.data.first()[memoriesKey] ?: return emptyList()
        return runCatching { gson.fromJson<List<SavedMemory>>(raw, object : TypeToken<List<SavedMemory>>() {}.type) ?: emptyList() }.getOrDefault(emptyList())
    }
    suspend fun addMemory(memory: SavedMemory) {
        val list = memories().filterNot { it.key == memory.key } + memory
        context.vexoraStore.edit { it[memoriesKey] = gson.toJson(list) }
    }
    suspend fun clearMessages() { context.vexoraStore.edit { it[messagesKey] = "[]" } }
}
