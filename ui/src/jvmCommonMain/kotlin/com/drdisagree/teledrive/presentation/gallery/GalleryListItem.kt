package com.drdisagree.teledrive.presentation.gallery

import com.drdisagree.teledrive.domain.model.DriveFile

sealed interface GalleryListItem {

    val key: String

    data class Media(val file: DriveFile, val scope: String) : GalleryListItem {
        override val key: String get() = "$scope:${file.id}"
    }

    /** [month] = cabeçalho de mês (fotos com os dedos juntos). */
    data class DayHeader(val dayStartMillis: Long, val scope: String, val month: Boolean = false) : GalleryListItem {
        override val key: String get() = "$scope:${if (month) "month" else "day"}-$dayStartMillis"
    }
}
