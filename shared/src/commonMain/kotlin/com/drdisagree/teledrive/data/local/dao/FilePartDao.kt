package com.drdisagree.teledrive.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.drdisagree.teledrive.data.local.entity.FilePartEntity

@Dao
interface FilePartDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(part: FilePartEntity)

    @Query("SELECT * FROM file_parts WHERE fileId = :fileId ORDER BY partIndex ASC")
    suspend fun partsOf(fileId: String): List<FilePartEntity>

    @Query("SELECT * FROM file_parts WHERE fileId IN (:fileIds)")
    suspend fun partsOfAll(fileIds: List<String>): List<FilePartEntity>

    /**
     * Teldra: ficheiros divididos já enviados a que faltam partes no Telegram (envio
     * interrompido noutro aparelho). Igual ao PC (3e258a9): «⚠ N/Mp».
     */
    @Query(
        "SELECT f.id AS fileId, f.partCount AS total, COUNT(p.partIndex) AS storedParts FROM files f " +
            "LEFT JOIN file_parts p ON p.fileId = f.id AND p.messageId IS NOT NULL " +
            "WHERE f.partCount > 1 AND f.backupState = 'BACKED_UP' " +
            "GROUP BY f.id HAVING COUNT(p.partIndex) < f.partCount"
    )
    fun observeIncomplete(): kotlinx.coroutines.flow.Flow<List<IncompleteParts>>

    @Query("SELECT COUNT(*) FROM file_parts WHERE fileId = :fileId")
    suspend fun countOf(fileId: String): Int

    @Query("DELETE FROM file_parts WHERE fileId IN (:fileIds)")
    suspend fun deleteFor(fileIds: List<String>)

    @Query("SELECT * FROM file_parts WHERE remoteUniqueId = :uniqueId LIMIT 1")
    suspend fun byRemoteUniqueId(uniqueId: String): FilePartEntity?
}

/** Um ficheiro dividido com [stored] de [total] partes no Telegram. */
data class IncompleteParts(val fileId: String, val total: Int, val storedParts: Int)
