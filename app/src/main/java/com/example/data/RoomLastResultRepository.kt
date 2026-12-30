package com.example.data

import com.example.common.AppResult
import com.example.common.DispatcherProvider
import com.example.common.SwapMeError
import com.example.domain.model.LastResultItem
import com.example.domain.repository.LastResultRepository
import com.example.storage.LastResultDao
import com.example.storage.LastResultEntity
import com.example.storage.LocalFileStorage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Repositori satu slot untuk hasil face swap terakhir ("Terakhir Dikerjakan").
 * - File lama di penyimpanan internal hanya dihapus SETELAH hasil baru tersimpan.
 * - Tidak pernah menghapus file foto milik pengguna di luar direktori internal aplikasi.
 */
class RoomLastResultRepository(
    private val lastResultDao: LastResultDao,
    private val localFileStorage: LocalFileStorage,
    private val dispatchers: DispatcherProvider,
) : LastResultRepository {

    override fun observeLastResult(): Flow<LastResultItem?> =
        lastResultDao.observeLastResult().map { it?.toDomain() }

    override suspend fun saveLastResult(item: LastResultItem): AppResult<Unit> =
        withContext(dispatchers.io) {
            runCatching {
                val previous = lastResultDao.getLastResult()
                // Simpan metadata hasil baru terlebih dahulu agar hasil lama tidak hilang jika gagal
                lastResultDao.upsert(LastResultEntity.fromDomain(item))

                if (previous != null) {
                    val newPaths = setOfNotNull(
                        item.beforeImagePath,
                        item.afterImagePath,
                        item.rawSwapPath,
                    )
                    listOfNotNull(
                        previous.beforeImagePath,
                        previous.afterImagePath,
                        previous.rawSwapPath,
                    ).filter { it !in newPaths }
                        .forEach { oldPath -> localFileStorage.deleteFileIfExists(oldPath) }
                }
            }.fold(
                onSuccess = { AppResult.Success(Unit) },
                onFailure = { AppResult.Failure(SwapMeError.StorageFailed(detail = it.message ?: "Gagal menyimpan hasil terakhir", cause = it)) },
            )
        }

    override suspend fun deleteLastResult(): AppResult<Unit> =
        withContext(dispatchers.io) {
            runCatching {
                val current = lastResultDao.getLastResult()
                lastResultDao.clear()
                if (current != null) {
                    localFileStorage.deleteFileIfExists(current.beforeImagePath)
                    localFileStorage.deleteFileIfExists(current.afterImagePath)
                    current.rawSwapPath?.let { localFileStorage.deleteFileIfExists(it) }
                }
            }.fold(
                onSuccess = { AppResult.Success(Unit) },
                onFailure = { AppResult.Failure(SwapMeError.StorageFailed(detail = it.message ?: "Gagal menghapus hasil terakhir", cause = it)) },
            )
        }
}
