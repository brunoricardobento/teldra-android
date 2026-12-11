package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class ActiveChannel(
    private val settingsRepository: SettingsRepository
) {

    suspend fun id(): Long? = settingsRepository.preferences.first().storageChatId

    /**
     * Teldra: os discos Telegram cujo conteúdo aparece junto (Galeria, Música, Procurar):
     * o disco principal se estiver ligado, mais os outros ligados ao mesmo tempo.
     */
    fun observeShown(): Flow<List<Long>> = settingsRepository.preferences
        .map { prefs ->
            buildList {
                val main = prefs.storageChatId
                if (prefs.diskTelegramActive && main != null) add(main)
                prefs.extraActiveChats.filter { it != main }.sorted().forEach(::add)
            }
        }
        .distinctUntilChanged()

    fun observe(): Flow<Long?> = settingsRepository.preferences
        .map { it.storageChatId }
        .distinctUntilChanged()
}
