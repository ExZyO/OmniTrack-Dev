package com.omnitrack.app.data.sync

import android.content.Context
import android.net.Uri
import android.widget.Toast
import com.omnitrack.app.OmniTrackApplication
import com.omnitrack.app.util.AppLogger
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * RFC 8252 native-app localhost loopback listener for MDBList Public PKCE OAuth2.
 * Listens on 127.0.0.1:48731/oauth/callback, exchanges the code with PKCE code_verifier,
 * saves tokens, and bounces Chrome back into OmniTrack via omnitrack://auth/mdblist-done.
 */
object MdblistLoopbackOAuth {

    const val MDBLIST_LOOPBACK_PORT = 48731
    const val MDBLIST_LOOPBACK_REDIRECT_URI = "http://localhost:$MDBLIST_LOOPBACK_PORT/oauth/callback"
    const val MDBLIST_RETURN_DEEP_LINK = "omnitrack://auth/mdblist-done"

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var activeSocket: ServerSocket? = null

    fun cancelActive() {
        runCatching { activeSocket?.close() }
        activeSocket = null
    }

    fun startLoopbackAuth(
        appContext: Context,
        clientId: String,
        codeVerifier: String,
        expectedState: String
    ): Boolean {
        cancelActive()
        val server = try {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), MDBLIST_LOOPBACK_PORT))
                soTimeout = 180_000
            }
        } catch (e: Exception) {
            AppLogger.w("OAuth", "MDBList loopback bind failed: ${e.message}")
            return false
        }
        activeSocket = server
        val app = appContext.applicationContext as? OmniTrackApplication

        ioScope.launch {
            try {
                var handled = false
                for (attempt in 0 until 4) {
                    if (handled || server.isClosed) break
                    val conn = try {
                        server.accept()
                    } catch (_: Exception) {
                        break
                    }
                    conn.use { sock ->
                        sock.soTimeout = 10_000
                        val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
                        val requestLine = reader.readLine().orEmpty()
                        // Drain remaining HTTP headers
                        while (true) {
                            val headerLine = reader.readLine() ?: break
                            if (headerLine.isEmpty()) break
                        }
                        val target = requestLine.split(" ").getOrNull(1).orEmpty()
                        if (!target.startsWith("/oauth/callback")) {
                            val notFound = "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            sock.getOutputStream().write(notFound.toByteArray(Charsets.UTF_8))
                            sock.getOutputStream().flush()
                            return@use
                        }

                        handled = true
                        val parsedUri = Uri.parse("http://localhost$target")
                        val code = parsedUri.getQueryParameter("code")?.trim()
                        val returnedState = parsedUri.getQueryParameter("state")?.trim()
                        val oauthError = parsedUri.getQueryParameter("error")?.trim()
                        val oauthErrorDesc = parsedUri.getQueryParameter("error_description")?.trim()

                        val (ok, msg) = when {
                            !oauthError.isNullOrBlank() -> {
                                val detail = oauthErrorDesc?.takeIf { it.isNotBlank() } ?: oauthError
                                AppLogger.w("OAuth", "MDBList callback error: $oauthError ($detail)")
                                false to "MDBList sign-in failed: $detail"
                            }
                            code.isNullOrBlank() -> {
                                AppLogger.w("OAuth", "MDBList callback missing authorization code")
                                false to "MDBList sign-in did not return an authorization code"
                            }
                            expectedState.isNotBlank() && returnedState != expectedState -> {
                                AppLogger.w("OAuth", "MDBList callback state mismatch")
                                false to "MDBList verification failed — please sign in again"
                            }
                            else -> exchangeCodeAndSave(app, clientId, code, codeVerifier)
                        }

                        val html = buildReturnHtml(ok, msg)
                        val bodyBytes = html.toByteArray(Charsets.UTF_8)
                        val respHeader = buildString {
                            append("HTTP/1.1 200 OK\r\n")
                            append("Content-Type: text/html; charset=utf-8\r\n")
                            append("Content-Length: ${bodyBytes.size}\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                        sock.getOutputStream().write(respHeader.toByteArray(Charsets.UTF_8))
                        sock.getOutputStream().write(bodyBytes)
                        sock.getOutputStream().flush()

                        withContext(Dispatchers.Main) {
                            Toast.makeText(appContext.applicationContext, msg, Toast.LENGTH_LONG).show()
                        }
                    }
                }
            } catch (e: Exception) {
                AppLogger.w("OAuth", "MDBList loopback server error: ${e.message}")
            } finally {
                runCatching { server.close() }
                if (activeSocket === server) {
                    activeSocket = null
                }
            }
        }
        return true
    }

    private suspend fun exchangeCodeAndSave(
        app: OmniTrackApplication?,
        clientId: String,
        code: String,
        codeVerifier: String
    ): Pair<Boolean, String> {
        return try {
            val client = OkHttpClient()
            val form = FormBody.Builder()
                .add("grant_type", "authorization_code")
                .add("client_id", clientId)
                .add("code", code)
                .add("redirect_uri", MDBLIST_LOOPBACK_REDIRECT_URI)
                .add("code_verifier", codeVerifier)
                .build()
            val req = Request.Builder()
                .url("https://api.mdblist.com/oauth/token/")
                .header("Accept", "application/json")
                .header("User-Agent", "OmniTrack/1.0 (Android)")
                .post(form)
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val obj = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
                if (resp.isSuccessful) {
                    val access = (obj?.get("access_token") as? JsonPrimitive)
                        ?.takeIf { it !is JsonNull }
                        ?.contentOrNull
                        ?.takeIf { it.isNotBlank() }
                    val refresh = (obj?.get("refresh_token") as? JsonPrimitive)
                        ?.takeIf { it !is JsonNull }
                        ?.contentOrNull
                        ?.takeIf { it.isNotBlank() }
                    if (access != null && app != null) {
                        app.trackerTokenManager.saveMdblistTokens(access, refresh)
                        app.preferenceManager.setMdblistTrackerEnabled(true)
                        AppLogger.i("OAuth", "MDBList PKCE sign-in succeeded (hasRefresh=${refresh != null})")
                        true to "MDBList connected successfully!"
                    } else {
                        AppLogger.w("OAuth", "MDBList token response missing access_token")
                        false to "MDBList sign-in failed (empty token response)"
                    }
                } else {
                    val err = (obj?.get("error_description") as? JsonPrimitive)?.contentOrNull
                        ?: (obj?.get("error") as? JsonPrimitive)?.contentOrNull
                        ?: "HTTP ${resp.code}"
                    AppLogger.w("OAuth", "MDBList token exchange failed: HTTP ${resp.code} body=${raw.take(200)}")
                    false to "MDBList sign-in failed ($err)"
                }
            }
        } catch (e: Exception) {
            AppLogger.e("OAuth", "Exception exchanging MDBList code", e)
            false to "MDBList sign-in failed (${e.message ?: "network error"})"
        }
    }

    private fun buildReturnHtml(success: Boolean, message: String): String {
        val safeMsg = message
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
        val title = if (success) "MDBList Connected" else "MDBList Sign-In"
        return """
            <!doctype html>
            <html>
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width,initial-scale=1" />
              <meta http-equiv="refresh" content="0;url=$MDBLIST_RETURN_DEEP_LINK" />
              <title>$title</title>
              <style>
                body { background:#000; color:#f8fafc; font-family:-apple-system,Roboto,sans-serif; display:flex; align-items:center; justify-content:center; min-height:100vh; margin:0; padding:24px; text-align:center; }
                .card { max-width:340px; }
                h2 { margin:0 0 8px; font-size:20px; }
                p { margin:0 0 20px; color:#94a3b8; font-size:14px; line-height:1.45; }
                a { display:inline-block; background:#e5a93c; color:#000; text-decoration:none; font-weight:700; padding:12px 20px; border-radius:10px; font-size:14px; }
              </style>
            </head>
            <body>
              <div class="card">
                <h2>$title</h2>
                <p>$safeMsg</p>
                <a href="$MDBLIST_RETURN_DEEP_LINK">Return to OmniTrack</a>
              </div>
              <script>setTimeout(function(){ window.location.href = "$MDBLIST_RETURN_DEEP_LINK"; }, 120);</script>
            </body>
            </html>
        """.trimIndent()
    }
}
