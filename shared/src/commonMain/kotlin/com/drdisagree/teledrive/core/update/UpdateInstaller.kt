package com.drdisagree.teledrive.core.update

/**
 * Teldra: instala a versão nova a partir da própria app, como o Teldra PC (src/atualizacoes.js):
 * descarrega o instalador dos anexos da release, confere o tamanho e o SHA-256 e abre o
 * instalador do sistema. Devolve false quando não consegue (sem APK na release, falha na
 * descarga ou na verificação): quem chama abre então a página da release.
 */
interface UpdateInstaller {
    suspend fun install(release: AppRelease, onProgress: (Float) -> Unit): Boolean
}
