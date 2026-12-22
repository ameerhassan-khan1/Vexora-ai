package com.vexora.ai

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import java.util.concurrent.TimeUnit
import java.util.UUID

data class ChatRequest(
    val session_id: String,
    val message: String,
    val image_base64: String? = null,
    val image_mime_type: String = "image/jpeg",
    val file_name: String? = null,
    val file_base64: String? = null,
    val file_mime_type: String? = null,
    val client_message_id: String = UUID.randomUUID().toString()
)
data class ChatResponse(val assistant: String = "Vexora", val session_id: String, val reply: String, val image_url: String? = null, val client_message_id: String? = null)
data class MemoryRequest(val key: String, val value: String)
data class DeviceRegistrationRequest(
    val device_id: String,
    val device_name: String,
    val android_version: String,
    val app_version: String,
    val battery_percent: Int?,
    val is_charging: Boolean?,
    val country_code: String,
    val location_consent: Boolean = false
)
data class DeviceRegistrationResponse(val status: String = "pending", val vexora_id: String? = null)
data class OwnerDeviceRequest(
    val id: String,
    val user_id: String,
    val device_id: String,
    val device_name: String,
    val android_version: String? = null,
    val app_version: String? = null,
    val battery_percent: Int? = null,
    val is_charging: Boolean? = null,
    val country_code: String? = null,
    val status: String,
    val requested_at: String? = null
)
data class OwnerDeviceRequestsResponse(val requests: List<OwnerDeviceRequest> = emptyList())
data class DeviceDecisionRequest(val status: String)
data class HealthResponse(val status: String = "unknown", val assistant: String? = null)
data class MemoryRecordDto(val id: String? = null, val key: String, val value: String, val updated_at: String? = null)
data class MemoryListResponse(val memories: List<MemoryRecordDto> = emptyList())
data class CloudSessionDto(val session_id: String, val title: String, val created_at: String? = null, val updated_at: String? = null)
data class CloudSessionsResponse(val sessions: List<CloudSessionDto> = emptyList())
data class CloudMessageDto(val id: String? = null, val session_id: String, val client_message_id: String? = null, val role: String, val content: String, val created_at: String? = null)
data class CloudMessagesResponse(val session_id: String, val messages: List<CloudMessageDto> = emptyList())
data class AuthCredentials(val email: String, val password: String)
data class RefreshCredentials(val refresh_token: String)
data class PkceCredentials(val auth_code: String, val code_verifier: String)
data class AuthUserDto(val id: String? = null, val email: String? = null)
data class AuthResponse(
    val access_token: String? = null,
    val refresh_token: String? = null,
    val expires_in: Long? = null,
    val token_type: String? = null,
    val user: AuthUserDto? = null,
    val msg: String? = null,
    val error_description: String? = null
)

interface VexoraApi {
    @GET("health") suspend fun health(): HealthResponse
    @POST("devices/register") suspend fun registerDevice(@Body request: DeviceRegistrationRequest): DeviceRegistrationResponse
    @GET("owner/device-requests") suspend fun ownerDeviceRequests(): OwnerDeviceRequestsResponse
    @POST("owner/device-requests/{request_id}/decision") suspend fun decideDevice(@Path("request_id") requestId: String, @Body request: DeviceDecisionRequest): Map<String, String>
    @POST("chat") suspend fun chat(@Body request: ChatRequest): ChatResponse
    @GET("memory") suspend fun listMemories(): MemoryListResponse
    @POST("memory") suspend fun saveMemory(@Body request: MemoryRequest): Map<String, Any>
    @GET("sessions") suspend fun listSessions(): CloudSessionsResponse
    @GET("sessions/{session_id}/messages") suspend fun listSessionMessages(@Path("session_id") sessionId: String): CloudMessagesResponse
}

interface SupabaseAuthApi {
    @POST("auth/v1/token?grant_type=password")
    suspend fun signIn(@Header("apikey") publishableKey: String, @Body credentials: AuthCredentials): AuthResponse

    @POST("auth/v1/signup")
    suspend fun signUp(@Header("apikey") publishableKey: String, @Body credentials: AuthCredentials): AuthResponse

    @POST("auth/v1/token?grant_type=refresh_token")
    suspend fun refresh(@Header("apikey") publishableKey: String, @Body credentials: RefreshCredentials): AuthResponse

    @POST("auth/v1/token?grant_type=pkce")
    suspend fun exchangePkce(@Header("apikey") publishableKey: String, @Body credentials: PkceCredentials): AuthResponse
}

object ApiClient {
    @Volatile private var tokenProvider: (() -> String?)? = null
    @Volatile private var deviceIdProvider: (() -> String?)? = null
    fun setTokenProvider(provider: () -> String?) { tokenProvider = provider }
    fun setDeviceIdProvider(provider: () -> String?) { deviceIdProvider = provider }

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val request = chain.request().newBuilder().apply {
                    tokenProvider?.invoke()?.takeIf { it.isNotBlank() }?.let { header("Authorization", "Bearer $it") }
                    deviceIdProvider?.invoke()?.takeIf { it.isNotBlank() }?.let { header("X-Vexora-Device-Id", it) }
                }.build()
                chain.proceed(request)
            })
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(75, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    val api: VexoraApi by lazy {
        Retrofit.Builder().baseUrl(BuildConfig.BASE_URL).client(http)
            .addConverterFactory(GsonConverterFactory.create()).build().create(VexoraApi::class.java)
    }

    val authApi: SupabaseAuthApi by lazy {
        Retrofit.Builder().baseUrl(BuildConfig.SUPABASE_URL).client(
            OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
        ).addConverterFactory(GsonConverterFactory.create()).build().create(SupabaseAuthApi::class.java)
    }
}
