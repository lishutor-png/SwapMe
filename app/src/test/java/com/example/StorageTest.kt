package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.common.DispatcherProvider
import com.example.data.RoomLastResultRepository
import com.example.domain.model.ExecutionProvider
import com.example.domain.model.LastResultItem
import com.example.domain.model.OutputFormat
import com.example.imageprocessing.TempFileManager
import com.example.storage.HistoryDatabase
import com.example.storage.LAST_RESULT_SLOT_ID
import com.example.storage.LocalFileStorage
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StorageTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var db: HistoryDatabase
    private lateinit var resultsDir: File
    private lateinit var repository: RoomLastResultRepository

    private val testDispatchers = object : DispatcherProvider {
        override val main: CoroutineDispatcher = Dispatchers.Unconfined
        override val io: CoroutineDispatcher = Dispatchers.Unconfined
        override val default: CoroutineDispatcher = Dispatchers.Unconfined
    }

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, HistoryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        resultsDir = tempFolder.newFolder("results")
        val storage = LocalFileStorage(resultsDir)
        repository = RoomLastResultRepository(db.lastResultDao(), storage, testDispatchers)
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun lastResultRepository_saveReplaceAndDelete_managesInternalFilesOnly() = runTest {
        val before1 = File(resultsDir, "before_1.jpg").apply { writeText("b1") }
        val after1 = File(resultsDir, "after_1.jpg").apply { writeText("a1") }
        val raw1 = File(resultsDir, "raw_1.png").apply { writeText("r1") }
        val externalUserPhoto = tempFolder.newFile("user_original.jpg").apply { writeText("keep-me") }

        val firstItem = LastResultItem(
            id = "res-1",
            beforeImagePath = before1.absolutePath,
            afterImagePath = after1.absolutePath,
            rawSwapPath = raw1.absolutePath,
            outputWidth = 1080,
            outputHeight = 1440,
            outputFormat = OutputFormat.JPEG,
            executionProvider = ExecutionProvider.CPU_XNNPACK,
            usedCpuFallback = false,
            createdAtEpochMs = 1700000000L,
        )

        repository.saveLastResult(firstItem)
        val savedFirst = repository.observeLastResult().first()
        assertNotNull(savedFirst)
        assertEquals("res-1", savedFirst?.id)

        // Simpan hasil kedua -> mengganti slot tunggal & menghapus file internal lama
        val before2 = File(resultsDir, "before_2.jpg").apply { writeText("b2") }
        val after2 = File(resultsDir, "after_2.jpg").apply { writeText("a2") }
        val secondItem = LastResultItem(
            id = "res-2",
            beforeImagePath = before2.absolutePath,
            afterImagePath = after2.absolutePath,
            rawSwapPath = null,
            outputWidth = 1200,
            outputHeight = 1600,
            outputFormat = OutputFormat.PNG,
            executionProvider = ExecutionProvider.CPU_XNNPACK,
            usedCpuFallback = false,
            createdAtEpochMs = 1700001000L,
        )
        repository.saveLastResult(secondItem)
        val savedSecond = repository.observeLastResult().first()
        assertEquals("res-2", savedSecond?.id)
        assertFalse(before1.exists())
        assertFalse(after1.exists())
        assertFalse(raw1.exists())
        assertTrue(before2.exists())
        assertTrue(after2.exists())

        // Hapus hasil terakhir -> hanya menghapus file internal, file eksternal tetap aman
        repository.saveLastResult(
            secondItem.copy(beforeImagePath = externalUserPhoto.absolutePath),
        )
        repository.deleteLastResult()
        assertNull(repository.observeLastResult().first())
        assertFalse(after2.exists())
        assertTrue(externalUserPhoto.exists())
    }

    @Test
    fun historyDatabase_migration1To2_copiesNewestRowAndDropsOldTable() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()

        // Buat skema v1 lama `swap_history` berisi 2 baris
        val legacyDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        legacyDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `swap_history` (
                `id` TEXT NOT NULL,
                `beforeImagePath` TEXT NOT NULL,
                `afterImagePath` TEXT NOT NULL,
                `outputWidth` INTEGER NOT NULL,
                `outputHeight` INTEGER NOT NULL,
                `outputFormat` TEXT NOT NULL,
                `executionProvider` TEXT NOT NULL,
                `usedCpuFallback` INTEGER NOT NULL,
                `createdAtEpochMs` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
        )
        legacyDb.execSQL(
            "INSERT INTO swap_history VALUES ('old-1', '/data/b1.jpg', '/data/a1.jpg', 640, 480, 'JPEG', 'CPU_XNNPACK', 0, 1000)",
        )
        legacyDb.execSQL(
            "INSERT INTO swap_history VALUES ('new-2', '/data/b2.png', '/data/a2.png', 1024, 768, 'PNG', 'CPU_XNNPACK', 1, 2000)",
        )
        legacyDb.version = 1
        legacyDb.close()

        val migrated = Room.databaseBuilder(context, HistoryDatabase::class.java, dbName)
            .addMigrations(HistoryDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
        try {
            val entity = migrated.lastResultDao().getLastResult()
            assertNotNull(entity)
            assertEquals(LAST_RESULT_SLOT_ID, entity!!.slot)
            assertEquals("new-2", entity.id)
            assertEquals("/data/a2.png", entity.afterImagePath)
            assertEquals("PNG", entity.outputFormat)
            assertNull(entity.rawSwapPath)

            val cursor = migrated.openHelper.readableDatabase.query(
                "SELECT name FROM sqlite_master WHERE type='table' AND name='swap_history'",
            )
            val oldTableStillExists = cursor.use { it.moveToFirst() }
            assertFalse(oldTableStillExists)
        } finally {
            migrated.close()
            dbFile.delete()
        }
    }

    @Test
    fun tempFileManager_cleanupAll_freesAllBytes() {
        val dir = tempFolder.newFolder("swap_tmp")
        val manager = TempFileManager(dir)
        val file1 = manager.createTempFile("align", "png")
        val file2 = manager.createTempFile("swap", "tmp")
        file1.writeBytes(ByteArray(128))
        file2.writeBytes(ByteArray(256))

        assertEquals(384L, manager.currentTempUsageBytes())
        val freed = manager.cleanupAll()
        assertEquals(384L, freed)
        assertEquals(0L, manager.currentTempUsageBytes())
    }
}
