package com.drdisagree.teledrive.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultViewModeTest {

    @Test
    fun `files open as a list and the gallery as a grid`() {
        val defaults = UserPreferences()
        assertEquals(ViewMode.LIST, defaults.viewMode)
        assertEquals(ViewMode.GRID, defaults.galleryViewMode)
    }
}
