package com.drdisagree.teledrive.core.gdrive

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import android.util.Base64
import com.drdisagree.teledrive.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull

/**
 * Conta do Google Drive do Teldra no telemóvel, com a credencial OAuth do próprio
 * utilizador (tipo «App para computador», a mesma que usa no Teldra do PC).
 *
 * O início de sessão abre o navegador na página do Google; a resposta volta a um
 * pequeno servidor em 127.0.0.1 dentro do telemóvel (o mesmo método do rclone e do
 * Teldra do PC). Guarda só o refresh token, num ficheiro privado da app.
 */
class GDriveAuth(private val context: Context) {

    @Serializable
    data class Account(
        val clientId: String = "",
        val clientSecret: String = "",
        val refreshToken: String? = null,
        val accessToken: String? = null,
        val expiresAtMs: Long = 0,
        val email: String? = null,
        /** A Google deixou de aceitar a conta: [REFUSED_KEY] ou [REFUSED_SESSION]. Null = aceite. */
        val refused: String? = null,
        /** Desativado pelo utilizador: a conta fica guardada, os ficheiros não aparecem. */
        val paused: Boolean = false,
    ) {
        val hasCredential: Boolean get() = clientId.isNotBlank() && clientSecret.isNotBlank()
        val signedIn: Boolean get() = refreshToken != null
        /** Ligado de verdade: com sessão, aceite pela Google e não desativado. */
        val usable: Boolean get() = signedIn && refused == null && !paused
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val file = File(context.filesDir, "gdrive/conta.json")
    private val _account = MutableStateFlow(load())
    val account: StateFlow<Account> = _account.asStateFlow()

    private val _awaitingBrowser = MutableStateFlow(false)
    /** During [signIn]: true until the browser sends the answer; then the account is still being connected. */
    val awaitingBrowser: StateFlow<Boolean> = _awaitingBrowser.asStateFlow()

    private fun load(): Account = runCatching {
        json.decodeFromString(Account.serializer(), file.readText())
    }.getOrDefault(Account())

    @Synchronized
    private fun save(a: Account) {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(json.encodeToString(Account.serializer(), a))
        tmp.renameTo(file)
        val rootChanged = _account.value.usable != a.usable
        _account.value = a
        // O Google Drive aparece ou sai do seletor de ficheiros do Android.
        if (rootChanged) runCatching {
            context.contentResolver.notifyChange(DocumentsContract.buildRootsUri(GDriveDocumentsProvider.authority(context)), null)
        }
    }

    fun setPaused(paused: Boolean) = save(_account.value.copy(paused = paused))

    /** A API recusou o access token (401): o próximo pedido tem de renovar a sessão. */
    fun expireAccess() = save(_account.value.copy(accessToken = null, expiresAtMs = 0))

    /** Mensagem para uma recusa da Google ([Account.refused]). */
    fun refusedText(refused: String): String = context.getString(
        if (refused == REFUSED_KEY) R.string.drive_refused_key else R.string.drive_refused_session
    )

    fun setCredential(clientId: String, clientSecret: String) {
        val a = _account.value
        val changed = a.clientId != clientId.trim() || a.clientSecret != clientSecret.trim()
        save(
            if (changed) Account(clientId = clientId.trim(), clientSecret = clientSecret.trim())
            else a
        )
    }

    /** Texto na língua da app (para o GDriveApi). */
    fun text(id: Int): String = context.getString(id)

    fun signOut() = save(Account(clientId = _account.value.clientId, clientSecret = _account.value.clientSecret))

    /**
     * Abre o navegador para o utilizador autorizar e espera a resposta (até 5 min).
     * Devolve null se correu bem, ou a mensagem de erro.
     */
    suspend fun signIn(): String? = withContext(Dispatchers.IO) {
        val a = _account.value
        if (!a.hasCredential) return@withContext context.getString(R.string.gdrive_err_no_credential)
        val verifier = randomToken(48)
        val challenge = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()),
            Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
        )
        val state = randomToken(16)
        ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5 * 60_000
            val redirect = "http://127.0.0.1:${server.localPort}"
            val url = "https://accounts.google.com/o/oauth2/v2/auth?" + form(
                "client_id" to a.clientId,
                "redirect_uri" to redirect,
                "response_type" to "code",
                "scope" to SCOPE,
                "access_type" to "offline",
                "prompt" to "consent",
                "code_challenge" to challenge,
                "code_challenge_method" to "S256",
                "state" to state,
            )
            withContext(Dispatchers.Main) {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            _awaitingBrowser.value = true
            val params = try {
                awaitRedirect(server)
            } catch (_: IOException) {
                return@withContext context.getString(R.string.gdrive_err_no_reply)
            } finally {
                _awaitingBrowser.value = false
            }
            if (params["state"] != state) return@withContext context.getString(R.string.gdrive_err_bad_reply)
            params["error"]?.let { return@withContext it }
            val code = params["code"] ?: return@withContext context.getString(R.string.gdrive_err_no_code)
            val token = runCatching {
                post(
                    TOKEN_URL,
                    "code" to code, "client_id" to a.clientId, "client_secret" to a.clientSecret,
                    "redirect_uri" to redirect, "grant_type" to "authorization_code", "code_verifier" to verifier,
                )
            }.getOrElse {
                if (refusal(it) == REFUSED_KEY) return@withContext refusedText(REFUSED_KEY)
                return@withContext it.message ?: context.getString(R.string.gdrive_err_exchange)
            }
            val obj = json.parseToJsonElement(token).jsonObject
            val refresh = obj["refresh_token"]?.jsonPrimitive?.content ?: return@withContext context.getString(R.string.gdrive_err_no_refresh)
            val access = obj["access_token"]?.jsonPrimitive?.content
            val expires = obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600
            var next = a.copy(
                refreshToken = refresh, accessToken = access, expiresAtMs = System.currentTimeMillis() + expires * 1000,
                refused = null, paused = false,
            )
            save(next)
            runCatching {
                val about = GDriveApi.getJson("https://www.googleapis.com/drive/v3/about?fields=user(emailAddress)", access!!)
                val email = json.parseToJsonElement(about).jsonObject["user"]?.jsonObject?.get("emailAddress")?.jsonPrimitive?.content
                next = next.copy(email = email); save(next)
            }
            null
        }
    }

    private var refusedAtMs = 0L

    /**
     * Um access token válido (renova-o quando falta menos de um minuto).
     *
     * Se a Google recusar a chave ou a sessão, isso fica em [Account.refused] para a app o dizer; durante um
     * minuto os pedidos seguintes falham logo, sem voltar a perguntar.
     */
    @Synchronized
    fun accessToken(): String {
        val a = _account.value
        val refresh = a.refreshToken ?: throw GDriveException(401, context.getString(R.string.gdrive_err_no_session))
        if (a.paused) throw GDriveException(401, context.getString(R.string.drive_paused))
        if (a.accessToken != null && System.currentTimeMillis() < a.expiresAtMs - 60_000) return a.accessToken
        if (a.refused != null && System.currentTimeMillis() - refusedAtMs < 60_000) throw GDriveException(401, refusedText(a.refused))
        val body = try {
            post(
                TOKEN_URL,
                "client_id" to a.clientId, "client_secret" to a.clientSecret,
                "refresh_token" to refresh, "grant_type" to "refresh_token",
            )
        } catch (e: GDriveException) {
            val refused = refusal(e) ?: throw e
            refusedAtMs = System.currentTimeMillis()
            save(a.copy(accessToken = null, expiresAtMs = 0, refused = refused))
            throw GDriveException(401, refusedText(refused))
        }
        val obj = json.parseToJsonElement(body).jsonObject
        val access = obj["access_token"]?.jsonPrimitive?.content ?: throw GDriveException(401, context.getString(R.string.gdrive_err_session_expired))
        val expires = obj["expires_in"]?.jsonPrimitive?.long ?: 3600
        save(a.copy(accessToken = access, expiresAtMs = System.currentTimeMillis() + expires * 1000, refused = null))
        return access
    }

    private fun awaitRedirect(server: ServerSocket): Map<String, String> {
        while (true) {
            server.accept().use { client ->
                // Browsers also open spare connections and send nothing on them: without this limit the real
                // answer waited behind one of those until the browser closed it (the slow sign-in).
                client.soTimeout = 1_500
                val line = try {
                    client.getInputStream().bufferedReader().readLine().orEmpty()
                } catch (_: IOException) {
                    return@use
                }
                val target = line.split(' ').getOrNull(1).orEmpty()
                val query = target.substringAfter('?', "")
                val params = query.split('&').filter { '=' in it }.associate {
                    Uri.decode(it.substringBefore('=')) to Uri.decode(it.substringAfter('=').replace('+', ' '))
                }
                if (params.isEmpty()) {
                    runCatching { client.getOutputStream().write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray()) }
                    return@use
                }
                val ok = params["code"] != null
                val page = """<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width">
                    |<body style="background:#0d1117;color:#e6edf6;font-family:sans-serif;text-align:center;padding:48px 16px">
                    |<h2>${if (ok) context.getString(R.string.gdrive_page_ok_title) else context.getString(R.string.gdrive_page_fail_title)}</h2>
                    |<p>${if (ok) context.getString(R.string.gdrive_page_ok_text) else context.getString(R.string.gdrive_page_fail_text)}</p></body>""".trimMargin()
                val bytes = page.toByteArray()
                // The answer is already here: a browser that hangs up early must not lose the sign-in.
                runCatching {
                    client.getOutputStream().write(
                        ("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray() + bytes
                    )
                }
                return params
            }
        }
    }

    private fun post(url: String, vararg fields: Pair<String, String>): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 20_000
        c.readTimeout = 30_000
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        c.outputStream.use { it.write(form(*fields).toByteArray()) }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
        if (code !in 200..299) throw GDriveException(code, text.take(300))
        return text
    }

    private fun form(vararg fields: Pair<String, String>) =
        fields.joinToString("&") { (k, v) -> URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8") }

    private fun randomToken(bytes: Int): String {
        val b = ByteArray(bytes).also { SecureRandom().nextBytes(it) }
        return Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    companion object {
        const val SCOPE = "https://www.googleapis.com/auth/drive"
        private const val TOKEN_URL = "https://oauth2.googleapis.com/token"
        const val REFUSED_KEY = "key"
        const val REFUSED_SESSION = "session"

        /**
         * Client ID and Client secret from the JSON file downloaded from Google Cloud, or null if it has none.
         * Only "Desktop app" credentials: "Web application" ones do not accept the phone's sign-in address.
         */
        internal fun credentialFromJson(text: String): Pair<String, String>? = runCatching {
            val root = Json.parseToJsonElement(text.removePrefix("\uFEFF")).jsonObject
            if (root["web"] != null) return@runCatching null
            val client = root["installed"]?.jsonObject ?: root
            val id = client["client_id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val secret = client["client_secret"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (id.isEmpty() || secret.isEmpty()) null else id to secret
        }.getOrNull()

        /** Recusa que não se resolve a tentar outra vez (como RECUSAS_GOOGLE no gdrive.js do PC); null = outro erro. */
        internal fun refusal(e: Throwable): String? {
            if (e !is GDriveException || e.code !in 400..499) return null
            return when (Regex("\"error\"\\s*:\\s*\"([a-z_]+)\"").find(e.message.orEmpty())?.groupValues?.get(1)) {
                "invalid_client", "unauthorized_client", "deleted_client", "disabled_client" -> REFUSED_KEY
                "invalid_grant", "admin_policy_enforced", "access_denied" -> REFUSED_SESSION
                else -> null
            }
        }
    }
}

class GDriveException(val code: Int, message: String) : java.io.IOException(message)
