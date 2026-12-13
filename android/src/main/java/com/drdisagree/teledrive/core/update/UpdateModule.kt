package com.drdisagree.teledrive.core.update

import com.drdisagree.teledrive.BuildConfig
import org.koin.androidx.workmanager.dsl.workerOf
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module

val updateModule = module {
    single { UpdateChecker(BuildConfig.VERSION_NAME, installerAsset = ANDROID_INSTALLER) }
    workerOf(::UpdateCheckWorker)
}

/** Nome do APK público (assinado com a chave do Teldra) nas releases do repositório do Teldra. */
const val ANDROID_INSTALLER = "Teldra-Android.apk"
