package com.drdisagree.teledrive.domain.model

/**
 * Teldra: avisos de proteção de cada disco no Telegram (fim do título, aviso na
 * descrição e mensagem fixada), iguais aos do Teldra do PC (src/canais.js, LINGUAS).
 * São só para pessoas: os discos reconhecem-se pelo «TeleDrive» no início do título
 * e pelas marcas na descrição, que nunca mudam. As 8 línguas do Teldra (pt, en, zh, pt-BR, es, it, id, ru). Seguem a língua da app; reescrevem-se
 * só ao criar um disco e quando se muda a língua (pedido do Bruno).
 */
object DriveProtection {
    class Texts(val suffix: String, val notice: String, val pinned: List<String>)

    const val PINNED_MARK = "#teldra-aviso"
    const val TITLE_LIMIT = 128
    const val DESCRIPTION_LIMIT = 255

    private val LANGUAGES = linkedMapOf(
        "pt" to Texts(
            " (NÃO APAGAR NO TELEGRAM)",
            "⚠️ Este canal é um disco (Teldra/TeleDrive). Não o apagues nem apagues as mensagens: os ficheiros desaparecem para sempre.",
            listOf(
                "📌 Este canal é um DISCO de armazenamento (Teldra / TeleDrive).",
                "Cada mensagem com ficheiro é um ficheiro guardado no disco.",
                "",
                "⚠️ NÃO APAGUES este canal nem as mensagens dele: os ficheiros perdem-se para sempre.",
                "Para gerir o disco usa o Teldra ou o TeleDrive.",
            ),
        ),
        "en" to Texts(
            " (DO NOT DELETE IN TELEGRAM)",
            "⚠️ This channel is a drive (Teldra/TeleDrive). Do not delete it or its messages: the files would be lost forever.",
            listOf(
                "📌 This channel is a storage DRIVE (Teldra / TeleDrive).",
                "Each message with a file is a file stored on the drive.",
                "",
                "⚠️ DO NOT DELETE this channel or its messages: the files would be lost forever.",
                "To manage the drive, use Teldra or TeleDrive.",
            ),
        ),
        "zh" to Texts(
            "（请勿在 Telegram 中删除）",
            "⚠️ 此频道是一个磁盘（Teldra/TeleDrive）。请勿删除它或其中的消息：文件将永久丢失。",
            listOf(
                "📌 此频道是一个存储磁盘（Teldra / TeleDrive）。",
                "每条带文件的消息就是磁盘中保存的一个文件。",
                "",
                "⚠️ 请勿删除此频道或其中的消息：文件将永久丢失。",
                "请使用 Teldra 或 TeleDrive 管理此磁盘。",
            ),
        ),
        "pt-BR" to Texts(
            " (NÃO APAGUE NO TELEGRAM)",
            "⚠️ Este canal é um disco (Teldra/TeleDrive). Não apague o canal nem as mensagens: os arquivos somem para sempre.",
            listOf(
                "📌 Este canal é um DISCO de armazenamento (Teldra / TeleDrive).",
                "Cada mensagem com arquivo é um arquivo salvo no disco.",
                "",
                "⚠️ NÃO APAGUE este canal nem as mensagens dele: os arquivos se perdem para sempre.",
                "Para gerenciar o disco, use o Teldra ou o TeleDrive.",
            ),
        ),
        "es" to Texts(
            " (NO BORRAR EN TELEGRAM)",
            "⚠️ Este canal es un disco (Teldra/TeleDrive). No lo borres ni borres sus mensajes: los archivos se perderían para siempre.",
            listOf(
                "📌 Este canal es un DISCO de almacenamiento (Teldra / TeleDrive).",
                "Cada mensaje con un archivo es un archivo guardado en el disco.",
                "",
                "⚠️ NO BORRES este canal ni sus mensajes: los archivos se perderían para siempre.",
                "Para gestionar el disco, usa Teldra o TeleDrive.",
            ),
        ),
        "it" to Texts(
            " (NON ELIMINARE SU TELEGRAM)",
            "⚠️ Questo canale è un disco (Teldra/TeleDrive). Non eliminarlo e non eliminarne i messaggi: i file andrebbero persi per sempre.",
            listOf(
                "📌 Questo canale è un DISCO di archiviazione (Teldra / TeleDrive).",
                "Ogni messaggio con un file è un file salvato sul disco.",
                "",
                "⚠️ NON ELIMINARE questo canale né i suoi messaggi: i file andrebbero persi per sempre.",
                "Per gestire il disco, usa Teldra o TeleDrive.",
            ),
        ),
        "id" to Texts(
            " (JANGAN HAPUS DI TELEGRAM)",
            "⚠️ Kanal ini adalah disk (Teldra/TeleDrive). Jangan hapus kanal ini atau pesannya: file akan hilang selamanya.",
            listOf(
                "📌 Kanal ini adalah DISK penyimpanan (Teldra / TeleDrive).",
                "Setiap pesan berisi file adalah file yang disimpan di disk.",
                "",
                "⚠️ JANGAN HAPUS kanal ini atau pesan-pesannya: file akan hilang selamanya.",
                "Untuk mengelola disk, gunakan Teldra atau TeleDrive.",
            ),
        ),
        "ru" to Texts(
            " (НЕ УДАЛЯТЬ В TELEGRAM)",
            "⚠️ Этот канал — диск (Teldra/TeleDrive). Не удаляйте его и его сообщения: файлы будут потеряны навсегда.",
            listOf(
                "📌 Этот канал — ДИСК для хранения файлов (Teldra / TeleDrive).",
                "Каждое сообщение с файлом — это файл, сохранённый на диске.",
                "",
                "⚠️ НЕ УДАЛЯЙТЕ этот канал и его сообщения: файлы будут потеряны навсегда.",
                "Для управления диском используйте Teldra или TeleDrive.",
            ),
        ),
    )

    /** Língua dos avisos para um código de língua da app («pt-PT», «pt-BR», «zh-CN», «es»…): as 8 do Teldra, senão en. */
    fun languageOf(code: String): String {
        val c = code.lowercase().replace('_', '-')
        return when {
            c.startsWith("pt-br") -> "pt-BR"
            c.startsWith("pt") -> "pt"
            c.startsWith("zh") -> "zh"
            c.startsWith("in") -> "id" // Android antigo usa «in» para indonésio
            else -> c.take(2).takeIf { it in LANGUAGES } ?: "en"
        }
    }

    fun texts(language: String): Texts = LANGUAGES[language] ?: LANGUAGES.getValue("en")

    private val suffixes = LANGUAGES.values.map { it.suffix }

    /** Tira o fim de proteção (em qualquer língua) de um título do Telegram. */
    fun stripSuffix(title: String): String {
        val s = suffixes.firstOrNull { title.endsWith(it) } ?: suffixes.firstOrNull { title.endsWith(it.trim()) }
        val cut = when {
            s == null -> title
            title.endsWith(s) -> title.dropLast(s.length)
            else -> title.dropLast(s.trim().length)
        }
        return cut.trim()
    }

    /** Título com o fim na língua [language], sem passar dos 128 caracteres do Telegram. */
    fun protectedTitle(title: String, language: String): String {
        val suffix = texts(language).suffix
        return stripSuffix(title).take(TITLE_LIMIT - suffix.length).trimEnd() + suffix
    }

    /** Descrição com o aviso na língua [language] (tira o das outras), mantendo as marcas. */
    fun protectedDescription(about: String, language: String): String {
        val notice = texts(language).notice
        var base = about
        LANGUAGES.values.map { it.notice }.filter { it != notice }.forEach { base = base.replace(it, "") }
        base = base.replace(Regex("\n{2,}"), "\n").trim()
        if (!base.contains(notice)) base = if (base.isEmpty()) notice else "$base\n$notice"
        if (base.length <= DESCRIPTION_LIMIT) return base
        // Não cabe: ficam as marcas que já lá estavam e o aviso.
        val marks = Regex("#[a-z-]+").findAll(about).map { it.value }.distinct().joinToString("\n")
        return "$marks\n$notice".take(DESCRIPTION_LIMIT)
    }

    fun pinnedText(language: String): String = (texts(language).pinned + "" + PINNED_MARK).joinToString("\n")
}
