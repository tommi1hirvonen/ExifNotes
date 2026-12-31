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

package com.tommihirvonen.exifnotes.screens.frames

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.edit
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.preference.PreferenceManager
import com.google.android.gms.maps.model.LatLng
import com.tommihirvonen.exifnotes.R
import com.tommihirvonen.exifnotes.core.entities.Frame
import com.tommihirvonen.exifnotes.core.entities.FrameSortMode
import com.tommihirvonen.exifnotes.core.entities.Lens
import com.tommihirvonen.exifnotes.core.entities.Roll
import com.tommihirvonen.exifnotes.core.entities.sorted
import com.tommihirvonen.exifnotes.core.entities.withTimeZone
import com.tommihirvonen.exifnotes.data.repositories.CameraRepository
import com.tommihirvonen.exifnotes.data.repositories.FilterRepository
import com.tommihirvonen.exifnotes.data.repositories.FrameRepository
import com.tommihirvonen.exifnotes.data.repositories.LensRepository
import com.tommihirvonen.exifnotes.data.repositories.RollRepository
import com.tommihirvonen.exifnotes.di.EventBus
import com.tommihirvonen.exifnotes.di.export.RollExportHelper
import com.tommihirvonen.exifnotes.di.export.RollExportOptionData
import com.tommihirvonen.exifnotes.di.export.RollShareIntentBuilder
import com.tommihirvonen.exifnotes.di.location.LocationService
import com.tommihirvonen.exifnotes.di.location.TimeZoneService
import com.tommihirvonen.exifnotes.di.pictures.ComplementaryPicturesManager
import com.tommihirvonen.exifnotes.util.LoadState
import com.tommihirvonen.exifnotes.util.mapNonUniqueToNameWithSerial
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel(assistedFactory = FramesViewModel.Factory::class)
class FramesViewModel @AssistedInject constructor(
    @Assisted private val rollId: Long,
    private val rollRepository: RollRepository,
    private val frameRepository: FrameRepository,
    private val cameraRepository: CameraRepository,
    private val lensRepository: LensRepository,
    private val filterRepository: FilterRepository,
    private val complementaryPicturesManager: ComplementaryPicturesManager,
    private val rollShareIntentBuilder: RollShareIntentBuilder,
    private val rollExportHelper: RollExportHelper,
    private val locationService: LocationService,
    private val timeZoneService: TimeZoneService,
    private val application: Application,
    private val eventBus: EventBus
) : AndroidViewModel(application) {

    @AssistedFactory
    interface Factory {
        fun create(rollId: Long): FramesViewModel
    }

    companion object {
        const val KEY_FRAME_SORT_ORDER = "FrameSortOrder"
    }

    private val context get() = application.applicationContext
    private val sharedPreferences = PreferenceManager
        .getDefaultSharedPreferences(application.applicationContext)

    val roll get() = _roll.asStateFlow()
    val frames get() = _frames.asStateFlow()
    val selectedFrames get() = _selectedFrames.asStateFlow()
    val frameSortMode get() = _frameSortMode.asStateFlow()

    /** Frames whose complementary picture was missing from an export and not yet shown to the user */
    val framesMissingPicture get() = _framesMissingPicture.asStateFlow()

    /** Options of a share that has been requested but not yet opened */
    val pendingShareOptions get() = _pendingShareOptions.asStateFlow()

    /** Whether the latest export succeeded, or null if there is no result to show */
    val exportSucceeded get() = _exportSucceeded.asStateFlow()

    fun getLensChoices(): List<Pair<Lens, String>> {
        val lensInventory = lensRepository.lenses
        val lenses = roll.value.camera?.let(cameraRepository::getLinkedLenses) ?: lensInventory
        return lenses.mapNonUniqueToNameWithSerial(lensInventory)
    }

    val filters get() = filterRepository.filters

    private val _roll = MutableStateFlow(Roll())
    private val _frames = MutableStateFlow<LoadState<List<Frame>>>(LoadState.InProgress())
    private val _selectedFrames = MutableStateFlow(hashSetOf<Frame>())
    private val _framesMissingPicture = MutableStateFlow(emptyList<Frame>())
    private val _pendingShareOptions = MutableStateFlow(emptyList<RollExportOptionData>())
    private val _exportSucceeded = MutableStateFlow<Boolean?>(null)
    private val _frameSortMode = MutableStateFlow(
        FrameSortMode.fromValue(
            sharedPreferences.getInt(KEY_FRAME_SORT_ORDER, FrameSortMode.FrameCount.value)
        )
    )

    private var framesList = emptyList<Frame>()

    init {
        locationService.startLocationUpdates()
        loadFrames()
    }

    override fun onCleared() {
        locationService.stopLocationUpdates()
        super.onCleared()
    }

    fun submitFrame(value: Frame, insert: Boolean = false) {
        val frame = if (frameRepository.updateFrame(value) == 0) {
            val result = if (insert) frameRepository.insertFrame(value) else frameRepository.addFrame(value)
            if (insert) framesList = framesList.map {
                if (it.count >= value.count) it.copy(count = it.count + 1) else it
            }
            viewModelScope.launch { eventBus.sendFrameCountRefreshEvent(rollId) }
            result
        } else {
            value
        }
        val sortMode = _frameSortMode.value
        framesList = framesList
            .filterNot { it.id == frame.id }
            .plus(frame)
            .sorted(getApplication(), sortMode)
        _frames.value = LoadState.Success(framesList)
        _selectedFrames.value = _selectedFrames.value.map { selected ->
            framesList.find { it.id == selected.id } ?: selected
        }.toHashSet()
    }

    fun setRoll(roll: Roll) {
        _roll.value = roll
    }

    fun setSelectedFramesLocation(location: LatLng?, formattedAddress: String?) {
        val updatedFrames = _selectedFrames.value.map { frame ->
            frame.copy(location = location, formattedAddress = formattedAddress)
        }
        updatedFrames.forEach { submitFrame(it) }
        if (location == null || updatedFrames.isEmpty()) return
        viewModelScope.launch {
            // Resolve once for the shared location, then use each frame's own date for DST.
            val zoneId = timeZoneService.getTimeZone(location, updatedFrames.first().date)
            if (zoneId == null) {
                Toast.makeText(context, R.string.TimeZoneLookupFailed, Toast.LENGTH_LONG).show()
                return@launch
            }
            updatedFrames.forEach { requestedFrame ->
                // Apply the zone to the latest frame only if its location still matches.
                framesList.firstOrNull { it.id == requestedFrame.id && it.location == location }?.let {
                    submitFrame(it.withTimeZone(zoneId))
                }
            }
        }
    }

    fun toggleFrameSelection(frame: Frame) {
        val frames = _selectedFrames.value.toHashSet()
        if (frames.contains(frame)) {
            frames.remove(frame)
        } else {
            frames.add(frame)
        }
        _selectedFrames.value = frames
    }

    fun toggleFrameSelectionAll() {
        _selectedFrames.value = framesList.toHashSet()
    }

    fun toggleFrameSelectionNone() {
        _selectedFrames.value = hashSetOf()
    }

    fun setSortMode(mode: FrameSortMode) {
        sharedPreferences.edit {
            putInt(KEY_FRAME_SORT_ORDER, mode.value)
        }
        _frameSortMode.value = mode
        framesList = framesList.sorted(getApplication(), mode)
        _frames.value = LoadState.Success(framesList)
    }

    fun deleteFrames(frames: Iterable<Frame>) {
        frames.forEach(frameRepository::deleteFrame)
        framesList = framesList.filterNot { f1 -> frames.any { f2 -> f1.id == f2.id } }
        _selectedFrames.value = _selectedFrames.value
            .filterNot { f1 -> frames.any { f2 -> f1.id == f2.id } }
            .toHashSet()
        _frames.value = LoadState.Success(framesList)
        viewModelScope.launch { eventBus.sendFrameCountRefreshEvent(rollId) }
    }

    private fun loadFrames() {
        val sortMode = _frameSortMode.value
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                _roll.value = rollRepository.getRoll(rollId) ?: Roll()
                framesList = frameRepository
                    .getFrames(roll.value)
                    .map { frame ->
                        // For frames which have a complementary picture,
                        // check whether the picture file actually exists.
                        // Then we can display an appropriate icon in the UI.
                        val filename = frame.pictureFilename
                        if (filename != null) {
                            val exists = complementaryPicturesManager
                                .getPictureFile(filename)
                                .exists()
                            frame.copy(pictureFileExists = exists)
                        } else {
                            frame
                        }
                    }
                    .sorted(getApplication(), sortMode)
                _frames.value = LoadState.Success(framesList)
            }
        }
    }

    fun exportFiles(uri: Uri, exportOptions: List<RollExportOptionData>) {
        val directoryDocumentFile = DocumentFile.fromTreeUri(getApplication(), uri)
            ?: return
        viewModelScope.launch {
            _exportSucceeded.value = withContext(Dispatchers.IO) {
                try {
                    _framesMissingPicture.value = rollExportHelper
                        .export(roll.value, exportOptions, directoryDocumentFile)
                    true
                } catch (e: Exception) {
                    e.printStackTrace()
                    false
                }
            }
        }
    }

    fun clearExportResult() {
        _exportSucceeded.value = null
    }

    fun clearFramesMissingPicture() {
        _framesMissingPicture.value = emptyList()
    }

    fun shareFiles(exportOptions: List<RollExportOptionData>) {
        viewModelScope.launch {
            _framesMissingPicture.value = withContext(Dispatchers.IO) {
                rollShareIntentBuilder.getFramesMissingPicture(roll.value, exportOptions)
            }
            _pendingShareOptions.value = exportOptions
        }
    }

    fun clearPendingShare() {
        _pendingShareOptions.value = emptyList()
    }

    suspend fun createShareFilesIntent(exportOptions: List<RollExportOptionData>): Intent? {
        val title = context.resources.getString(R.string.Share)
        val shareIntent = withContext(Dispatchers.IO) {
            rollShareIntentBuilder.create(roll.value, exportOptions)
        }
        val intent = shareIntent?.let { Intent.createChooser(it, title) }
        return intent
    }
}
