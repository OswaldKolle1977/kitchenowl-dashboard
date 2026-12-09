package de.homelab.kiosksatellite.kitchenowl.api

import android.util.Base64
import de.homelab.kiosksatellite.kitchenowl.model.KitchenOwlConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.nio.charset.StandardCharsets

/**
 * Verwaltet die Anmeldung per Benutzername & Passwort gegen eine selbst gehostete
 * KitchenOwl-Instanz (POST /api/auth) inklusive proaktivem JWT-Auto-Refresh
 * (GET /api/auth/refresh) und transparentem Re-Login bei 401-Antworten.
 */
class KitchenOwlAuthManager(
    private val httpClient: OkHttpClient,
    private val configProvider: () -> KitchenOwlConfig
) {
    private val lock = Any()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    @Volatile private var accessToken: String? = null
    @Volatile private var refreshToken: String? = null
    @Volatile private var accessExpiryEpochSeconds: Long = 0L

    @Throws(IOException::class)
    fun getValidAccessToken(forceRefresh: Boolean = false): String {
        synchronized(lock) {
            val config = configProvider()
            val nowSec = System.currentTimeMillis() / 1000L
            val bufferSec = config.tokenRefreshBufferSeconds.coerceAtLeast(30L)

            val current = accessToken
            if (!forceRefresh && current != null && nowSec + bufferSec < accessExpiryEpochSeconds) {
                return current
            }

            // 1. Versuch: Kurzlebiges Access-Token per Refresh-Token erneuern
            val currentRefresh = refreshToken
            if (currentRefresh != null) {
                val refreshed = tryRefreshToken(config.serverUrl, currentRefresh)
                if (refreshed != null) {
                    accessToken = refreshed
                    accessExpiryEpochSeconds = parseJwtExpiry(refreshed) ?: (nowSec + 840L)
                    return refreshed
                }
            }

            // 2. Fallback: Vollständiger Login mit Benutzername & Passwort
            val session = loginWithCredentials(config)
            accessToken = session.first
            refreshToken = session.second
            accessExpiryEpochSeconds = parseJwtExpiry(session.first) ?: (nowSec + 840L)
            return session.first
        }
    }

    fun clearSession() {
        synchronized(lock) {
            accessToken = null
            refreshToken = null
            accessExpiryEpochSeconds = 0L
        }
    }

    private fun tryRefreshToken(baseUrl: String, currentRefreshToken: String): String? {
        val normalizedUrl = baseUrl.trimEnd('/')
        val request = Request.Builder()
            .url("$normalizedUrl/api/auth/refresh")
            .get()
            .header("Authorization", "Bearer $currentRefreshToken")
            .header("Accept", "application/json")
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string().orEmpty()
                JSONObject(body).optString("access_token").takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            null
        }
    }

    @Throws(IOException::class)
    private fun loginWithCredentials(config: KitchenOwlConfig): Pair<String, String> {
        val normalizedUrl = config.serverUrl.trimEnd('/')
        if (normalizedUrl.isBlank() || config.username.isBlank() || config.password.isBlank()) {
            throw IOException("KitchenOwl-Zugangsdaten sind in den Plugin-Einstellungen nicht vollständig konfiguriert.")
        }

        val payload = JSONObject()
            .put("username", config.username.trim())
            .put("password", config.password)
            .put("device", "Kiosk Satellite (kitchenowl-dashboard)")
            .toString()

        val request = Request.Builder()
            .url("$normalizedUrl/api/auth")
            .post(payload.toRequestBody(jsonMediaType))
            .header("Accept", "application/json")
            .build()

        httpClient.newCall(request).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("KitchenOwl-Login fehlgeschlagen (HTTP ${response.code}).")
            }
            val json = JSONObject(rawBody)
            val newAccess = json.optString("access_token")
            val newRefresh = json.optString("refresh_token")
            if (newAccess.isBlank()) {
                throw IOException("KitchenOwl hat kein gültiges access_token geliefert.")
            }
            return newAccess to newRefresh
        }
    }

    private fun parseJwtExpiry(jwt: String): Long? {
        val parts = jwt.split('.')
        if (parts.size < 2) return null
        return try {
            val decodedBytes = Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            val json = JSONObject(String(decodedBytes, StandardCharsets.UTF_8))
            if (json.has("exp")) json.getLong("exp") else null
        } catch (_: Exception) {
            null
        }
    }
}
