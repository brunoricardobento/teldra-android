package com.drdisagree.teledrive.core.crypto

import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64

/**
 * Teldra (20/12): pedir a chave a outro aparelho, igual ao PC (cifra.js). O aparelho SEM a chave
 * publica no canal do disco um pedido com uma chave pública P-256 nova; o aparelho COM a chave
 * mostra «Aceitar / Recusar» (com 4 algarismos que os dois ecrãs mostram) e responde com as chaves
 * seladas para essa chave pública (ECDH + AES-256-GCM). Só quem pediu abre a resposta.
 *
 *   «#teldra-keyrequest <pc|android> <validade ms>\n<Base64 da chave pública (65 bytes)>»
 *   «#teldra-keyreply <id do pedido> ok\n<Base64: pública de quem responde (65) | iv (12) | cifrado | tag (16)>»
 *   «#teldra-keyreply <id do pedido> no»
 */
object KeyRequest {
    const val REQUEST = "#teldra-keyrequest"
    const val REPLY = "#teldra-keyreply"
    const val VALID_MILLIS = 10 * 60 * 1000L
    private val LABEL = "teldra-keyreply-v1".toByteArray(Charsets.US_ASCII)
    private val random = SecureRandom()

    data class Request(val device: String, val expires: Long, val publicKey: ByteArray)
    data class Reply(val requestId: Long, val accepted: Boolean, val blob: ByteArray?)
    data class GivenKey(val scope: String, val key: ByteArray)

    private val params: ECParameterSpec by lazy {
        val g = KeyPairGenerator.getInstance("EC")
        g.initialize(ECGenParameterSpec("secp256r1"))
        (g.generateKeyPair().public as ECPublicKey).params
    }

    fun newKeyPair(): KeyPair = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"), random)
    }.generateKeyPair()

    /** Ponto não comprimido (0x04 | X | Y), como o Node.js. */
    fun encodePublic(key: ECPublicKey): ByteArray =
        byteArrayOf(4) + fixed(key.w.affineX) + fixed(key.w.affineY)

    private fun fixed(n: BigInteger): ByteArray {
        val b = n.toByteArray()
        return when {
            b.size == 32 -> b
            b.size > 32 -> b.copyOfRange(b.size - 32, b.size)
            else -> ByteArray(32 - b.size) + b
        }
    }

    fun decodePublic(raw: ByteArray): ECPublicKey {
        require(raw.size == 65 && raw[0] == 4.toByte()) { "public key" }
        val point = ECPoint(BigInteger(1, raw.copyOfRange(1, 33)), BigInteger(1, raw.copyOfRange(33, 65)))
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(point, params)) as ECPublicKey
    }

    /** Chave privada a partir do escalar (só para o vetor de teste partilhado com o PC). */
    fun privateFromScalar(d: ByteArray): ECPrivateKey =
        KeyFactory.getInstance("EC").generatePrivate(ECPrivateKeySpec(BigInteger(1, d), params)) as ECPrivateKey

    /** 4 algarismos que os dois aparelhos mostram (SHA-256 da chave pública). */
    fun confirmationCode(publicKey: ByteArray): String {
        val h = MessageDigest.getInstance("SHA-256").digest(publicKey)
        val n = ((h[0].toLong() and 0xff) shl 24) or ((h[1].toLong() and 0xff) shl 16) or
            ((h[2].toLong() and 0xff) shl 8) or (h[3].toLong() and 0xff)
        return (n % 10000).toString().padStart(4, '0')
    }

    fun requestText(expires: Long, publicKey: ByteArray): String =
        "$REQUEST android $expires\n" + Base64.Default.encode(publicKey)

    fun parseRequest(text: String): Request? {
        val lines = text.lines()
        val head = lines.firstOrNull().orEmpty().trim().split(Regex("\\s+"))
        if (head.getOrNull(0) != REQUEST) return null
        val expires = head.getOrNull(2)?.toLongOrNull() ?: return null
        val pub = runCatching {
            Base64.Default.decode(lines.drop(1).joinToString("").replace(Regex("\\s+"), ""))
        }.getOrNull() ?: return null
        if (pub.size != 65 || pub[0] != 4.toByte()) return null
        return Request(if (head.getOrNull(1) == "android") "android" else "pc", expires, pub)
    }

    private fun secretKey(mine: ECPrivateKey, theirs: ECPublicKey): SecretKeySpec {
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(mine)
        ka.doPhase(theirs, true)
        val shared = ka.generateSecret()
        val md = MessageDigest.getInstance("SHA-256")
        md.update(LABEL)
        md.update(shared)
        return SecretKeySpec(md.digest(), "AES")
    }

    /** Sela as chaves para a chave pública de quem pediu. */
    fun seal(requestPublic: ByteArray, keys: List<GivenKey>): ByteArray {
        val me = newKeyPair()
        val k = secretKey(me.private as ECPrivateKey, decodePublic(requestPublic))
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val json = keys.joinToString(",", "{\"v\":1,\"k\":[", "]}") { g ->
            "{\"a\":\"${if (g.scope == KeyCodes.SCOPE_TELDRA) "teldra" else "teledrive"}\",\"k\":\"${Base64.Default.encode(g.key)}\"}"
        }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, k, GCMParameterSpec(128, iv))
        c.updateAAD(LABEL)
        return encodePublic(me.public as ECPublicKey) + iv + c.doFinal(json.toByteArray(Charsets.UTF_8))
    }

    /** Abre uma resposta com a chave privada do pedido. Lança se não for para nós. */
    fun open(mine: ECPrivateKey, blob: ByteArray): List<GivenKey> {
        require(blob.size >= 65 + 12 + 16 + 2) { "short" }
        val k = secretKey(mine, decodePublic(blob.copyOfRange(0, 65)))
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, blob.copyOfRange(65, 77)))
        c.updateAAD(LABEL)
        val json = c.doFinal(blob.copyOfRange(77, blob.size)).toString(Charsets.UTF_8)
        // {"v":1,"k":[{"a":"teldra","k":"..."}, ...]}: formato fixo, sem biblioteca de JSON.
        return Regex("\"a\"\\s*:\\s*\"(teldra|teledrive)\"\\s*,\\s*\"k\"\\s*:\\s*\"([A-Za-z0-9+/=]+)\"")
            .findAll(json)
            .map { GivenKey(it.groupValues[1], Base64.Default.decode(it.groupValues[2])) }
            .filter { it.key.size == 32 }
            .toList()
    }

    /**
     * O número da mensagem que vai no texto é o do Telegram (o mesmo que o PC vê). O TDLib numera as
     * mensagens de outra forma (número do servidor × 2^20), por isso converte-se sempre aqui.
     */
    fun serverMessageId(tdlibMessageId: Long): Long = tdlibMessageId shr 20

    fun replyText(requestId: Long, blob: ByteArray?): String =
        if (blob == null) "$REPLY $requestId no" else "$REPLY $requestId ok\n" + Base64.Default.encode(blob)

    fun parseReply(text: String): Reply? {
        val lines = text.lines()
        val head = lines.firstOrNull().orEmpty().trim().split(Regex("\\s+"))
        if (head.getOrNull(0) != REPLY) return null
        val id = head.getOrNull(1)?.toLongOrNull() ?: return null
        val ok = head.getOrNull(2) == "ok"
        var blob: ByteArray? = null
        if (ok) {
            blob = runCatching {
                Base64.Default.decode(lines.drop(1).joinToString("").replace(Regex("\\s+"), ""))
            }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        }
        return Reply(id, ok, blob)
    }
}
