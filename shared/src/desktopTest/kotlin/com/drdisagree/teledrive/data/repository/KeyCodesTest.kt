package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.crypto.CryptoKeys
import com.drdisagree.teledrive.core.crypto.KeyBackupCodec
import com.drdisagree.teledrive.core.crypto.KeyCodes
import com.drdisagree.teledrive.core.crypto.KeyRing
import com.drdisagree.teledrive.core.crypto.PassphraseKdf
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.telegram.RemoteKeyText
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.CodeOutcome
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.io.encoding.Base64

/**
 * 20/12, pedido do Bruno: esqueceu a frase. Código de recuperação, código para passar a chave a
 * outro aparelho e frase nova sem a antiga, no mesmo formato que o Teldra do PC.
 */
class KeyCodesTest {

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
    private val teldraKey = ByteArray(32) { (it * 5 + 3).toByte() }
    private val sharedKey = ByteArray(32) { (it * 11 + 7).toByte() }

    @Before fun setUp() { KeyRing.repository = keys }
    @After fun tearDown() { KeyRing.repository = null }

    @Test
    fun `codes are typed loosely`() {
        val code = KeyCodes.newCode(KeyCodes.RECOVERY_LENGTH)
        assertEquals(24, code.length)
        assertEquals(6, KeyCodes.display(code).split('-').size)
        assertEquals(code, KeyCodes.normalize(KeyCodes.display(code).lowercase().replace('-', ' ')))
        assertEquals("ABCD0111", KeyCodes.normalize("ab-cd ol i1"))
    }

    @Test
    fun `recovery code made on the PC opens the Teldra Key of the disk`() = runBlocking {
        // Como o PC escreve: «#teldra-recovery teldra\n<Base64 TDKB>» com o código no lugar da frase.
        val code = "7KQ2M9XA4BCDEFGH0123JKMN"
        telegram.keyTexts = listOf(RemoteKeyText(900, "#teldra-recovery teldra\n" + Base64.Default.encode(codec.encode(teldraKey, code.toCharArray(), null))))
        val r = repo.useCode("7kq2-m9xa-4bcd-efgh-0123-jkmn")
        assertEquals(CodeOutcome.Opened(true, TEST_CHAT), (r as AppResult.Success).value)
        assertArrayEquals(teldraKey, KeyRing.diskKey(TEST_CHAT))
        // A frase nunca abre a cópia do código, e o código nunca conta como cópia da frase.
        assertTrue((repo.restore(code.toCharArray(), TEST_CHAT) as AppResult.Failure).error == com.drdisagree.teledrive.core.common.AppError.NotFound)
    }

    @Test
    fun `transfer code passes the shared key once and expires`() = runBlocking {
        keys.store(CryptoKeys.CONTENT, sharedKey)
        val made = (repo.createTransferCode(null) as AppResult.Success).value
        assertTrue(telegram.keyTexts.first().text.startsWith("#teldra-keytransfer teledrive "))
        keys.map.clear()
        val r = repo.useCode(made.code)
        assertEquals(CodeOutcome.Opened(false, TEST_CHAT), (r as AppResult.Success).value)
        assertArrayEquals(sharedKey, keys.get(CryptoKeys.CONTENT))
        assertTrue("used once", made.messageId in telegram.deletedMessages)
        // Expirado: não abre e sai do canal.
        val old = System.currentTimeMillis() - 1000
        telegram.keyTexts = listOf(RemoteKeyText(901, "#teldra-keytransfer teledrive $old\n" + Base64.Default.encode(codec.encode(sharedKey, "ABCDEFGH".toCharArray(), null))))
        assertEquals(CodeOutcome.Expired, (repo.useCode("ABCD-EFGH") as AppResult.Success).value)
        assertEquals(CodeOutcome.Incomplete, (repo.useCode("123") as AppResult.Success).value)
    }

    @Test
    fun `new recovery code replaces the old one`() = runBlocking {
        KeyRing.setDiskKey(TEST_CHAT, teldraKey)
        val first = (repo.createRecoveryCode(TEST_CHAT) as AppResult.Success).value
        val firstId = telegram.keyTexts.first().messageId
        val second = (repo.createRecoveryCode(TEST_CHAT) as AppResult.Success).value
        assertTrue(firstId in telegram.deletedMessages)
        assertEquals(CodeOutcome.WrongCode, (repo.useCode(first) as AppResult.Success).value)
        assertEquals(CodeOutcome.Opened(true, TEST_CHAT), (repo.useCode(second) as AppResult.Success).value)
    }

    @Test
    fun `new disk passphrase without the old one`() = runBlocking {
        telegram.keyTexts = listOf(RemoteKeyText(500, "#teldra-keybackup\n" + Base64.Default.encode(codec.encode(teldraKey, "frase esquecida".toCharArray(), null))))
        KeyRing.setDiskKey(TEST_CHAT, teldraKey)
        assertTrue(repo.changeDiskPassphrase(TEST_CHAT, "frase nova longa".toCharArray(), null, removeOld = true) is AppResult.Success)
        assertTrue(500L in telegram.deletedMessages)
        KeyRing.repository = MemoryKeys()
        assertTrue((repo.restore("frase nova longa".toCharArray(), TEST_CHAT) as AppResult.Success).value)
        assertArrayEquals(teldraKey, KeyRing.diskKey(TEST_CHAT))
    }
}
