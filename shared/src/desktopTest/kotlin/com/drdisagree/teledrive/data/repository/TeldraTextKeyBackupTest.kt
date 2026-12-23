package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.crypto.KeyBackupCodec
import com.drdisagree.teledrive.core.crypto.KeyRing
import com.drdisagree.teledrive.core.crypto.PassphraseKdf
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.telegram.RemoteKeyText
import com.drdisagree.teledrive.domain.model.UserPreferences
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.io.encoding.Base64

/**
 * 20/12: a Chave Teldra criada no PC é guardada como MENSAGEM DE TEXTO
 * («#teldra-keybackup\n<Base64 TDKB>»). A app tem de a encontrar e abrir com a frase.
 */
class TeldraTextKeyBackupTest {

    private class MemoryKeys : WrappedKeyRepository {
        val map = HashMap<String, ByteArray>()
        override fun getOrCreate(name: String, sizeBytes: Int) = map.getOrPut(name) { ByteArray(sizeBytes) }
        override fun wasRecreated(name: String) = false
        override fun get(name: String) = map[name]
        override fun exists(name: String) = name in map
        override fun store(name: String, key: ByteArray) { map[name] = key }
    }

    private val codec = KeyBackupCodec(PassphraseKdf(), StreamCrypto())
    private val keys = MemoryKeys()
    private val telegram = FakeTelegram()
    private val repo = KeyBackupRepositoryImpl(
        FakeStoragePaths(), telegram, codec, keys,
        FakeSettings(UserPreferences(storageChatId = TEST_CHAT))
    )
    private val teldraKey = ByteArray(32) { (it * 7 + 1).toByte() }

    @Before fun setUp() { KeyRing.repository = keys }
    @After fun tearDown() { KeyRing.repository = null }

    private fun pcTextCopy(phrase: String, hint: String?) = RemoteKeyText(
        messageId = 500L,
        text = "#teldra-keybackup\n" + Base64.Default.encode(codec.encode(teldraKey, phrase.toCharArray(), hint))
    )

    @Test
    fun `text copy from the PC unlocks the disk with its Teldra Key`() = runBlocking {
        telegram.keyTexts = listOf(pcTextCopy("frase do disco", "gato"))
        val result = repo.restore("frase do disco".toCharArray(), TEST_CHAT)
        assertTrue(result is AppResult.Success && result.value)
        assertArrayEquals(teldraKey, KeyRing.diskKey(TEST_CHAT))
    }

    @Test
    fun `a key changed on the PC replaces the one this device held`() = runBlocking {
        val before = ByteArray(32) { 9 }
        KeyRing.setDiskKey(TEST_CHAT, before)
        val oldCopy = RemoteKeyText(
            messageId = 400L,
            text = "#teldra-keybackup\n" +
                Base64.Default.encode(codec.encode(before, "frase antiga".toCharArray(), null))
        )
        telegram.keyTexts = listOf(oldCopy, pcTextCopy("frase do disco", null))

        repo.restore("frase do disco".toCharArray(), TEST_CHAT)
        assertArrayEquals(teldraKey, KeyRing.diskKey(TEST_CHAT))

        // The retired key's phrase must not bring the retired key back into use.
        repo.restore("frase antiga".toCharArray(), TEST_CHAT)
        assertArrayEquals(teldraKey, KeyRing.diskKey(TEST_CHAT))
        assertTrue(KeyRing.all().any { it.contentEquals(before) })
    }

    @Test
    fun `restore of all disks also reads text copies`() = runBlocking {
        telegram.keyTexts = listOf(pcTextCopy("frase do disco", null))
        val result = repo.restore("frase do disco".toCharArray())
        assertTrue(result is AppResult.Success && result.value)
        assertArrayEquals(teldraKey, KeyRing.diskKey(TEST_CHAT))
    }

    @Test
    fun `disk hint comes from the Teldra text copy`() = runBlocking {
        telegram.keyTexts = listOf(pcTextCopy("frase do disco", "gato"))
        val hint = repo.backupHint(TEST_CHAT)
        assertEquals("gato", (hint as AppResult.Success).value)
    }

    @Test
    fun `wrong passphrase keeps the disk locked`() = runBlocking {
        telegram.keyTexts = listOf(pcTextCopy("frase do disco", null))
        val result = repo.restore("outra".toCharArray(), TEST_CHAT)
        assertTrue(result is AppResult.Success && !result.value)
        assertEquals(null, KeyRing.diskKey(TEST_CHAT))
    }
}
