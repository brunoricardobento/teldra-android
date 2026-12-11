package com.drdisagree.teledrive.presentation.gallery

import org.jetbrains.compose.resources.StringResource
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.gallery_tab_photos
import com.drdisagree.teledrive.resources.gallery_tab_videos
import com.drdisagree.teledrive.resources.nav_music
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Teldra: a Galeria tem Fotos, Vídeos e Música (sai «Tudo» e sai «Álbuns», que misturava
 * música com vídeo; as pastas ficam em Ficheiros). Pedido do Bruno, 11/12.
 */
enum class GalleryTab(val labelRes: StringResource) {
    PHOTOS(Res.string.gallery_tab_photos),
    VIDEOS(Res.string.gallery_tab_videos),
    MUSIC(Res.string.nav_music)
}

/** Abrir a Galeria num separador (atalhos do Início). Lido uma vez pela Galeria. */
object GalleryTabRequest {
    val pending = MutableStateFlow<GalleryTab?>(null)
    fun request(tab: GalleryTab) { pending.value = tab }
    fun consume(): GalleryTab? = pending.value.also { pending.value = null }
}
