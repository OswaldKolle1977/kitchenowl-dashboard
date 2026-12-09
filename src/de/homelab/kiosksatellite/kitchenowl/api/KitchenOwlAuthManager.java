// SPDX-License-Identifier: MIT
package de.homelab.kiosksatellite.kitchenowl.api;

import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/**
 * Manages username/password authentication against a self-hosted KitchenOwl instance
 * using POST /api/auth and automatic JWT refresh via GET /api/auth/refresh.
 */
public final class KitchenOwlAuthManager {

    private static final int CONNECT_TIMEOUT_MS = 10000;
    private static final int READ_TIMEOUT_MS = 15000;

    private String baseUrl = "";
    private String username = "";
    private String password = "";
    private int refreshBufferSeconds = 120;

    private String accessToken;
    private String refreshToken;
    private long expiresAtMillis;

    public synchronized void configure(String serverUrl, String username, String password, int refreshBufferSeconds) {
        String normalized = normalizeUrl(serverUrl);
        String nextUser = username != null ? username.trim() : "";
        String nextPass = password != null ? password : "";
        boolean credentialsChanged = !normalized.equals(this.baseUrl)
            || !nextUser.equals(this.username)
            || !nextPass.equals(this.password);

        this.baseUrl = normalized;
        this.username = nextUser;
        this.password = nextPass;
        this.refreshBufferSeconds = Math.max(30, refreshBufferSeconds);

        if (credentialsChanged) {
            clear();
        }
    }

    public synchronized String getBaseUrl() {
        return baseUrl;
    }

    public synchronized boolean isConfigured() {
        return !baseUrl.isEmpty() && !username.isEmpty() && !password.isEmpty();
    }

    public synchronized void clear() {
        accessToken = null;
        refreshToken = null;
        expiresAtMillis = 0L;
    }

    public synchronized String getValidAccessToken() throws IOException {
        if (!isConfigured()) {
            throw new IOException("Bitte Server-URL, Benutzername und Passwort in den Plugin-Einstellungen eintragen.");
        }
        long now = System.currentTimeMillis();
        long bufferMs = refreshBufferSeconds * 1000L;

        if (accessToken != null && now + bufferMs < expiresAtMillis) {
            return accessToken;
        }
        if (refreshToken != null && !refreshToken.isEmpty()) {
            try {
                return refreshAccessToken();
            } catch (IOException ignored) {
                // Fall back to fresh username/password login
            }
        }
        return login();
    }

    public synchronized String forceReauthenticate() throws IOException {
        clear();
        return login();
    }

    private String login() throws IOException {
        JSONObject payload = new JSONObject();
        try {
            payload.put("username", username);
            payload.put("password", password);
            payload.put("device", "Kiosk Satellite Plugin");
        } catch (Exception e) {
            throw new IOException("Login-Payload konnte nicht erstellt werden.", e);
        }

        HttpURLConnection conn = openConnection(baseUrl + "/api/auth", "POST");
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        conn.setDoOutput(true);
        try {
            byte[] bodyBytes = payload.toString().getBytes(StandardCharsets.UTF_8);
            OutputStream out = conn.getOutputStream();
            try {
                out.write(bodyBytes);
            } finally {
                out.close();
            }

            int status = conn.getResponseCode();
            String body = readResponseBody(conn, status);
            if (status < 200 || status >= 300) {
                throw new IOException("KitchenOwl Login fehlgeschlagen (HTTP " + status + ")");
            }

            JSONObject json = new JSONObject(body);
            String token = json.optString("access_token", "");
            if (token.isEmpty()) {
                throw new IOException("KitchenOwl hat kein access_token geliefert.");
            }
            this.accessToken = token;
            String nextRefresh = json.optString("refresh_token", "");
            if (!nextRefresh.isEmpty()) {
                this.refreshToken = nextRefresh;
            }
            this.expiresAtMillis = extractJwtExpiryMillis(token);
            return token;
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Ungültige Login-Antwort von KitchenOwl.", e);
        } finally {
            conn.disconnect();
        }
    }

    private String refreshAccessToken() throws IOException {
        HttpURLConnection conn = openConnection(baseUrl + "/api/auth/refresh", "GET");
        conn.setRequestProperty("Authorization", "Bearer " + refreshToken);
        try {
            int status = conn.getResponseCode();
            String body = readResponseBody(conn, status);
            if (status < 200 || status >= 300) {
                throw new IOException("Token-Refresh fehlgeschlagen (HTTP " + status + ")");
            }
            JSONObject json = new JSONObject(body);
            String token = json.optString("access_token", "");
            if (token.isEmpty()) {
                throw new IOException("Leeres access_token beim Refresh.");
            }
            this.accessToken = token;
            String rotatedRefresh = json.optString("refresh_token", "");
            if (!rotatedRefresh.isEmpty()) {
                this.refreshToken = rotatedRefresh;
            }
            this.expiresAtMillis = extractJwtExpiryMillis(token);
            return token;
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Ungültige Refresh-Antwort von KitchenOwl.", e);
        } finally {
            conn.disconnect();
        }
    }

    private static HttpURLConnection openConnection(String targetUrl, String method) throws IOException {
        URL url = new URL(targetUrl);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setRequestProperty("Accept", "application/json");
        return conn;
    }

    private static String readResponseBody(HttpURLConnection conn, int status) throws IOException {
        InputStream stream = status >= 200 && status < 400 ? conn.getInputStream() : conn.getErrorStream();
        if (stream == null) return "";
        try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int count;
            while ((count = stream.read(chunk)) != -1) {
                buffer.write(chunk, 0, count);
            }
            return buffer.toString("UTF-8");
        } finally {
            stream.close();
        }
    }

    private static long extractJwtExpiryMillis(String jwt) {
        try {
            String[] parts = jwt.split("\\.");
            if (parts.length < 2) {
                return System.currentTimeMillis() + 15L * 60L * 1000L;
            }
            byte[] decoded = Base64.decode(parts[1], Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
            JSONObject claims = new JSONObject(new String(decoded, StandardCharsets.UTF_8));
            long expSeconds = claims.optLong("exp", 0L);
            if (expSeconds > 0L) {
                return expSeconds * 1000L;
            }
        } catch (Exception ignored) {
            // Fall back to 15-minute conservative TTL
        }
        return System.currentTimeMillis() + 15L * 60L * 1000L;
    }

    private static String normalizeUrl(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}
