package com.vexora.ai

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

@Suppress("DEPRECATION")
class TokenStore(context: Context) {
    private val preferences = EncryptedSharedPreferences.create(
        context.applicationContext,
        "vexora_secure_tokens",
        MasterKey.Builder(context.applicationContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun accessToken(): String? = preferences.getString("access_token", null)
    fun refreshToken(): String? = preferences.getString("refresh_token", null)

    fun save(accessToken: String, refreshToken: String?) {
        preferences.edit()
            .putString("access_token", accessToken)
            .putString("refresh_token", refreshToken)
            .apply()
    }

    fun saveOAuthVerifier(verifier: String) { preferences.edit().putString("oauth_code_verifier", verifier).apply() }
    fun oauthVerifier(): String? = preferences.getString("oauth_code_verifier", null)
    fun clearOAuthVerifier() { preferences.edit().remove("oauth_code_verifier").apply() }

    fun clear() {
        preferences.edit().clear().apply()
    }
}
