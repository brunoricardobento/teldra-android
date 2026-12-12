package com.drdisagree.teledrive.core.music

import com.drdisagree.teledrive.core.music.CastHandoff.Step
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Regra do Bruno: foto, vídeo, música e VLC passam de uns para os outros na TV em
 * qualquer ordem; quem chega desliga o anterior por completo. Todas as combinações.
 */
class CastHandoffTest {

    private val sdk = listOf(CastMode.PHOTO, CastMode.VIDEO, CastMode.MUSIC)

    @Test
    fun `free TV needs nothing`() {
        CastMode.entries.forEach { assertEquals(Step.NOTHING, CastHandoff.stepFor(null, it)) }
    }

    @Test
    fun `same mode replaces what is on the TV directly`() {
        CastMode.entries.forEach { assertEquals(Step.NOTHING, CastHandoff.stepFor(it, it)) }
    }

    @Test
    fun `photo and video stop the previous media on the same receiver`() {
        listOf(CastMode.PHOTO, CastMode.VIDEO).forEach { from ->
            sdk.filter { it != from }.forEach { to ->
                assertEquals("$from → $to", Step.STOP_MEDIA, CastHandoff.stepFor(from, to))
            }
        }
    }

    @Test
    fun `music releases the TV before a photo or a video`() {
        assertEquals(Step.RELEASE_MUSIC, CastHandoff.stepFor(CastMode.MUSIC, CastMode.PHOTO))
        assertEquals(Step.RELEASE_MUSIC, CastHandoff.stepFor(CastMode.MUSIC, CastMode.VIDEO))
    }

    @Test
    fun `anything to or from VLC disconnects and reconnects`() {
        sdk.forEach { other ->
            assertEquals("VLC → $other", Step.RECONNECT, CastHandoff.stepFor(CastMode.VLC, other))
            assertEquals("$other → VLC", Step.RECONNECT, CastHandoff.stepFor(other, CastMode.VLC))
        }
    }

    @Test
    fun `every pair has a defined step`() {
        val all = listOf<CastMode?>(null) + CastMode.entries
        all.forEach { from -> CastMode.entries.forEach { to -> CastHandoff.stepFor(from, to) } }
    }
}
