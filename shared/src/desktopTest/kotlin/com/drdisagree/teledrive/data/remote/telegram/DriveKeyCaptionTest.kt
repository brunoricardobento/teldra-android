package com.drdisagree.teledrive.data.remote.telegram

import com.drdisagree.teledrive.core.crypto.CryptoKeys
import com.drdisagree.teledrive.core.crypto.KeyKind
import com.drdisagree.teledrive.core.crypto.KeyRing
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import kotlin.io.encoding.Base64
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Legendas «tdk1:» do TeleDrive 1.8 (chave própria do disco): ler, nunca escrever. */
class DriveKeyCaptionTest {

    private val shared = ByteArray(32) { 1 }
    private val driveKey = ByteArray(32) { 9 }
    private val store = HashMap<String, ByteArray>().apply { put(CryptoKeys.CONTENT, shared) }
    private val keys = object : WrappedKeyRepository {
        override fun getOrCreate(name: String, sizeBytes: Int) = store.getOrPut(name) { ByteArray(sizeBytes) }
        override fun wasRecreated(name: String) = false
        override fun get(name: String) = store[name]
        override fun exists(name: String) = name in store
        override fun store(name: String, key: ByteArray) { store[name] = key }
    }
    private val codec = ManifestCodec(StreamCrypto(), keys).also { KeyRing.repository = keys }

    @After fun tearDown() { KeyRing.repository = null }

    private val manifest = RemoteFileManifest(
        fileId = "f1", name = "a.mp4", folderPath = "/", mimeType = "video/mp4",
        sizeBytes = 10, encrypted = true, createdAt = 1, modifiedAt = 2
    )

    private fun tdk1(key: ByteArray): String {
        val plain = codec.encode(manifest, encrypt = false).removePrefix("td1:")
        return "tdk1:" + Base64.encode(StreamCrypto().encryptBytes(key, plain.toByteArray()))
    }

    @Test
    fun `tdk1 opens once the drive key is in the key ring`() {
        val caption = tdk1(driveKey)
        assertTrue(codec.isEncryptedManifest(caption))
        assertTrue(codec.isLocked(caption))
        KeyRing.addOld(driveKey)
        assertEquals("a.mp4", codec.decode(caption)?.name)
        assertFalse(codec.isLocked(caption))
    }

    @Test
    fun `tdk1 with an unknown key stays locked`() {
        assertNull(codec.decode(tdk1(ByteArray(32) { 5 })))
    }

    @Test
    fun `each file says which key opens it and keeps it when the caption is rewritten`() {
        val teldra = ByteArray(32) { 3 }
        val old = ByteArray(32) { 4 }
        KeyRing.setDiskKey(7, old)
        KeyRing.setDiskKey(7, teldra)
        fun kind(id: String?) = KeyRing.kindOf(id, 7)

        val fresh = codec.encode(manifest, encrypt = true, chatId = 7)
        assertTrue(fresh.startsWith("tde1:"))
        assertEquals(KeyKind.TELDRA, kind(codec.open(fresh)?.keyId))
        val otherDisk = codec.encode(manifest, encrypt = true, chatId = 8)
        assertEquals(KeyKind.TELEDRIVE, kind(codec.open(otherDisk)?.keyId))
        assertNull(codec.open(codec.encode(manifest, encrypt = false))?.keyId)

        for ((key, expected) in listOf(
            shared to KeyKind.TELEDRIVE, teldra to KeyKind.TELDRA, old to KeyKind.RETIRED
        )) {
            val rewritten = codec.encode(manifest, encrypt = true, chatId = 7, keyId = KeyRing.idOf(key))
            assertEquals(expected, kind(codec.open(rewritten)?.keyId))
        }
        assertNull(kind("unknown"))
    }

    @Test
    fun `a disk's own key seals its uploads without creating a shared key`() {
        val teldra = ByteArray(32) { 3 }
        store.remove(CryptoKeys.CONTENT)
        KeyRing.setDiskKey(7, teldra)
        codec.encode(manifest, encrypt = true, chatId = 7)
        assertTrue(KeyRing.bodyKeyFor(7) { error("shared key asked for") }.contentEquals(teldra))
        assertFalse(CryptoKeys.CONTENT in store)
    }

    @Test
    fun `only a key known to be current replaces the disk's key`() {
        val first = ByteArray(32) { 3 }
        val second = ByteArray(32) { 4 }
        KeyRing.learn(first, teleDrive = false, chatId = 7)
        KeyRing.learn(second, teleDrive = false, chatId = 7)
        assertTrue(KeyRing.diskKey(7)!!.contentEquals(first))
        KeyRing.learn(second, teleDrive = false, chatId = 7, current = true)
        assertTrue(KeyRing.diskKey(7)!!.contentEquals(second))
        assertEquals(KeyKind.TELDRA, KeyRing.kindOf(KeyRing.idOf(second), 7))
        assertEquals(KeyKind.RETIRED, KeyRing.kindOf(KeyRing.idOf(first), 7))
    }

    @Test
    fun `old keys never make captions tdk1`() {
        KeyRing.addOld(driveKey)
        assertTrue(codec.encode(manifest, encrypt = true, chatId = 7).startsWith("tde1:"))
    }

    @Test
    fun `a disk restored from a drivekey copy writes tdk1 with that key`() {
        KeyRing.setTeleDriveDiskKey(7, driveKey)
        val caption = codec.encode(manifest, encrypt = true, chatId = 7)
        assertTrue(caption.startsWith("tdk1:"))
        val sealed = Base64.decode(caption.removePrefix("tdk1:"))
        StreamCrypto().decryptBytes(driveKey, sealed) // abre com a chave do disco
        assertEquals("a.mp4", codec.decode(caption)?.name)
        assertTrue(codec.encode(manifest, encrypt = true, chatId = 8).startsWith("tde1:"))
        assertTrue(codec.encode(manifest, encrypt = false, chatId = 7).startsWith("td1:"))
        assertTrue(KeyRing.bodyKeyFor(7) { shared }.contentEquals(driveKey))
        assertTrue(KeyRing.bodyKeyFor(8) { shared }.contentEquals(shared))
    }
}
