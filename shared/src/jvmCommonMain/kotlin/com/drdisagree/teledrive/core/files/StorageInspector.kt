package com.drdisagree.teledrive.core.files

import java.io.File

class StorageInspector(
    private val storagePaths: AppStoragePaths
) {

    fun availableBytes(directory: File = storagePaths.filesDir): Long = runCatching {
        directory.usableSpace
    }.getOrDefault(0L)

    fun cacheSizeBytes(): Long = directorySize(storagePaths.cacheDir) +
            (storagePaths.externalCacheDir?.let(::directorySize) ?: 0L)

    /**
     * Espaço que os ficheiros ocupam MESMO no disco. O TDLib, ao ver um vídeo pelo meio, cria o
     * ficheiro logo com o tamanho total e só escreve os pedaços lidos (ficheiro esparso):
     * File.length() dava 4,1 GB onde o Android mostrava a app inteira com 1,09 GB (Bruno, 16/12).
     */
    fun directorySize(directory: File): Long {
        if (!directory.exists()) return 0L
        return directory.walkTopDown()
            .filter { it.isFile }
            .sumOf { diskBytes(it) }
    }

    private fun diskBytes(file: File): Long {
        val blocks = statBlocks ?: return file.length()
        return runCatching { blocks(file.path) }.getOrNull() ?: file.length()
    }

    private companion object {
        /** android.system.Os.stat(path).st_blocks × 512 (no Android); null no computador. */
        val statBlocks: ((String) -> Long)? = runCatching {
            val stat = Class.forName("android.system.Os").getMethod("stat", String::class.java)
            val field = Class.forName("android.system.StructStat").getField("st_blocks")
            val reader: (String) -> Long = { path -> field.getLong(stat.invoke(null, path)) * 512L }
            reader
        }.getOrNull()
    }
}
