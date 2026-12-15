package com.drdisagree.teledrive.core.update

/**
 * Teldra: instala a versão nova a partir da própria app, como o Teldra PC (src/atualizacoes.js):
 * descarrega o instalador dos anexos da release, confere o tamanho e o SHA-256 e abre o
 * instalador do sistema. Nunca instala sem o utilizador: [download] pode correr sozinho
 * («Descarregar atualizações automaticamente»), [openInstaller] só depois de «Atualizar agora».
 */
interface UpdateInstaller {
    /** Descarrega e verifica (ou reaproveita uma descarga já verificada). false = falhou. */
    suspend fun download(release: AppRelease, onProgress: (Float) -> Unit): Boolean

    /** A versão já está descarregada e verificada neste aparelho. */
    fun isReady(release: AppRelease): Boolean

    /** Abre o instalador do sistema com a descarga verificada. */
    suspend fun openInstaller(release: AppRelease): Boolean

    /** «Atualizar agora»: descarrega se preciso e abre o instalador. false = abrir a página. */
    suspend fun install(release: AppRelease, onProgress: (Float) -> Unit): Boolean =
        (isReady(release) || download(release, onProgress)) && openInstaller(release)
}
