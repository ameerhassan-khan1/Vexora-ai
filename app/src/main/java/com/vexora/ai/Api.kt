package com.vexora.ai

import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import java.util.concurrent.TimeUnit

data class ChatRequest(val session_id: String, val message: String, val image_base64: String? = null, val image_mime_type: String = "image/jpeg", val file_name: String? = null, val file_base64: String? = null, val file_mime_type: String? = null)
data class ChatResponse(val assistant: String = "Vexora", val session_id: String, val reply: String, val image_url: String? = null)
data class MemoryRequest(val key: String, val value: String)
data class HealthResponse(val status: String = "unknown", val assistant: String? = null)
data class MemoryRecordDto(val id: String? = null, val key: String, val value: String, val updated_at: String? = null)
data class MemoryListResponse(val memories: List<MemoryRecordDto> = emptyList())

interface VexoraApi {
    @GET("health") suspend fun health(): HealthResponse
    @POST("chat") suspend fun chat(@Body request: ChatRequest): ChatResponse
    @GET("memory") suspend fun listMemories(): MemoryListResponse
    @POST("memory") suspend fun saveMemory(@Body request: MemoryRequest): Map<String, Any>
}
object ApiClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(75, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS).retryOnConnectionFailure(true).build()
    val api: VexoraApi = Retrofit.Builder().baseUrl(BuildConfig.BASE_URL)
        .client(http).addConverterFactory(GsonConverterFactory.create()).build()
        .create(VexoraApi::class.java)
}
