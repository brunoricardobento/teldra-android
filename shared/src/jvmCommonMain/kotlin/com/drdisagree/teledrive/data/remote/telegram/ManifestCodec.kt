package com.drdisagree.teledrive.data.remote.telegram

import com.drdisagree.teledrive.core.crypto.KeyRing
import kotlin.io.encoding.Base64
import com.drdisagree.teledrive.core.crypto.CryptoKeys
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Captions are "td1:" plus JSON, or "tde1:" plus base64 AES-GCM of it, so a leak reveals nothing
 * about encrypted files.
 */
class ManifestCodec(
    private val streamCrypto: StreamCrypto,
    private val wrappedKeyRepository: WrappedKeyRepository
) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    fun encode(manifest: RemoteFileManifest, encrypt: Boolean): String {
        val fields = json.encodeToJsonElement(RemoteFileManifest.serializer(), manifest).jsonObject
        val payload = json.encodeToString(
            JsonObject.serializer(),
            ExtraFields.appendTo(fields, manifest.extra)
        )
        return if (encrypt) {
            val key = wrappedKeyRepository.getOrCreate(CryptoKeys.CONTENT)
            PREFIX_ENCRYPTED + Base64.encode(
                streamCrypto.encryptBytes(key, payload.toByteArray(Charsets.UTF_8))
            )
        } else {
            PREFIX_PLAIN + payload
        }
    }

    fun decode(caption: String): RemoteFileManifest? = runCatching {
        when {
            caption.startsWith(PREFIX_PLAIN) -> parse(caption.removePrefix(PREFIX_PLAIN))

            caption.startsWith(PREFIX_ENCRYPTED) || caption.startsWith(PREFIX_DRIVE_KEY) -> {
                // «tdk1:» (TeleDrive 1.8) é o mesmo selo com a chave própria do disco:
                // experimenta-se a TeleDrive primeiro e depois as outras chaves do chaveiro.
                val sealed = Base64.decode(caption.substringAfter(':'))
                val first = wrappedKeyRepository.get(CryptoKeys.CONTENT) ?: KeyRing.primary() ?: return null
                val plaintext = KeyRing.withKeys(first, null) { streamCrypto.decryptBytes(it, sealed) }
                parse(String(plaintext, Charsets.UTF_8))
            }

            else -> null
        }
    }.getOrNull()

    private fun parse(payload: String): RemoteFileManifest {
        val fields = json.parseToJsonElement(payload).jsonObject
        return json.decodeFromJsonElement(RemoteFileManifest.serializer(), fields).copy(
            extra = ExtraFields.unknownIn(fields, RemoteFileManifest.serializer().descriptor)
        )
    }

    fun isEncryptedManifest(caption: String): Boolean =
        caption.startsWith(PREFIX_ENCRYPTED) || caption.startsWith(PREFIX_DRIVE_KEY)

    /** Cifrada e nenhuma chave deste aparelho a abre (TeleDrive, Teldra do disco, antigas). */
    fun isLocked(caption: String): Boolean =
        isEncryptedManifest(caption) && decode(caption) == null

    companion object {
        private const val PREFIX_PLAIN = "td1:"
        private const val PREFIX_ENCRYPTED = "tde1:"
        /** TeleDrive 1.8: legenda selada com a chave própria do disco (só se lê, nunca se escreve). */
        private const val PREFIX_DRIVE_KEY = "tdk1:"
    }
}
