package com.drdisagree.teledrive.core.crypto

import java.security.SecureRandom

/**
 * Teldra (20/12): códigos para quem esqueceu a frase, iguais aos do PC (cifra.js):
 * Crockford Base32 (sem I, L, O, U), mostrados em grupos de 4 com traços. O código é a
 * «frase» de uma cópia TDKB normal, guardada no canal em mensagem de texto.
 */
object KeyCodes {
    /** Código de recuperação: 120 bits. */
    const val RECOVERY_LENGTH = 24
    /** Código para passar a chave a outro aparelho: 40 bits, 10 minutos, uma só vez. */
    const val TRANSFER_LENGTH = 8
    const val TRANSFER_MILLIS = 10 * 60 * 1000L
    const val SCOPE_TELEDRIVE = "teledrive"
    const val SCOPE_TELDRA = "teldra"

    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private val random = SecureRandom()

    fun newCode(length: Int): String = buildString { repeat(length) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }

    /** Como foi escrito (traços, espaços, minúsculas, O por 0, I/L por 1) → a forma usada na derivação. */
    fun normalize(typed: String): String = typed.uppercase()
        .replace('O', '0').replace('I', '1').replace('L', '1')
        .filter { it in '0'..'9' || it in 'A'..'Z' }

    fun display(code: String): String = code.chunked(4).joinToString("-")
}
