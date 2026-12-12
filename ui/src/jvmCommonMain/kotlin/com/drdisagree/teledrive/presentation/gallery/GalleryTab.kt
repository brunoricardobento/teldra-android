package com.drdisagree.teledrive.presentation.gallery

import org.jetbrains.compose.resources.StringResource
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.gallery_tab_photos
import com.drdisagree.teledrive.resources.gallery_tab_videos
import com.drdisagree.teledrive.resources.nav_music
import com.drdisagree.teledrive.resources.teldra_type_documents
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Teldra: a Galeria tem Fotos, Vídeos, Música e Documentos (sai «Tudo» e sai «Álbuns», que misturava
 * música com vídeo; as pastas ficam em Ficheiros). Pedido do Bruno, 11/12.
 */
enum class GalleryTab(val labelRes: StringResource) {
    PHOTOS(Res.string.gallery_tab_photos),
    VIDEOS(Res.string.gallery_tab_videos),
    MUSIC(Res.string.nav_music),
    DOCUMENTS(Res.string.teldra_type_documents)
}

/** Abrir a Galeria num separador (atalhos do Início). Lido uma vez pela Galeria. */
object GalleryTabRequest {
    val pending = MutableStateFlow<GalleryTab?>(null)
    fun request(tab: GalleryTab) { pending.value = tab }
    fun consume(): GalleryTab? = pending.value.also { pending.value = null }
}

/**
 * Modo «Por pastas» (pedido do Bruno, 12/12): o ícone 📁 no topo de cada separador troca
 * entre «Tudo» e as pastas, só com o tipo do separador (as pastas sem nada desse tipo, nem
 * lá dentro, não aparecem, como no «Guardar como» do Word). Cada separador lembra a
 * escolha e a pasta aberta enquanto a app está aberta.
 */
object GalleryFolderMode {
    val enabled = MutableStateFlow<Map<GalleryTab, Boolean>>(emptyMap())
    /** Pasta aberta por separador (null = raiz). */
    val folder = MutableStateFlow<Map<GalleryTab, String?>>(emptyMap())
    /** Pasta aberta na Música (caminho «/Música/Álbum», "" = raiz). */
    val musicPath = MutableStateFlow("")

    fun isOn(tab: GalleryTab): Boolean = enabled.value[tab] == true
    fun toggle(tab: GalleryTab) { enabled.value = enabled.value + (tab to !isOn(tab)) }
    fun open(tab: GalleryTab, folderId: String?) { folder.value = folder.value + (tab to folderId) }
}

/** Uma subpasta no modo «Por pastas», com quantos ficheiros do tipo tem (contando as de dentro). */
data class TypedFolder(val id: String, val name: String, val count: Int)

/** O que o modo «Por pastas» mostra em cima: caminho e subpastas da pasta aberta. */
data class FolderBrowse(
    val path: List<Pair<String?, String>>,
    val subfolders: List<TypedFolder>,
)
