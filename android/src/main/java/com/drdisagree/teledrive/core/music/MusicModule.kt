package com.drdisagree.teledrive.core.music

import androidx.media3.common.util.UnstableApi
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

@UnstableApi
val musicModule = module {
    single { MusicStore(androidContext()) }
    single { com.drdisagree.teledrive.core.gdrive.GDriveAuth(androidContext()) }
    single { com.drdisagree.teledrive.core.gdrive.GDriveApi(get()) }
    single { MusicDataSourceFactory(get(), get(), get(), get()) }
    single { MusicController(androidContext(), get(), get()) }
    single { LyricsLoader(get(), get()) }
    single { CastStreamServer(get(), get(), androidContext()) }
    single { com.drdisagree.teledrive.core.video.SidecarSubtitles(get()) }
    single { MusicLibraryRepository(get(), get(), get(), get(), androidContext()) }
}
