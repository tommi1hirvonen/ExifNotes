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

package com.tommihirvonen.exifnotes.screens.settings

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.location.LocationManager
import android.net.Uri
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.preference.PreferenceManager
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import com.tommihirvonen.exifnotes.R
import com.tommihirvonen.exifnotes.data.Database
import com.tommihirvonen.exifnotes.data.DatabaseImportPreparation
import com.tommihirvonen.exifnotes.data.DatabaseImportResult
import com.tommihirvonen.exifnotes.di.pictures.ComplementaryPicturesExportWorker
import com.tommihirvonen.exifnotes.di.pictures.ComplementaryPicturesImportWorker
import com.tommihirvonen.exifnotes.di.pictures.PicturesExportOutcome
import com.tommihirvonen.exifnotes.util.packageInfo
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.inject.Inject

internal sealed interface DatabaseImportState {
    data object Idle : DatabaseImportState
    data object Working : DatabaseImportState
    data object NeedsConfirmation : DatabaseImportState
    data class Finished(val message: String, val imported: Boolean = false) : DatabaseImportState
}

internal data class PicturesExportMessage(val workId: UUID, val text: String)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val application: Application,
    private val database: Database,
    private val workScheduler: SettingsWorkScheduler,
    private val documentGateway: SettingsDocumentGateway
) : AndroidViewModel(application) {

    companion object {
        const val KEY_GPS_UPDATE = "GPSUpdate"
        const val KEY_IGNORE_WARNINGS = "IgnoreWarnings"
        const val KEY_FILE_ENDING = "FileEnding"
        const val KEY_PATH_TO_PICTURES = "PicturesPath"
        const val KEY_EXIFTOOL_PATH = "ExiftoolPath"
        const val KEY_COPYRIGHT_INFO = "CopyrightInformation"
        const val KEY_ARTIST_NAME = "ArtistName"
    }

    private val termsOfUseKey: String get() {
        val versionInfo = application.packageInfo
        val versionCode = if (versionInfo != null) {
            PackageInfoCompat.getLongVersionCode(versionInfo)
        } else {
            0
        }
        return "TERMS_OF_USE_$versionCode"
    }

    private val context get() = application.applicationContext
    private val sharedPreferences: SharedPreferences =
        PreferenceManager.getDefaultSharedPreferences(application)

    val termsOfUseAccepted get() = _termsOfUseAccepted as StateFlow<Boolean>
    val locationUpdatesEnabled get() = _locationUpdatesEnabled as StateFlow<Boolean>
    val artistName get() = _artistName as StateFlow<String>
    val copyrightInfo get() = _copyrightInfo as StateFlow<String>
    val exiftoolPath get() = _exiftoolPath as StateFlow<String>
    val pathToPictures get() = _pathToPictures as StateFlow<String>
    val fileEnding get() = _fileEnding as StateFlow<String>
    val ignoreWarnings get() = _ignoreWarnings as StateFlow<Boolean>

    private val _termsOfUseAccepted = MutableStateFlow(
        sharedPreferences.getBoolean(termsOfUseKey, false)
    )
    private val _locationUpdatesEnabled = MutableStateFlow(
        sharedPreferences.getBoolean(KEY_GPS_UPDATE, true)
    )
    private val _artistName = MutableStateFlow(
        sharedPreferences.getString(KEY_ARTIST_NAME, "") ?: ""
    )
    private val _copyrightInfo = MutableStateFlow(
        sharedPreferences.getString(KEY_COPYRIGHT_INFO, "")?: ""
    )
    private val _exiftoolPath = MutableStateFlow(
        sharedPreferences.getString(KEY_EXIFTOOL_PATH, "")?: ""
    )
    private val _pathToPictures = MutableStateFlow(
        sharedPreferences.getString(KEY_PATH_TO_PICTURES, "")?: ""
    )
    private val _fileEnding = MutableStateFlow(
        sharedPreferences.getString(KEY_FILE_ENDING, "")?: ""
    )
    private val _ignoreWarnings = MutableStateFlow(
        sharedPreferences.getBoolean(KEY_IGNORE_WARNINGS, false)
    )

    fun isGpsEnabled(): Boolean {
        val locationManager = application.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
    }

    fun acceptTermsOfUse() {
        sharedPreferences.edit {
            putBoolean(termsOfUseKey, true)
        }
        _termsOfUseAccepted.value = true
    }

    fun setLocationUpdatesEnabled(value: Boolean) {
        sharedPreferences.edit {
            putBoolean(KEY_GPS_UPDATE, value)
        }
        _locationUpdatesEnabled.value = value
    }

    fun setArtistName(value: String) {
        sharedPreferences.edit {
            putString(KEY_ARTIST_NAME, value)
        }
        _artistName.value = value
    }

    fun setCopyrightInfo(value: String) {
        sharedPreferences.edit {
            putString(KEY_COPYRIGHT_INFO, value)
        }
        _copyrightInfo.value = value
    }

    fun setExiftoolPath(value: String) {
        sharedPreferences.edit {
            putString(KEY_EXIFTOOL_PATH, value)
        }
        _exiftoolPath.value = value
    }

    fun setPathToPictures(value: String) {
        sharedPreferences.edit {
            putString(KEY_PATH_TO_PICTURES, value)
        }
        _pathToPictures.value = value
    }

    fun setFileEnding(value: String) {
        sharedPreferences.edit {
            putString(KEY_FILE_ENDING, value)
        }
        _fileEnding.value = value
    }

    fun setIgnoreWarnings(value: Boolean) {
        sharedPreferences.edit {
            putBoolean(KEY_IGNORE_WARNINGS, value)
        }
        _ignoreWarnings.value = value
    }

    private val _picturesExportMessage = MutableStateFlow<PicturesExportMessage?>(null)
    internal val picturesExportMessage = _picturesExportMessage.asStateFlow()
    private var picturesExportObserver: Job? = null

    fun exportComplementaryPictures(destinationUri: Uri) {
        val data = Data.Builder()
            .putString(ComplementaryPicturesExportWorker.TARGET_URI, destinationUri.toString())
            .build()
        val request = OneTimeWorkRequestBuilder<ComplementaryPicturesExportWorker>()
            .setInputData(data)
            .build()
        workScheduler.enqueue(request)
        _picturesExportMessage.value = null
        picturesExportObserver?.cancel()
        picturesExportObserver = viewModelScope.launch {
            val workInfo = workScheduler.observe(request.id).filterNotNull().firstOrNull { it.state.isFinished }
                ?: return@launch
            val message = when (workInfo.state) {
                WorkInfo.State.CANCELLED -> context.getString(R.string.PicturesExportCancelledMessage)
                else -> PicturesExportOutcome.fromData(workInfo.outputData).message(context)
            }
            _picturesExportMessage.value = PicturesExportMessage(request.id, message)
        }
    }

    internal fun acknowledgePicturesExport(message: PicturesExportMessage) {
        _picturesExportMessage.compareAndSet(message, null)
    }

    fun importComplementaryPictures(sourceUri: Uri) {
        val data = Data.Builder()
            .putString(ComplementaryPicturesImportWorker.TARGET_URI, sourceUri.toString())
            .build()
        val request = OneTimeWorkRequestBuilder<ComplementaryPicturesImportWorker>()
            .setInputData(data)
            .build()
        workScheduler.enqueue(request)
    }

    suspend fun exportDatabase(
        destinationUri: Uri,
        onSuccess: () -> Unit,
        onError: () -> Unit
    ) {
        try {
            withContext(Dispatchers.IO) {
                database.exportDatabase {
                    ensureActive()
                    documentGateway.openOutput(destinationUri)
                        ?: throw IOException("Could not open destination document")
                }
            }
        } catch (e: IOException) {
            e.printStackTrace()
            onError()
            return
        } catch (e: SecurityException) {
            e.printStackTrace()
            onError()
            return
        }
        onSuccess()
    }

    private val _databaseImportState = MutableStateFlow<DatabaseImportState>(DatabaseImportState.Idle)
    internal val databaseImportState = _databaseImportState.asStateFlow()
    private var pendingImport: Database.PreparedImport? = null

    fun importDatabase(sourceUri: Uri) {
        viewModelScope.launch { importDatabaseFrom(sourceUri) }
    }

    internal suspend fun importDatabaseFrom(sourceUri: Uri) {
        if (_databaseImportState.value != DatabaseImportState.Idle) return
        _databaseImportState.value = DatabaseImportState.Working
        var staged: Database.PreparedImport? = null
        try {
            val preparation = withContext(Dispatchers.IO) {
                val name = documentGateway.displayName(sourceUri)
                    ?: throw IOException("Could not read source document name")
                if (!File(name).extension.equals("db", ignoreCase = true)) {
                    throw IOException("Not a valid .db file!")
                }
                val cached = documentGateway.cacheCopy(sourceUri)
                try {
                    database.prepareImport(cached.absolutePath).also {
                        staged = it as? Database.PreparedImport
                    }
                } finally {
                    cached.delete()
                }
            }
            when (preparation) {
                is DatabaseImportPreparation.Rejected -> {
                    val message = when (preparation.result) {
                        DatabaseImportResult.NEWER_VERSION -> R.string.DatabaseImportNewerVersion
                        DatabaseImportResult.INTEGRITY_CHECK_FAILED -> R.string.DatabaseImportIntegrityCheckFailed
                        else -> R.string.DatabaseImportInvalidBackup
                    }
                    _databaseImportState.value = DatabaseImportState.Finished(context.getString(message))
                }
                is Database.PreparedImport -> {
                    if (preparation.hasForeignKeyViolations) {
                        pendingImport = preparation
                        staged = null
                        _databaseImportState.value = DatabaseImportState.NeedsConfirmation
                    } else {
                        installImport(preparation)
                    }
                }
            }
        } catch (e: IOException) {
            reportImportFailure(e.message)
        } catch (_: SecurityException) {
            reportImportFailure()
        } finally {
            staged?.close()
            if (_databaseImportState.value == DatabaseImportState.Working) {
                _databaseImportState.value = DatabaseImportState.Idle
            }
        }
    }

    fun confirmDatabaseImport() {
        viewModelScope.launch { installPendingImport() }
    }

    internal suspend fun installPendingImport() {
        val staged = pendingImport ?: return
        pendingImport = null
        _databaseImportState.value = DatabaseImportState.Working
        try {
            staged.use { installImport(it) }
        } finally {
            if (_databaseImportState.value == DatabaseImportState.Working) {
                _databaseImportState.value = DatabaseImportState.Idle
            }
        }
    }

    private suspend fun installImport(staged: Database.PreparedImport) {
        try {
            withContext(Dispatchers.IO) { staged.install() }
            _databaseImportState.value = DatabaseImportState.Finished(
                context.getString(R.string.DatabaseImported), imported = true
            )
        } catch (_: IOException) {
            reportImportFailure()
        } catch (_: SecurityException) {
            reportImportFailure()
        }
    }

    private fun reportImportFailure(message: String? = null) {
        _databaseImportState.value = DatabaseImportState.Finished(
            message ?: context.getString(R.string.DatabaseImportFailed)
        )
    }

    fun discardDatabaseImport() {
        pendingImport?.close()
        pendingImport = null
        if (_databaseImportState.value == DatabaseImportState.NeedsConfirmation) {
            _databaseImportState.value = DatabaseImportState.Idle
        }
    }

    fun acknowledgeDatabaseImport() {
        if (_databaseImportState.value is DatabaseImportState.Finished) {
            _databaseImportState.value = DatabaseImportState.Idle
        }
    }

    override fun onCleared() {
        discardDatabaseImport()
        super.onCleared()
    }
}
