package com.tommihirvonen.exifnotes.database

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.tommihirvonen.exifnotes.data.Database
import com.tommihirvonen.exifnotes.core.entities.AttachmentType
import com.tommihirvonen.exifnotes.core.entities.Filter
import com.tommihirvonen.exifnotes.data.constants.*
import com.tommihirvonen.exifnotes.data.integrity.ExifNotesIntegrityCheck
import com.tommihirvonen.exifnotes.data.repositories.FilterRepository
import com.tommihirvonen.exifnotes.data.repositories.LensRepository
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DatabaseMigrationTest {
    private lateinit var context: Context
    private var database: Database? = null

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.deleteDatabase("filmnotes.db")
    }

    @After
    fun tearDown() {
        database?.close()
        context.deleteDatabase("filmnotes.db")
    }

    @Test
    fun fresh_database_has_current_schema_and_passes_integrity_check() {
        val db = Database(context)
        database = db
        val sqlite = db.writableDatabase

        assertEquals(28, sqlite.version)
        for (table in listOf(TABLE_CAMERAS, TABLE_LENSES, TABLE_FILTERS, TABLE_ROLLS,
                TABLE_FRAMES, TABLE_FILM_STOCKS, TABLE_LABELS, TABLE_LINK_ROLL_LABEL)) {
            assertTrue("Missing table $table", sqlite.rawQuery(
                "select 1 from sqlite_master where type='table' and name=?", arrayOf(table)
            ).use { it.moveToFirst() })
        }
        assertTrue(ExifNotesIntegrityCheck(sqlite).runCheck())
        assertColumnExists(sqlite, TABLE_FILTERS, KEY_FILTER_TYPE)
        assertColumnExists(sqlite, TABLE_FILTERS, KEY_FILTER_FACTOR)
        assertColumnExists(sqlite, TABLE_LENSES, KEY_LENS_THREAD_SIZE)
        assertColumnExists(sqlite, TABLE_FILTERS, KEY_FILTER_THREAD_SIZE)
        assertColumnExists(sqlite, TABLE_FRAMES, KEY_TIME_ZONE_ID)
        assertColumnExists(sqlite, TABLE_FRAMES, KEY_UTC_OFFSET_SECONDS)
    }

    @Test
    fun fresh_database_populates_pre_added_film_stocks() {
        Database(context).use { helper ->
            val sqlite = helper.writableDatabase

            assertTrue(countRows(sqlite, TABLE_FILM_STOCKS) > 0)
            sqlite.rawQuery(
                "select $KEY_FILM_ISO, $KEY_FILM_IS_PREADDED from $TABLE_FILM_STOCKS " +
                        "where $KEY_FILM_MANUFACTURER_NAME=? and $KEY_FILM_STOCK_NAME=?",
                arrayOf("ADOX", "CMS 20 II")
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(20, cursor.getInt(0))
                assertEquals(1, cursor.getInt(1))
            }
        }
    }

    @Test
    fun film_stock_population_is_idempotent_and_keeps_existing_rows() {
        Database(context).use { helper ->
            val sqlite = helper.writableDatabase
            val seededCount = countRows(sqlite, TABLE_FILM_STOCKS)

            // Existing catalog entries must not be overwritten by later population runs.
            assertEquals(1, sqlite.update(
                TABLE_FILM_STOCKS,
                ContentValues().apply { put(KEY_FILM_ISO, 777) },
                "$KEY_FILM_MANUFACTURER_NAME=? and $KEY_FILM_STOCK_NAME=?",
                arrayOf("ADOX", "CMS 20 II")
            ))
            sqlite.insert(TABLE_FILM_STOCKS, null, ContentValues().apply {
                put(KEY_FILM_MANUFACTURER_NAME, "User Brand")
                put(KEY_FILM_STOCK_NAME, "Custom 100")
                put(KEY_FILM_ISO, 100)
                put(KEY_FILM_IS_PREADDED, false)
            })

            helper.populateFilmStocks(sqlite)
            helper.populateFilmStocks(sqlite)

            assertEquals(seededCount + 1, countRows(sqlite, TABLE_FILM_STOCKS))
            sqlite.rawQuery(
                "select $KEY_FILM_ISO from $TABLE_FILM_STOCKS " +
                        "where $KEY_FILM_MANUFACTURER_NAME=? and $KEY_FILM_STOCK_NAME=?",
                arrayOf("ADOX", "CMS 20 II")
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(777, cursor.getInt(0))
            }
            assertEquals(1, sqlite.rawQuery(
                "select 1 from $TABLE_FILM_STOCKS where $KEY_FILM_MANUFACTURER_NAME=? " +
                        "and $KEY_FILM_STOCK_NAME=? and $KEY_FILM_IS_PREADDED=0",
                arrayOf("User Brand", "Custom 100")
            ).use { if (it.moveToFirst()) 1 else 0 })
        }
    }

    @Test
    fun reopening_current_database_preserves_user_rows_without_reseeding_duplicates() {
        val seededCount = Database(context).use { helper ->
            val sqlite = helper.writableDatabase
            val count = countRows(sqlite, TABLE_FILM_STOCKS)
            sqlite.insert(TABLE_FILM_STOCKS, null, ContentValues().apply {
                put(KEY_FILM_MANUFACTURER_NAME, "User Brand")
                put(KEY_FILM_STOCK_NAME, "Custom 100")
                put(KEY_FILM_ISO, 100)
                put(KEY_FILM_IS_PREADDED, false)
            })
            count
        }

        Database(context).use { reopenedHelper ->
            val reopened = reopenedHelper.writableDatabase
            assertEquals(seededCount + 1, countRows(reopened, TABLE_FILM_STOCKS))
            assertEquals(1, reopened.rawQuery(
                "select 1 from $TABLE_FILM_STOCKS where $KEY_FILM_MANUFACTURER_NAME=? " +
                        "and $KEY_FILM_STOCK_NAME=? and $KEY_FILM_IS_PREADDED=0",
                arrayOf("User Brand", "Custom 100")
            ).use { if (it.moveToFirst()) 1 else 0 })
            assertTrue(reopened.rawQuery(
                "select 1 from $TABLE_FILM_STOCKS where $KEY_FILM_MANUFACTURER_NAME=? " +
                        "and $KEY_FILM_STOCK_NAME=?",
                arrayOf("ADOX", "CMS 20 II")
            ).use { it.moveToFirst() })
        }
    }

    @Test
    fun upgrade_from_25_runs_all_pending_migrations_and_preserves_rows() {
        createVersion25StartingDatabase()
        Database(context, 26).use { helper ->
            val version26 = helper.writableDatabase
            assertEquals(26, version26.version)
            version26.rawQuery("select $KEY_FILTER_MAKE, $KEY_FILTER_MODEL, $KEY_FILTER_TYPE, $KEY_FILTER_FACTOR from $TABLE_FILTERS where $KEY_FILTER_ID=7", null).use {
                assertTrue(it.moveToFirst())
                assertEquals("Hoya", it.getString(0))
                assertEquals("ND", it.getString(1))
                assertEquals(0, it.getInt(2))
                assertEquals("1.0", it.getString(3))
            }
            assertColumnDoesNotExist(version26, TABLE_FRAMES, KEY_TIME_ZONE_ID)
            assertColumnDoesNotExist(version26, TABLE_FRAMES, KEY_UTC_OFFSET_SECONDS)
        }

        val sqlite = upgradedDatabase()
        assertEquals(28, sqlite.version)
        assertTrue(ExifNotesIntegrityCheck(sqlite).runCheck())
        sqlite.rawQuery("select $KEY_FILTER_MAKE, $KEY_FILTER_MODEL, $KEY_FILTER_TYPE, $KEY_FILTER_FACTOR from $TABLE_FILTERS where $KEY_FILTER_ID=7", null).use {
            assertTrue(it.moveToFirst())
            assertEquals("Hoya", it.getString(0))
            assertEquals("ND", it.getString(1))
            assertEquals(0, it.getInt(2))
            assertEquals("1.0", it.getString(3))
        }
        sqlite.rawQuery("select $KEY_ROLL_ID, $KEY_COUNT, $KEY_FRAME_ID, $KEY_DATE, $KEY_TIME_ZONE_ID, $KEY_UTC_OFFSET_SECONDS from $TABLE_FRAMES where $KEY_FRAME_ID=9", null).use {
            assertTrue(it.moveToFirst())
            assertEquals(3L, it.getLong(0))
            assertEquals(1, it.getInt(1))
            assertEquals(9L, it.getLong(2))
            assertEquals("2024-06-01T10:20:30", it.getString(3))
            assertTrue(it.isNull(4))
            assertTrue(it.isNull(5))
        }

        assertEquals(1, sqlite.update(TABLE_FRAMES, ContentValues().apply {
            put(KEY_TIME_ZONE_ID, "Europe/Helsinki")
            put(KEY_UTC_OFFSET_SECONDS, 10800)
        }, "$KEY_FRAME_ID=?", arrayOf("9")))
        sqlite.rawQuery("select $KEY_TIME_ZONE_ID, $KEY_UTC_OFFSET_SECONDS from $TABLE_FRAMES where $KEY_FRAME_ID=9", null).use {
            assertTrue(it.moveToFirst())
            assertEquals("Europe/Helsinki", it.getString(0))
            assertEquals(10800, it.getInt(1))
        }
    }

    @Test
    fun upgrade_directly_from_25_to_28_preserves_rows_and_applies_all_migrations() {
        createVersion25StartingDatabase()

        val sqlite = upgradedDatabase()
        assertEquals(28, sqlite.version)
        assertTrue(ExifNotesIntegrityCheck(sqlite).runCheck())

        assertColumnExists(sqlite, TABLE_FILTERS, KEY_FILTER_TYPE)
        assertColumnExists(sqlite, TABLE_FILTERS, KEY_FILTER_FACTOR)
        sqlite.rawQuery("select $KEY_FILTER_MAKE, $KEY_FILTER_MODEL, $KEY_FILTER_TYPE, $KEY_FILTER_FACTOR from $TABLE_FILTERS where $KEY_FILTER_ID=7", null).use {
            assertTrue(it.moveToFirst())
            assertEquals("Hoya", it.getString(0))
            assertEquals("ND", it.getString(1))
            assertEquals(0, it.getInt(2))
            assertEquals("1.0", it.getString(3))
        }

        assertColumnExists(sqlite, TABLE_FRAMES, KEY_TIME_ZONE_ID)
        assertColumnExists(sqlite, TABLE_FRAMES, KEY_UTC_OFFSET_SECONDS)
        sqlite.rawQuery("select $KEY_ROLL_ID, $KEY_COUNT, $KEY_FRAME_ID, $KEY_DATE, $KEY_TIME_ZONE_ID, $KEY_UTC_OFFSET_SECONDS from $TABLE_FRAMES where $KEY_FRAME_ID=9", null).use {
            assertTrue(it.moveToFirst())
            assertEquals(3L, it.getLong(0))
            assertEquals(1, it.getInt(1))
            assertEquals(9L, it.getLong(2))
            assertEquals("2024-06-01T10:20:30", it.getString(3))
            assertTrue(it.isNull(4))
            assertTrue(it.isNull(5))
        }
    }

    @Test
    fun upgrade_from_27_preserves_lens_filter_links_and_leaves_thread_sizes_unset() {
        createVersion25StartingDatabase()
        Database(context, 27).use { helper ->
            val sqlite = helper.writableDatabase
            assertColumnDoesNotExist(sqlite, TABLE_LENSES, KEY_LENS_THREAD_SIZE)
            assertColumnDoesNotExist(sqlite, TABLE_FILTERS, KEY_FILTER_THREAD_SIZE)
            val lensId = sqlite.insertOrThrow(TABLE_LENSES, null, ContentValues().apply {
                put(KEY_LENS_MAKE, "Nikon")
                put(KEY_LENS_MODEL, "Prime")
                put(KEY_LENS_APERTURE_INCREMENTS, 0)
            })
            sqlite.insertOrThrow(TABLE_LINK_LENS_FILTER, null, ContentValues().apply {
                put(KEY_LENS_ID, lensId)
                put(KEY_FILTER_ID, 7L)
            })
        }

        Database(context).use { helper ->
            val lenses = LensRepository(helper)
            val filters = FilterRepository(helper)
            val lens = lenses.lenses.single()
            val filter = filters.filters.single()
            assertNull(lens.threadSize)
            assertNull(filter.threadSize)
            assertEquals(setOf(filter.id), lens.filterIds)
            assertEquals(setOf(lens.id), filter.lensIds)

            val updatedLens = lens.copy(threadSize = 40.5)
            val updatedFilter = filter.copy(threadSize = 52.0)
            lenses.updateLens(updatedLens)
            filters.updateFilter(updatedFilter)
            assertEquals(updatedLens, lenses.getLens(lens.id))
            assertEquals(updatedFilter, filters.getFilter(filter.id))
        }
    }

    @Test
    fun unsupported_database_version_throws_descriptive_error() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            Database(context, 24)
        }
        assertEquals("Historical database creation is supported from version 25 to 28", error.message)
    }

    @Test
    fun filter_repository_round_trips_type_and_factor() {
        val helper = Database(context)
        database = helper
        helper.writableDatabase
        val repository = FilterRepository(helper)

        val added = repository.addFilter(Filter(make = "Nikon", model = "TC-20E", type = AttachmentType.Teleconverter, factor = 2.0))
        assertTrue(added.id > 0)
        assertEquals(added, repository.getFilter(added.id))

        val updated = added.copy(type = AttachmentType.FocalReducer, factor = 0.71)
        assertEquals(1, repository.updateFilter(updated))
        assertEquals(updated, repository.getFilter(added.id))
        assertEquals(listOf(updated), repository.filters)
    }

    private fun upgradedDatabase(): SQLiteDatabase {
        val helper = Database(context)
        database = helper
        return helper.writableDatabase
    }

    private fun createVersion25StartingDatabase() {
        Database(context, 25).use { helper ->
            val sqlite = helper.writableDatabase
            sqlite.insert(TABLE_FILTERS, null, ContentValues().apply {
                put(KEY_FILTER_ID, 7L)
                put(KEY_FILTER_MAKE, "Hoya")
                put(KEY_FILTER_MODEL, "ND")
            })
            val rollId = sqlite.insert(TABLE_ROLLS, null, ContentValues().apply {
                put(KEY_ROLL_ID, 3L)
                put(KEY_ROLLNAME, "Fixture roll")
                put(KEY_ROLL_DATE, "2024-06-01T10:20:30")
            })
            sqlite.insert(TABLE_FRAMES, null, ContentValues().apply {
                put(KEY_FRAME_ID, 9L)
                put(KEY_ROLL_ID, rollId)
                put(KEY_COUNT, 1)
                put(KEY_DATE, "2024-06-01T10:20:30")
            })
        }
    }

    private fun assertColumnExists(sqlite: SQLiteDatabase, table: String, column: String) {
        sqlite.rawQuery("pragma table_info($table)", null).use { cursor ->
            val nameColumn = cursor.getColumnIndexOrThrow("name")
            while (cursor.moveToNext()) if (cursor.getString(nameColumn) == column) return
        }
        fail("Missing column $table.$column")
    }

    private fun countRows(sqlite: SQLiteDatabase, table: String): Int =
        sqlite.rawQuery("select count(*) from $table", null).use {
            assertTrue(it.moveToFirst())
            it.getInt(0)
        }

    private fun assertColumnDoesNotExist(sqlite: SQLiteDatabase, table: String, column: String) {
        sqlite.rawQuery("pragma table_info($table)", null).use { cursor ->
            val nameColumn = cursor.getColumnIndexOrThrow("name")
            while (cursor.moveToNext()) assertNotEquals(column, cursor.getString(nameColumn))
        }
    }
}
