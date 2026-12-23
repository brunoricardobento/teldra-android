package com.drdisagree.teledrive.core.crypto

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Várias chaves, como no Teldra do PC (cifra.js, Chaveiro): a Chave TeleDrive (a «content»
 * do TeleDrive), as Chaves Teldra próprias de cada disco e as chaves retiradas (antigas).
 * O formato dos ficheiros é o mesmo; só muda a chave, e o GCM só confere com a certa,
 * por isso decifrar é experimentar as chaves por ordem e lembrar a que serviu.
 *
 * As chaves extra ficam no [WrappedKeyRepository] (cifradas pelo Keystore), num só
 * registo «keyring»: [tipo 1 byte][disco 8 bytes][chave 32 bytes] por chave.
 */
object KeyRing {

    const val EXTRA = "keyring"
    private const val DISK: Byte = 1
    private const val OLD: Byte = 2
    /** Chave própria de um disco do TeleDrive 1.8 (cópia «#drivekey»): o disco passa a escrever «tdk1:». */
    private const val TDK: Byte = 3
    private const val RECORD = 1 + 8 + 32

    @Volatile var repository: WrappedKeyRepository? = null

    /** Sal da parte (8 bytes, hex) → chave que a abriu. */
    private val bySalt = ConcurrentHashMap<String, ByteArray>()

    private data class Entry(val type: Byte, val chatId: Long, val key: ByteArray)

    @Synchronized
    private fun entries(): List<Entry> {
        val blob = repository?.get(EXTRA) ?: return emptyList()
        val out = ArrayList<Entry>()
        val b = ByteBuffer.wrap(blob)
        while (b.remaining() >= RECORD) {
            val type = b.get()
            val chat = b.long
            val key = ByteArray(32).also { b.get(it) }
            out += Entry(type, chat, key)
        }
        return out
    }

    @Synchronized
    private fun save(list: List<Entry>) {
        val repo = repository ?: return
        val b = ByteBuffer.allocate(list.size * RECORD)
        list.forEach { b.put(it.type).putLong(it.chatId).put(it.key) }
        repo.store(EXTRA, b.array())
    }

    /** A Chave TeleDrive (pode não existir). */
    fun content(): ByteArray? = repository?.get(CryptoKeys.CONTENT)

    /** Todas as chaves, pela ordem: TeleDrive, Teldra dos discos, retiradas. */
    fun all(): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        fun add(k: ByteArray?) { if (k != null && out.none { it.contentEquals(k) }) out += k }
        add(content())
        val e = entries()
        e.filter { it.type == DISK }.forEach { add(it.key) }
        e.filter { it.type == TDK }.forEach { add(it.key) }
        e.filter { it.type == OLD }.forEach { add(it.key) }
        return out
    }

    /** Há alguma chave neste aparelho. */
    fun hasAny(): Boolean = all().isNotEmpty()

    /** A chave para decifrar quando o sítio só sabe de uma: a TeleDrive, ou outra qualquer. */
    fun primary(): ByteArray? = content() ?: all().firstOrNull()

    fun diskKey(chatId: Long): ByteArray? = entries().firstOrNull { it.type == DISK && it.chatId == chatId }?.key

    /** A chave do TeleDrive 1.8 própria deste disco, se foi restaurada de uma cópia «#drivekey». */
    fun teleDriveDiskKey(chatId: Long?): ByteArray? =
        chatId?.let { c -> entries().firstOrNull { it.type == TDK && it.chatId == c }?.key }

    /**
     * Guarda a chave de disco do TeleDrive 1.8 para [chatId] (como o PC, cifra.json «tdk»).
     * Se o disco já tiver uma diferente, esta fica só para ler.
     */
    @Synchronized
    fun setTeleDriveDiskKey(chatId: Long, key: ByteArray) {
        require(key.size == 32)
        val list = entries().toMutableList()
        val current = list.firstOrNull { it.type == TDK && it.chatId == chatId }
        if (current != null) {
            if (!current.key.contentEquals(key)) addOld(key)
            return
        }
        list.removeAll { it.type == OLD && it.key.contentEquals(key) }
        list += Entry(TDK, chatId, key)
        save(list)
        bySalt.clear()
    }

    /** The key that belongs to this disk alone: its TeleDrive 1.8 key or its Teldra key. */
    fun ownKeyFor(chatId: Long?): ByteArray? = teleDriveDiskKey(chatId) ?: chatId?.let(::diskKey)

    /** The key that seals new uploads to a disk: its own key, otherwise [fallback] (the shared one). */
    fun bodyKeyFor(chatId: Long?, fallback: () -> ByteArray): ByteArray = ownKeyFor(chatId) ?: fallback()

    /** Discos com Chave Teldra neste aparelho. */
    fun disksWithKey(): Set<Long> = entries().filter { it.type == DISK }.map { it.chatId }.toSet()

    /** Dá (ou troca) a Chave Teldra de um disco; a anterior fica como retirada. */
    @Synchronized
    fun setDiskKey(chatId: Long, key: ByteArray) {
        require(key.size == 32)
        val list = entries().toMutableList()
        val previous = list.firstOrNull { it.type == DISK && it.chatId == chatId }
        if (previous != null && previous.key.contentEquals(key)) return
        list.removeAll { it.type == DISK && it.chatId == chatId }
        list.removeAll { it.type == OLD && it.key.contentEquals(key) }
        previous?.let { p -> if (list.none { it.key.contentEquals(p.key) }) list += Entry(OLD, 0, p.key) }
        list += Entry(DISK, chatId, key)
        save(list)
        bySalt.clear()
    }

    /** Guarda uma chave antiga (cópias velhas, frase antiga): só para ler. */
    @Synchronized
    fun addOld(key: ByteArray) {
        require(key.size == 32)
        if (all().any { it.contentEquals(key) }) return
        save(entries() + Entry(OLD, 0, key))
    }

    /**
     * Guarda uma chave descoberta: TeleDrive se ainda não houver, senão retirada.
     * [current]: this is known to be the Teldra key the disk uses now, so it replaces the one held
     * here. New uploads are sealed with the disk's key, and must not keep using a retired one.
     */
    fun learn(key: ByteArray, teleDrive: Boolean, chatId: Long?, current: Boolean = false) {
        val repo = repository ?: return
        when {
            !teleDrive && chatId != null && current -> setDiskKey(chatId, key)
            teleDrive && !repo.exists(CryptoKeys.CONTENT) -> repo.store(CryptoKeys.CONTENT, key)
            !teleDrive && chatId != null && diskKey(chatId) == null -> setDiskKey(chatId, key)
            else -> addOld(key)
        }
    }

    /** Identificador curto e público de uma chave (como idChave no PC). */
    fun idOf(key: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(key).joinToString("") { "%02x".format(it) }.take(12)

    /** De quem é a chave [keyId], para o selo dos ficheiros (como tipoChave no PC). */
    fun kindOf(keyId: String?, chatId: Long?): KeyKind? {
        if (keyId == null) return null
        fun isId(k: ByteArray?) = k != null && idOf(k) == keyId
        return when {
            isId(content()) -> KeyKind.TELEDRIVE
            chatId != null && (isId(diskKey(chatId)) || isId(teleDriveDiskKey(chatId))) -> KeyKind.TELDRA
            all().any { isId(it) } -> KeyKind.RETIRED
            else -> null
        }
    }

    /** A chave deste aparelho com o identificador [keyId]. */
    fun byId(keyId: String?): ByteArray? = keyId?.let { id -> all().firstOrNull { idOf(it) == id } }

    // ---------------------------------------------------------------- decifrar

    private fun saltKey(salt: ByteArray) = salt.joinToString("") { "%02x".format(it) }

    /**
     * Experimenta [first] e depois as outras chaves em [attempt]; lembra pela parte ([salt])
     * a que serviu. Lança o erro da primeira se nenhuma servir.
     */
    fun <T> withKeys(first: ByteArray?, salt: ByteArray?, attempt: (ByteArray) -> T): T {
        val remembered = salt?.let { bySalt[saltKey(it)] }
        val tried = ArrayList<ByteArray>(4)
        var firstError: Throwable? = null
        fun tryKey(k: ByteArray?): Pair<Boolean, T?> {
            if (k == null || tried.any { it.contentEquals(k) }) return false to null
            tried += k
            return try {
                val r = attempt(k)
                if (salt != null && remembered !== k) bySalt[saltKey(salt)] = k
                true to r
            } catch (e: java.security.GeneralSecurityException) {
                if (firstError == null) firstError = e
                false to null
            }
        }
        tryKey(remembered).let { (ok, r) -> @Suppress("UNCHECKED_CAST") if (ok) return r as T }
        tryKey(first).let { (ok, r) -> @Suppress("UNCHECKED_CAST") if (ok) return r as T }
        // Só aqui se lê o resto do chaveiro (o normal é a primeira chave servir).
        for (k in all()) tryKey(k).let { (ok, r) -> @Suppress("UNCHECKED_CAST") if (ok) return r as T }
        throw firstError ?: KeyUnavailableException(CryptoKeys.CONTENT)
    }
}
