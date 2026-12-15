package com.drdisagree.teledrive.core.crypto

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

/**
 * Layout: MAGIC(4) VERSION(1) iterations(4) salt(16) hintLength(2) hint(utf-8), then the AES-GCM
 * blob. Version 2 (TeleDrive 1.8) adds a scope byte after VERSION: 0 = shared key, 1 = a
 * drive's own key. Both versions are read; this app still writes version 1. The hint is plaintext, so the UI must warn against putting the passphrase in it.
 */
class KeyBackupCodec(
    private val passphraseKdf: PassphraseKdf,
    private val streamCrypto: StreamCrypto
) {

    fun encode(contentKey: ByteArray, passphrase: CharArray, hint: String?): ByteArray {
        val salt = passphraseKdf.newSalt()
        val kek = passphraseKdf.deriveKey(passphrase, salt)
        val sealed = streamCrypto.encryptBytes(kek, contentKey)
        val hintBytes = hint.orEmpty().take(MAX_HINT_LENGTH).toByteArray(StandardCharsets.UTF_8)
        return ByteBuffer.allocate(
            MAGIC.size + 1 + 4 + salt.size + 2 + hintBytes.size + sealed.size
        )
            .put(MAGIC)
            .put(VERSION)
            .putInt(PassphraseKdf.ITERATIONS)
            .put(salt)
            .putShort(hintBytes.size.toShort())
            .put(hintBytes)
            .put(sealed)
            .array()
    }

    fun readInfo(blob: ByteArray): KeyBackupInfo? = runCatching {
        val buffer = header(blob)
        val hintLength = buffer.short.toInt()
        val hintBytes = ByteArray(hintLength).also(buffer::get)
        KeyBackupInfo(
            hint = String(hintBytes, StandardCharsets.UTF_8).takeIf { it.isNotEmpty() },
            driveKey = isDriveKey(blob)
        )
    }.getOrNull()

    /** Returns null when the passphrase is wrong or the blob is corrupt. */
    fun decode(blob: ByteArray, passphrase: CharArray): ByteArray? = runCatching {
        val buffer = ByteBuffer.wrap(blob)
        val magic = ByteArray(MAGIC.size).also(buffer::get)
        require(magic.contentEquals(MAGIC)) { "Not a key backup" }
        readScope(buffer)
        val iterations = buffer.int
        require(iterations in 10_000..10_000_000) { "Implausible iteration count" }
        val salt = ByteArray(SALT_LENGTH).also(buffer::get)
        val hintLength = buffer.short.toInt()
        require(hintLength in 0..MAX_HINT_LENGTH * 4) { "Invalid hint length" }
        buffer.position(buffer.position() + hintLength)
        val sealed = ByteArray(buffer.remaining()).also(buffer::get)
        val kek = passphraseKdf.deriveKey(passphrase, salt, iterations)
        streamCrypto.decryptBytesExact(kek, sealed)
    }.getOrNull()

    private fun header(blob: ByteArray): ByteBuffer {
        val buffer = ByteBuffer.wrap(blob)
        val magic = ByteArray(MAGIC.size).also(buffer::get)
        require(magic.contentEquals(MAGIC)) { "Not a key backup" }
        readScope(buffer)
        buffer.int
        buffer.position(buffer.position() + SALT_LENGTH)
        return buffer
    }

    /** Cópia da chave própria de um disco (TDKB v2 com âmbito 1), não da chave partilhada. */
    fun isDriveKey(blob: ByteArray): Boolean = runCatching {
        val buffer = ByteBuffer.wrap(blob)
        val magic = ByteArray(MAGIC.size).also(buffer::get)
        magic.contentEquals(MAGIC) && readScope(buffer) == SCOPE_DRIVE
    }.getOrDefault(false)

    /** Lê a versão (e, na 2, o âmbito); devolve o âmbito. */
    private fun readScope(buffer: ByteBuffer): Byte = when (buffer.get()) {
        VERSION -> SCOPE_SHARED
        VERSION_SCOPED -> buffer.get().also { require(it == SCOPE_SHARED || it == SCOPE_DRIVE) { "Unknown scope" } }
        else -> throw IllegalArgumentException("Unsupported version")
    }

    companion object {
        private const val VERSION_SCOPED: Byte = 2
        private const val SCOPE_SHARED: Byte = 0
        private const val SCOPE_DRIVE: Byte = 1
        private val MAGIC = byteArrayOf(0x54, 0x44, 0x4B, 0x42) // "TDKB"
        private const val VERSION: Byte = 1
        private const val SALT_LENGTH = 16
        private const val MAX_HINT_LENGTH = 128
        const val BACKUP_FILE_NAME = "teledrive.keybackup"
    }
}
