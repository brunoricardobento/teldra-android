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

    /**
     * [chatId]: o disco onde a legenda fica. Num disco com chave do TeleDrive 1.8 (restaurada de
     * «#drivekey») a legenda sai em «tdk1:» com essa chave, como no PC e no TeleDrive 1.8.
     * Num disco com Chave Teldra, uma legenda nova sai em «tde1:» com a Chave Teldra dele.
     * [keyId]: a chave que já cifra o conteúdo; a legenda reescrita fica na mesma, como no PC.
     */
    fun encode(
        manifest: RemoteFileManifest,
        encrypt: Boolean,
        chatId: Long? = null,
        keyId: String? = null
    ): String {
        val fields = json.encodeToJsonElement(RemoteFileManifest.serializer(), manifest).jsonObject
        val payload = json.encodeToString(
            JsonObject.serializer(),
            ExtraFields.appendTo(fields, manifest.extra)
        )
        val ownKey = if (encrypt) KeyRing.byId(keyId) else null
        val driveKey = if (encrypt) {
            KeyRing.teleDriveDiskKey(chatId)?.takeIf { ownKey == null || it.contentEquals(ownKey) }
        } else {
            null
        }
        return if (driveKey != null) {
            PREFIX_DRIVE_KEY + Base64.encode(
                streamCrypto.encryptBytes(driveKey, payload.toByteArray(Charsets.UTF_8))
            )
        } else if (encrypt) {
            val key = ownKey
                ?: KeyRing.bodyKeyFor(chatId) { wrappedKeyRepository.getOrCreate(CryptoKeys.CONTENT) }
            PREFIX_ENCRYPTED + Base64.encode(
                streamCrypto.encryptBytes(key, payload.toByteArray(Charsets.UTF_8))
            )
        } else {
            PREFIX_PLAIN + payload
        }
    }

    fun decode(caption: String): RemoteFileManifest? = open(caption)?.manifest

    /** O manifesto e o identificador da chave que abriu a legenda (nulo se não é cifrada). */
    fun open(caption: String): OpenedCaption? = runCatching {
        when {
            caption.startsWith(PREFIX_PLAIN) ->
                OpenedCaption(parse(caption.removePrefix(PREFIX_PLAIN)), null)

            caption.startsWith(PREFIX_ENCRYPTED) || caption.startsWith(PREFIX_DRIVE_KEY) -> {
                // «tdk1:» (TeleDrive 1.8) é o mesmo selo com a chave própria do disco:
                // experimenta-se a TeleDrive primeiro e depois as outras chaves do chaveiro.
                val sealed = Base64.decode(caption.substringAfter(':'))
                val first = wrappedKeyRepository.get(CryptoKeys.CONTENT) ?: KeyRing.primary() ?: return null
                val (key, plaintext) = KeyRing.withKeys(first, null) {
                    it to streamCrypto.decryptBytesExact(it, sealed)
                }
                OpenedCaption(parse(String(plaintext, Charsets.UTF_8)), KeyRing.idOf(key))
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

    class OpenedCaption(val manifest: RemoteFileManifest, val keyId: String?)

    companion object {
        private const val PREFIX_PLAIN = "td1:"
        private const val PREFIX_ENCRYPTED = "tde1:"
        /** TeleDrive 1.8: legenda selada com a chave própria do disco. */
        private const val PREFIX_DRIVE_KEY = "tdk1:"
    }
}
