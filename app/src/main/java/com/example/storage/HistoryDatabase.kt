package com.example.storage

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.LastResultItem
import com.example.domain.model.OutputFormat
import kotlinx.coroutines.flow.Flow

const val LAST_RESULT_SLOT_ID = 1

@Entity(tableName = "last_result")
data class LastResultEntity(
    @PrimaryKey val slot: Int = LAST_RESULT_SLOT_ID,
    val id: String,
    val beforeImagePath: String,
    val afterImagePath: String,
    val rawSwapPath: String? = null,
    val outputWidth: Int,
    val outputHeight: Int,
    val outputFormat: String,
    val executionProvider: String,
    val usedCpuFallback: Boolean,
    val createdAtEpochMs: Long,
) {
    fun toDomain(): LastResultItem = LastResultItem(
        id = id,
        beforeImagePath = beforeImagePath,
        afterImagePath = afterImagePath,
        rawSwapPath = rawSwapPath,
        outputWidth = outputWidth,
        outputHeight = outputHeight,
        outputFormat = runCatching { OutputFormat.valueOf(outputFormat) }.getOrDefault(OutputFormat.JPEG),
        executionProvider = runCatching { ExecutionProvider.valueOf(executionProvider) }
            .getOrDefault(ExecutionProvider.CPU_XNNPACK),
        usedCpuFallback = usedCpuFallback,
        createdAtEpochMs = createdAtEpochMs,
    )

    companion object {
        fun fromDomain(item: LastResultItem): LastResultEntity = LastResultEntity(
            slot = LAST_RESULT_SLOT_ID,
            id = item.id,
            beforeImagePath = item.beforeImagePath,
            afterImagePath = item.afterImagePath,
            rawSwapPath = item.rawSwapPath,
            outputWidth = item.outputWidth,
            outputHeight = item.outputHeight,
            outputFormat = item.outputFormat.name,
            executionProvider = item.executionProvider.name,
            usedCpuFallback = item.usedCpuFallback,
            createdAtEpochMs = item.createdAtEpochMs,
        )
    }
}

@Dao
interface LastResultDao {
    @Query("SELECT * FROM last_result WHERE slot = $LAST_RESULT_SLOT_ID LIMIT 1")
    fun observeLastResult(): Flow<LastResultEntity?>

    @Query("SELECT * FROM last_result WHERE slot = $LAST_RESULT_SLOT_ID LIMIT 1")
    suspend fun getLastResult(): LastResultEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LastResultEntity)

    @Query("DELETE FROM last_result WHERE slot = $LAST_RESULT_SLOT_ID")
    suspend fun clear()
}

@Database(entities = [LastResultEntity::class], version = 2, exportSchema = false)
abstract class HistoryDatabase : RoomDatabase() {
    abstract fun lastResultDao(): LastResultDao

    companion object {
        /**
         * Migrasi aman v1 -> v2:
         * - Membuat tabel `last_result` satu slot.
         * - Memindahkan entri paling baru dari `swap_history` jika tersedia.
         * - Menghapus tabel lama `swap_history` tanpa destructive migration.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `last_result` (
                        `slot` INTEGER NOT NULL,
                        `id` TEXT NOT NULL,
                        `beforeImagePath` TEXT NOT NULL,
                        `afterImagePath` TEXT NOT NULL,
                        `rawSwapPath` TEXT,
                        `outputWidth` INTEGER NOT NULL,
                        `outputHeight` INTEGER NOT NULL,
                        `outputFormat` TEXT NOT NULL,
                        `executionProvider` TEXT NOT NULL,
                        `usedCpuFallback` INTEGER NOT NULL,
                        `createdAtEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`slot`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    INSERT OR REPLACE INTO `last_result` (
                        `slot`, `id`, `beforeImagePath`, `afterImagePath`, `rawSwapPath`,
                        `outputWidth`, `outputHeight`, `outputFormat`, `executionProvider`,
                        `usedCpuFallback`, `createdAtEpochMs`
                    )
                    SELECT
                        $LAST_RESULT_SLOT_ID, `id`, `beforeImagePath`, `afterImagePath`, NULL,
                        `outputWidth`, `outputHeight`, `outputFormat`, `executionProvider`,
                        `usedCpuFallback`, `createdAtEpochMs`
                    FROM `swap_history`
                    ORDER BY `createdAtEpochMs` DESC
                    LIMIT 1
                    """.trimIndent(),
                )
                db.execSQL("DROP TABLE IF EXISTS `swap_history`")
            }
        }
    }
}
