/*
 * Exif Notes
 * Copyright (C) 2024  Tommi Hirvonen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.tommihirvonen.exifnotes.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import android.widget.Toast
import com.tommihirvonen.exifnotes.core.entities.*
import com.tommihirvonen.exifnotes.data.constants.*
import com.tommihirvonen.exifnotes.data.integrity.ExifNotesIntegrityCheck
import com.tommihirvonen.exifnotes.data.repositories.FilmStockRepository
import com.tommihirvonen.exifnotes.database.R
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton
import androidx.core.database.sqlite.transaction

enum class DatabaseImportResult {
    SUCCESS,
    INVALID_BACKUP,
    NEWER_VERSION,
    INTEGRITY_CHECK_FAILED,
    FOREIGN_KEY_VIOLATIONS
}

sealed interface DatabaseImportPreparation {
    data class Rejected(val result: DatabaseImportResult) : DatabaseImportPreparation
}

/**
 * FilmDbHelper is the SQL database class that holds all the information
 * the user stores in the app. This class provides all necessary CRUD operations as well as
 * export and import functionality.
 */
@Singleton
// SQLiteOpenHelper implements AutoCloseable only starting at API 29.
class Database private constructor(
    private val context: Context,
    private val databaseVersion: Int,
    databaseName: String
) : SQLiteOpenHelper(context, databaseName, null, databaseVersion), Closeable {
    @Inject
    constructor(@ApplicationContext context: Context)
            : this(context, DATABASE_VERSION, DATABASE_NAME)

    /** Used by migration tests to create a starting schema through this database class. */
    internal constructor(context: Context, databaseVersion: Int)
            : this(context, databaseVersion, DATABASE_NAME) {
        require(databaseVersion in BASE_SCHEMA_VERSION..DATABASE_VERSION) {
            "Historical database creation is supported from version $BASE_SCHEMA_VERSION to $DATABASE_VERSION"
        }
    }

    companion object {
        private const val DATABASE_NAME = "filmnotes.db"
        // Version represented by the frozen CREATE_* schema; onCreate replays later migrations.
        private const val BASE_SCHEMA_VERSION = 25
        private const val DATABASE_VERSION = 28
        private const val IMPORT_FILE_PREFIX = "filmnotes-import-"
        private val cleanedImportDirectories = mutableSetOf<File>()
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        // The only time foreign key constraints are enforced, is when something is written
        // to the database. Only enable foreign keys, if the database may be written to.
        if (!db.isReadOnly) {
            db.execSQL("PRAGMA foreign_keys=ON;")
        }
    }

    override fun onCreate(database: SQLiteDatabase) {
        // Enable foreign key support, since we aren't overriding onConfigure() (added in API 16).
        database.execSQL("PRAGMA foreign_keys=ON;")
        database.execSQL(CREATE_FILM_STOCKS_TABLE)
        database.execSQL(CREATE_LENS_TABLE)
        database.execSQL(CREATE_CAMERA_TABLE)
        database.execSQL(CREATE_FILTER_TABLE)
        database.execSQL(CREATE_ROLL_TABLE)
        database.execSQL(CREATE_FRAME_TABLE)
        database.execSQL(CREATE_LINK_CAMERA_LENS_TABLE)
        database.execSQL(CREATE_LINK_LENS_FILTER_TABLE)
        database.execSQL(CREATE_LINK_FRAME_FILTER_TABLE)
        database.execSQL(CREATE_LABEL_TABLE)
        database.execSQL(CREATE_ROLL_LABEL_LINK_TABLE)
        if (databaseVersion > BASE_SCHEMA_VERSION) {
            onUpgrade(database, BASE_SCHEMA_VERSION, databaseVersion)
        }
        populateFilmStocks(database)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Run all the required upgrade scripts consecutively.
        // New migration blocks must check both oldVersion and newVersion so intermediate
        // target versions can be opened without applying later migrations.
        if (oldVersion < 14) {
            //TABLE_FRAMES
            db.execSQL(ALTER_TABLE_FRAMES_1)
            db.execSQL(ALTER_TABLE_FRAMES_2)
            db.execSQL(ALTER_TABLE_FRAMES_3)
            db.execSQL(ALTER_TABLE_FRAMES_4)
            db.execSQL(ALTER_TABLE_FRAMES_5)
            db.execSQL(ALTER_TABLE_FRAMES_6)
            db.execSQL(ALTER_TABLE_FRAMES_7)
            db.execSQL(ALTER_TABLE_FRAMES_8)
            db.execSQL(ALTER_TABLE_FRAMES_9)
            //TABLE_LENSES
            db.execSQL(ALTER_TABLE_LENSES_1)
            db.execSQL(ALTER_TABLE_LENSES_2)
            db.execSQL(ALTER_TABLE_LENSES_3)
            db.execSQL(ALTER_TABLE_LENSES_4)
            db.execSQL(ALTER_TABLE_LENSES_5)
            db.execSQL(ALTER_TABLE_LENSES_6)
            //TABLE_CAMERAS
            db.execSQL(ALTER_TABLE_CAMERAS_1)
            db.execSQL(ALTER_TABLE_CAMERAS_2)
            db.execSQL(ALTER_TABLE_CAMERAS_3)
            db.execSQL(ALTER_TABLE_CAMERAS_4)
            //TABLE_ROLLS
            db.execSQL(ALTER_TABLE_ROLLS_1)
            db.execSQL(ALTER_TABLE_ROLLS_2)
            db.execSQL(ALTER_TABLE_ROLLS_3)
            //In an earlier version special chars were not allowed.
            //Instead quote marks were changed to 'q' when stored in the SQLite database.
            db.execSQL(REPLACE_QUOTE_CHARS)
            //TABLE_FILTERS
            db.execSQL(ON_UPGRADE_CREATE_FILTER_TABLE)
            //TABLE MOUNTABLES
            db.execSQL(ON_UPGRADE_CREATE_LINK_LENS_FILTER_TABLE)
        }
        if (oldVersion < 15) {
            db.execSQL(ALTER_TABLE_FRAMES_10)
        }
        if (oldVersion < 16) {
            db.execSQL(ALTER_TABLE_ROLLS_4)
        }
        if (oldVersion < 17) {
            db.execSQL(ALTER_TABLE_FRAMES_11)
        }
        if (oldVersion < 18) {
            db.execSQL(ALTER_TABLE_CAMERAS_5)
        }
        if (oldVersion < 19) {
            // Enable foreign key support, since we aren't overriding onConfigure() (added in API 16).
            db.execSQL("PRAGMA foreign_keys=ON;")
            // Alter statements
            db.transaction {
                // execSQL() does not support multiple SQL commands separated with a semi-colon.
                // Separate the upgrade commands into single SQL commands.
                execSQL(ROLLS_TABLE_REVISION_1)
                execSQL(ROLLS_TABLE_REVISION_2)
                execSQL(ROLLS_TABLE_REVISION_3)
                execSQL(ROLLS_TABLE_REVISION_4)
                execSQL(FRAMES_TABLE_REVISION_1)
                execSQL(FRAMES_TABLE_REVISION_2)
                execSQL(FRAMES_TABLE_REVISION_3)
                execSQL(ON_UPGRADE_CREATE_LINK_FRAME_FILTER_TABLE)
                execSQL(FRAMES_TABLE_REVISION_4)
                execSQL(FRAMES_TABLE_REVISION_5)
                execSQL(CAMERA_LENS_LINK_TABLE_REVISION_1)
                execSQL(CAMERA_LENS_LINK_TABLE_REVISION_2)
                execSQL(CAMERA_LENS_LINK_TABLE_REVISION_3)
                execSQL(CAMERA_LENS_LINK_TABLE_REVISION_4)
                execSQL(LENS_FILTER_LINK_TABLE_REVISION_1)
                execSQL(LENS_FILTER_LINK_TABLE_REVISION_2)
                execSQL(LENS_FILTER_LINK_TABLE_REVISION_3)
                execSQL(LENS_FILTER_LINK_TABLE_REVISION_4)
            }
        }
        if (oldVersion < 20) {
            db.execSQL(CREATE_FILM_STOCKS_TABLE)
            db.execSQL(ALTER_TABLE_FRAMES_12)
            db.execSQL(ALTER_TABLE_ROLLS_5)
            populateFilmStocks(db)
        }
        if (oldVersion < 21) {
            db.execSQL(ALTER_TABLE_ROLLS_6)
            db.execSQL(ALTER_TABLE_ROLLS_7)
        }
        if (oldVersion < 22) {
            db.execSQL(ALTER_TABLE_CAMERAS_6)
        }
        if (oldVersion < 23) {
            db.execSQL(ALTER_TABLE_CAMERAS_7)
        }
        if (oldVersion < 24) {
            db.execSQL(ALTER_TABLE_LENSES_7)
        }
        if (oldVersion < 25) {
            db.execSQL(ALTER_TABLE_ROLLS_ADD_FAVORITE)
            db.execSQL(CREATE_LABEL_TABLE)
            db.execSQL(CREATE_ROLL_LABEL_LINK_TABLE)
        }
        if (oldVersion < 26 && newVersion >= 26) {
            db.execSQL(ALTER_TABLE_FILTERS_ADD_TYPE)
            db.execSQL(ALTER_TABLE_FILTERS_ADD_FACTOR)
        }
        if (oldVersion < 27 && newVersion >= 27) {
            db.execSQL(ALTER_TABLE_FRAMES_ADD_TIME_ZONE)
            db.execSQL(ALTER_TABLE_FRAMES_ADD_UTC_OFFSET)
        }
        if (oldVersion < 28 && newVersion >= 28) {
            db.execSQL(ALTER_TABLE_LENSES_ADD_THREAD_SIZE)
            db.execSQL(ALTER_TABLE_FILTERS_ADD_THREAD_SIZE)
        }
    }

    /**
     * Returns a File object referencing the .db database file used to store this database.
     *
     * @return File referencing the database file used by this SQLite database
     */
    fun getDatabaseFile(): File = context.getDatabasePath(databaseName)

    // Keep the helper open for the entire operation, including cursor reads and transactions.
    // The same reentrant monitor protects snapshot creation and import replacement.
    internal inline fun <T> read(block: (SQLiteDatabase) -> T): T =
        synchronized(this) { block(readableDatabase) }

    internal inline fun <T> write(block: (SQLiteDatabase) -> T): T =
        synchronized(this) { block(writableDatabase) }

    internal inline fun <T> writeTransaction(block: SQLiteDatabase.() -> T): T =
        write { it.transaction { block() } }

    /**
     * Writes a standalone database backup. The destination is opened after the snapshot is ready
     * and live database access has resumed.
     */
    @Throws(IOException::class)
    fun exportDatabase(openOutput: () -> OutputStream) {
        val snapshot = File.createTempFile("filmnotes-export-", ".db", context.cacheDir)
        try {
            synchronized(this) {
                try {
                    val live = getDatabaseFile()
                    // Initialize a fresh database if export is the first operation.
                    if (!live.exists()) writableDatabase
                    close()
                    prepareStandaloneDatabase(live)
                    live.copyTo(snapshot, overwrite = true)
                } catch (e: SQLiteException) {
                    throw IOException("Could not create database snapshot", e)
                }
            }
            snapshot.inputStream().use { input ->
                openOutput().use { output -> input.copyTo(output) }
            }
        } finally {
            snapshot.delete()
        }
    }

    /**
     * Migrates and validates a backup before replacing the live database.
     * Returns the outcome of validation or import. File operation failures throw IOException.
     */
    @Throws(IOException::class)
    fun importDatabase(importDatabasePath: String): DatabaseImportResult {
        return when (val preparation = prepareImport(importDatabasePath)) {
            is DatabaseImportPreparation.Rejected -> preparation.result
            is PreparedImport -> preparation.use {
                if (it.hasForeignKeyViolations) {
                    DatabaseImportResult.FOREIGN_KEY_VIOLATIONS
                } else {
                    it.install()
                    DatabaseImportResult.SUCCESS
                }
            }
        }
    }

    /**
     * Validates a private copy. The caller owns a returned [PreparedImport] and must close it.
     */
    @Throws(IOException::class)
    fun prepareImport(importDatabasePath: String): DatabaseImportPreparation {
        val source = File(importDatabasePath)
        if (!source.exists()) {
            return DatabaseImportPreparation.Rejected(DatabaseImportResult.INVALID_BACKUP)
        }

        val live = getDatabaseFile()
        val directory = checkNotNull(live.parentFile)
        directory.mkdirs()
        synchronized(cleanedImportDirectories) {
            // On the first import in this process, remove stages left by process death.
            if (directory !in cleanedImportDirectories) {
                directory.listFiles { file ->
                    file.name.startsWith(IMPORT_FILE_PREFIX) && file.extension == "db"
                }?.forEach { SQLiteDatabase.deleteDatabase(it) }
                cleanedImportDirectories.add(directory)
            }
        }
        val staged = File.createTempFile(IMPORT_FILE_PREFIX, ".db", directory)
        var retained = false
        try {
            source.copyTo(staged, overwrite = true)
            val validation = validateImport(staged)
            if (validation != DatabaseImportResult.SUCCESS &&
                validation != DatabaseImportResult.FOREIGN_KEY_VIOLATIONS
            ) {
                return DatabaseImportPreparation.Rejected(validation)
            }
            prepareStandaloneDatabase(staged)
            return PreparedImport(staged, validation == DatabaseImportResult.FOREIGN_KEY_VIOLATIONS)
                .also { retained = true }
        } finally {
            if (!retained) SQLiteDatabase.deleteDatabase(staged)
        }
    }

    inner class PreparedImport internal constructor(
        private val staged: File,
        val hasForeignKeyViolations: Boolean
    ) : DatabaseImportPreparation, Closeable {
        private var closed = false

        @Synchronized
        @Throws(IOException::class)
        fun install() {
            check(!closed) { "Prepared import has already been closed" }
            use {
                replaceDatabase(getDatabaseFile(), staged)
            }
        }

        @Synchronized
        override fun close() {
            if (!closed) {
                closed = true
                SQLiteDatabase.deleteDatabase(staged)
            }
        }
    }

    private fun validateImport(staged: File): DatabaseImportResult {
        return try {
            // Version zero would make SQLiteOpenHelper create a fresh database.
            val version = SQLiteDatabase.openDatabase(
                staged.absolutePath, null, SQLiteDatabase.OPEN_READWRITE
            ) { }.use { it.version }
            if (version < 1) return DatabaseImportResult.INVALID_BACKUP
            if (version > databaseVersion) return DatabaseImportResult.NEWER_VERSION

            Database(context, databaseVersion, staged.name).use { helper ->
                val db = helper.writableDatabase
                val quickCheckPassed = db.rawQuery("PRAGMA quick_check", null).use { cursor ->
                    cursor.moveToFirst() && cursor.getString(0) == "ok" && !cursor.moveToNext()
                }
                if (!quickCheckPassed || !ExifNotesIntegrityCheck(db).runCheck()) {
                    return DatabaseImportResult.INTEGRITY_CHECK_FAILED
                }
                db.rawQuery("PRAGMA foreign_key_check", null).use { cursor ->
                    if (cursor.moveToFirst()) {
                        DatabaseImportResult.FOREIGN_KEY_VIOLATIONS
                    } else {
                        DatabaseImportResult.SUCCESS
                    }
                }
            }
        } catch (_: SQLiteException) {
            DatabaseImportResult.INVALID_BACKUP
        }
    }

    @Synchronized
    private fun replaceDatabase(live: File, staged: File) {
        // SQLiteOpenHelper uses the same monitor to open the live database.
        close()
        prepareStandaloneDatabase(live)
        if (live.exists()) {
            val backup = File(live.path + "_backup")
            val stagedBackup = File.createTempFile("filmnotes-recovery-", ".db", live.parentFile)
            try {
                live.copyTo(stagedBackup, overwrite = true)
                renameDatabase(stagedBackup, backup)
            } finally {
                stagedBackup.delete()
            }
        }
        renameDatabase(staged, live)
    }

    private fun prepareStandaloneDatabase(file: File) {
        val sidecars = listOf("-journal", "-wal", "-shm").map { File(file.path + it) }
        if (sidecars.none { it.exists() }) return

        // SQLite can retain journal files after close. Let SQLite finish recovery and
        // remove them by switching to DELETE mode before taking the main file alone.
        val deleteMode = try {
            SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READWRITE) { }
                .use { db ->
                    db.rawQuery("PRAGMA journal_mode=DELETE", null).use { cursor ->
                        cursor.moveToFirst() && cursor.getString(0) == "delete"
                    }
                }
        } catch (e: SQLiteException) {
            throw IOException("Could not finalize journal for ${file.name}", e)
        }
        val remaining = sidecars.filter { it.exists() }
        if (!deleteMode || remaining.isNotEmpty()) {
            throw IOException("Could not finalize journal for ${file.name}: ${remaining.joinToString { it.name }}")
        }
    }

    private fun renameDatabase(source: File, destination: File) {
        // Android delegates same-directory File.renameTo calls to the atomic rename syscall.
        if (!source.renameTo(destination)) {
            throw IOException("Could not replace ${destination.name}")
        }
    }

    /**
     * Populate films from resource arrays to the database
     */
    internal fun populateFilmStocks(db: SQLiteDatabase) {
        val filmStocks = context.resources.getStringArray(R.array.FilmStocks)
        var counter = 0
        for (s in filmStocks) {
            try {
                val components = s.split(",")
                val filmStock = FilmStock(
                    make = components[0],
                    model = components[1],
                    iso = components[2].toInt(),
                    type = FilmType.from(components[3].toInt()),
                    process = FilmProcess.from(components[4].toInt()),
                    isPreAdded = true
                )
                val values = FilmStockRepository.buildFilmStockContentValues(filmStock)

                // Insert film stocks if they do not already exist.
                db.query(
                    TABLE_FILM_STOCKS,
                    null,
                    "$KEY_FILM_MANUFACTURER_NAME=? AND $KEY_FILM_STOCK_NAME=?",
                    arrayOf(filmStock.make, filmStock.model),
                    null,
                    null,
                    null
                ).use { cursor ->
                    if (!cursor.moveToFirst()) {
                        db.insert(TABLE_FILM_STOCKS, null, values)
                    }
                }
            } catch (_: ArrayIndexOutOfBoundsException) {
                counter++
            } catch (_: NumberFormatException) {
                counter++
            }
        }
        if (counter > 0) {
            Toast.makeText(context, R.string.ErrorAddingFilmStocks, Toast.LENGTH_LONG).show()
        }
    }
}
