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

package com.tommihirvonen.exifnotes.screens.frameedit

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.google.android.gms.maps.model.LatLng
import com.tommihirvonen.exifnotes.R
import com.tommihirvonen.exifnotes.core.entities.Camera
import com.tommihirvonen.exifnotes.core.entities.Filter
import com.tommihirvonen.exifnotes.core.entities.Frame
import com.tommihirvonen.exifnotes.core.entities.Lens
import com.tommihirvonen.exifnotes.core.entities.LightSource
import com.tommihirvonen.exifnotes.core.entities.Roll
import com.tommihirvonen.exifnotes.core.entities.withDate
import com.tommihirvonen.exifnotes.core.entities.withTimeZone
import com.tommihirvonen.exifnotes.core.toShutterSpeedOrNull
import com.tommihirvonen.exifnotes.data.repositories.CameraLensRepository
import com.tommihirvonen.exifnotes.data.repositories.CameraRepository
import com.tommihirvonen.exifnotes.data.repositories.FilterRepository
import com.tommihirvonen.exifnotes.data.repositories.FrameRepository
import com.tommihirvonen.exifnotes.data.repositories.LensFilterRepository
import com.tommihirvonen.exifnotes.data.repositories.LensRepository
import com.tommihirvonen.exifnotes.data.repositories.RollRepository
import com.tommihirvonen.exifnotes.di.geocoder.GeocoderRequestBuilder
import com.tommihirvonen.exifnotes.di.geocoder.GeocoderResponse
import com.tommihirvonen.exifnotes.di.location.LocationService
import com.tommihirvonen.exifnotes.di.location.TimeZoneService
import com.tommihirvonen.exifnotes.di.pictures.ComplementaryPicturesManager
import com.tommihirvonen.exifnotes.util.SnackbarMessage
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.reflect.KProperty

internal data class FrameDateEstimate(
    val date: LocalDateTime,
    val timeZoneId: String,
    val utcOffsetSeconds: Int,
    val needsReview: Boolean
)

internal fun estimateFrameDateTime(
    frameCount: Int,
    frames: List<Frame>,
    now: ZonedDateTime = ZonedDateTime.now(),
    useCurrentDateTimeForAppend: Boolean = false,
    preferPreviousTimeZone: Boolean = false
): FrameDateEstimate {
    val previousFrame = frames.filter { it.count < frameCount }.maxByOrNull(Frame::count)
    val nextFrame = frames.filter { it.count >= frameCount }.minByOrNull(Frame::count)
    val previousInstant = previousFrame?.toInstantOrNull()
    val nextInstant = nextFrame?.toInstantOrNull()

    val (instant, needsReview) = when {
        previousFrame == null && nextFrame == null ->
            now.toInstant() to false
        previousFrame == null && nextInstant != null ->
            nextInstant.minus(Duration.ofMinutes(5)) to false
        nextFrame == null && previousInstant != null ->
            if (useCurrentDateTimeForAppend) now.toInstant() to false
            else previousInstant.plus(Duration.ofMinutes(5)) to false
        previousInstant != null && nextInstant != null && nextInstant.isAfter(previousInstant) -> {
            val midpoint = previousInstant.plus(
                Duration.between(previousInstant, nextInstant).dividedBy(2)
            )
            if (midpoint.isAfter(previousInstant) && midpoint.isBefore(nextInstant)) {
                midpoint to false
            } else {
                (previousInstant.plus(Duration.ofMinutes(5))) to true
            }
        }
        else -> {
            val fallback = previousInstant?.plus(Duration.ofMinutes(5))
                ?: nextInstant?.minus(Duration.ofMinutes(5))
                ?: now.toInstant()
            fallback to true
        }
    }

    val zone = if (useCurrentDateTimeForAppend && nextFrame == null && !preferPreviousTimeZone) {
        now.zone
    } else {
        previousFrame?.zoneOrNull() ?: nextFrame?.zoneOrNull() ?: now.zone
    }
    val zonedDateTime = instant.atZone(zone)
    return FrameDateEstimate(
        date = zonedDateTime.toLocalDateTime(),
        timeZoneId = zone.id,
        utcOffsetSeconds = zonedDateTime.offset.totalSeconds,
        needsReview = needsReview
    )
}

private fun Frame.toInstantOrNull(): Instant? {
    val offset = utcOffsetSeconds?.let { seconds ->
        try {
            ZoneOffset.ofTotalSeconds(seconds)
        } catch (_: DateTimeException) {
            null
        }
    } ?: timeZoneId?.let { id ->
        try {
            ZoneId.of(id).rules.getValidOffsets(date).firstOrNull()
        } catch (_: DateTimeException) {
            null
        }
    } ?: return null
    return date.toInstant(offset)
}

private fun Frame.zoneOrNull(): ZoneId? {
    timeZoneId?.let { id ->
        try {
            return ZoneId.of(id)
        } catch (_: DateTimeException) {
            // Fall back to the stored fixed offset when the zone ID is unknown.
        }
    }
    return utcOffsetSeconds?.let { seconds ->
        try {
            ZoneOffset.ofTotalSeconds(seconds)
        } catch (_: DateTimeException) {
            null
        }
    }
}

@HiltViewModel(assistedFactory = FrameViewModel.Factory::class )
class FrameViewModel @AssistedInject constructor(
    @Assisted("rollId") rollId: Long,
    @Assisted("frameId") frameId: Long,
    @Assisted("previousFrameId") previousFrameId: Long,
    @Assisted("frameCount") frameCount: Int,
    @Assisted("estimateDate") estimateDate: Boolean,
    @Assisted("useCurrentDateTimeForAppend") private val useCurrentDateTimeForAppend: Boolean,
    private val savedStateHandle: SavedStateHandle,
    private val application: Application,
    private val frameRepository: FrameRepository,
    rollRepository: RollRepository,
    private val lensRepository: LensRepository,
    private val cameraRepository: CameraRepository,
    private val cameraLensRepository: CameraLensRepository,
    private val filterRepository: FilterRepository,
    private val lensFilterRepository: LensFilterRepository,
    private val locationService: LocationService,
    private val timeZoneService: TimeZoneService,
    private val geocoderRequestBuilder: GeocoderRequestBuilder,
    private val complementaryPicturesManager: ComplementaryPicturesManager
) : AndroidViewModel(application) {

    @AssistedFactory
    interface Factory {
        fun create(
            @Assisted("rollId") rollId: Long,
            @Assisted("frameId") frameId: Long,
            @Assisted("previousFrameId") previousFrameId: Long,
            @Assisted("frameCount") frameCount: Int,
            @Assisted("estimateDate") estimateDate: Boolean,
            @Assisted("useCurrentDateTimeForAppend") useCurrentDateTimeForAppend: Boolean
        ): FrameViewModel
    }

    companion object {
        private const val KEY_FRAME = "Frame"
        private const val KEY_EXISTING_FRAME = "ExistingFrame"
        private const val KEY_PLACEHOLDER_PICTURE_FILENAME = "PlaceholderPictureFilename"
        private const val KEY_RESOLVING_TIME_ZONE = "ResolvingTimeZone"
        private const val KEY_TIME_ZONE_RESOLVED = "TimeZoneResolved"
        private const val KEY_DATE_ESTIMATE_NEEDS_REVIEW = "DateEstimateNeedsReview"
        private const val KEY_SHIFTS_EXISTING_FRAMES = "ShiftsExistingFrames"
        private const val KEY_DATE_CHANGED = "DateChanged"
        private const val KEY_LENS_CHANGED = "LensChanged"
        private const val KEY_SHUTTER_CHANGED = "ShutterChanged"
        private const val KEY_APERTURE_CHANGED = "ApertureChanged"
        private const val KEY_FILTERS_CHANGED = "FiltersChanged"
        private const val KEY_FOCAL_LENGTH_CHANGED = "FocalLengthChanged"
        private const val KEY_LIGHT_SOURCE_CHANGED = "LightSourceChanged"
    }

    /** A flag which is false by default and included in the saved state. */
    private inner class SavedFlag(private val key: String) {
        operator fun getValue(thisRef: Any?, property: KProperty<*>): Boolean =
            savedStateHandle[key] ?: false

        operator fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) {
            savedStateHandle[key] = value
        }
    }

    val roll: Roll
    private val context: Context get() = application.applicationContext
    private val _frame: MutableStateFlow<Frame>
    private val _lens: MutableStateFlow<Lens?>
    private val _filters: MutableStateFlow<List<Filter>>
    private val _apertureValues: MutableStateFlow<List<String>>
    private val _isResolvingFormattedAddress = MutableStateFlow(false)
    private val _isResolvingTimeZone: MutableStateFlow<Boolean>
    private val _dateEstimateNeedsReview =
        savedStateHandle.getMutableStateFlow(KEY_DATE_ESTIMATE_NEEDS_REVIEW, false)
    val dateEstimateNeedsReview = _dateEstimateNeedsReview.asStateFlow()
    private val _shiftsExistingFrames =
        savedStateHandle.getMutableStateFlow(KEY_SHIFTS_EXISTING_FRAMES, false)
    val shiftsExistingFrames = _shiftsExistingFrames.asStateFlow()
    private var timeZoneJob: Job? = null
    private var timeZoneResolved by SavedFlag(KEY_TIME_ZONE_RESOLVED)
    private var dateWasManuallyChanged by SavedFlag(KEY_DATE_CHANGED)
    private var lensWasManuallyChanged by SavedFlag(KEY_LENS_CHANGED)
    private var shutterWasManuallyChanged by SavedFlag(KEY_SHUTTER_CHANGED)
    private var apertureWasManuallyChanged by SavedFlag(KEY_APERTURE_CHANGED)
    private var filtersWereManuallyChanged by SavedFlag(KEY_FILTERS_CHANGED)
    private var focalLengthWasManuallyChanged by SavedFlag(KEY_FOCAL_LENGTH_CHANGED)
    private var lightSourceWasManuallyChanged by SavedFlag(KEY_LIGHT_SOURCE_CHANGED)
    private val existingFrame: Frame? = savedStateHandle[KEY_EXISTING_FRAME]
        ?: frameRepository.getFrame(frameId)?.also { savedStateHandle[KEY_EXISTING_FRAME] = it }
    private val rollFrames: List<Frame>
    private val _pictureBitmap = MutableStateFlow<Bitmap?>(null)
    private val _pictureRotation = MutableStateFlow(0f)
    private val _snackbarMessage = MutableStateFlow(SnackbarMessage())

    private var placeholderPictureFilename: String?
        get() = savedStateHandle[KEY_PLACEHOLDER_PICTURE_FILENAME]
        set(value) { savedStateHandle[KEY_PLACEHOLDER_PICTURE_FILENAME] = value }

    init {
        val existingRoll = rollRepository.getRoll(rollId)
        roll = existingRoll ?: Roll()
        rollFrames = existingRoll?.let(frameRepository::getFrames).orEmpty()

        // The edited frame is restored if the app process was killed, e.g. while taking a picture.
        val restoredFrame: Frame? = savedStateHandle[KEY_FRAME]
        val frame = restoredFrame ?: if (existingFrame != null) {
            existingFrame.pictureFilename?.let {
                val exists = complementaryPicturesManager
                    .getPictureFile(it)
                    .exists()
                existingFrame.copy(pictureFileExists = exists)
            }
            existingFrame
        } else {
            val noOfExposures = 1
            val location = if (estimateDate) null
                else locationService.lastLocation?.let { LatLng(it.latitude, it.longitude) }
            val previousFrame = frameRepository.getFrame(previousFrameId)
            val dateEstimate = estimateFrameDateTime(
                frameCount,
                rollFrames,
                useCurrentDateTimeForAppend = useCurrentDateTimeForAppend,
                preferPreviousTimeZone = !locationService.isLocationUpdatesEnabled
            )
            _dateEstimateNeedsReview.value = dateEstimate.needsReview
            _shiftsExistingFrames.value = rollFrames.any { it.count >= frameCount }
            if (previousFrame != null) {
                Frame(
                    rollId = previousFrame.rollId,
                    count = frameCount,
                    date = dateEstimate.date,
                    timeZoneId = dateEstimate.timeZoneId,
                    utcOffsetSeconds = dateEstimate.utcOffsetSeconds,
                    noOfExposures = noOfExposures,
                    location = location,
                    lens = previousFrame.lens,
                    shutter = previousFrame.shutter,
                    aperture = previousFrame.aperture,
                    filters = previousFrame.filters,
                    focalLength = previousFrame.focalLength,
                    lightSource = previousFrame.lightSource
                ).withDate(dateEstimate.date)
            } else {
                Frame(
                    rollId = rollId,
                    count = frameCount,
                    date = dateEstimate.date,
                    timeZoneId = dateEstimate.timeZoneId,
                    utcOffsetSeconds = dateEstimate.utcOffsetSeconds,
                    noOfExposures = noOfExposures,
                    location = location
                )
            }
        }
        // The current values of these flows are included in the saved state.
        _frame = savedStateHandle.getMutableStateFlow(KEY_FRAME, frame)
        _isResolvingTimeZone = savedStateHandle.getMutableStateFlow(KEY_RESOLVING_TIME_ZONE, false)
        val lens = roll.camera?.lens ?: frame.lens
        _lens = MutableStateFlow(lens)
        _filters = MutableStateFlow(getFilters(lens))
        _apertureValues = MutableStateFlow(getApertureValues(lens))
        val location = frame.location
        if (location != null && frame.formattedAddress.isNullOrEmpty()) {
            // Make the ProgressBar visible to indicate that a query is being executed
            _isResolvingFormattedAddress.value = true
            // Start a coroutine to asynchronously fetch the formatted address.
            viewModelScope.launch {
                val response = geocoderRequestBuilder.fromLatLng(location).getResponse()
                if (response is GeocoderResponse.Success && _frame.value.location == location) {
                    _frame.value = _frame.value.copy(
                        formattedAddress = response.formattedAddress.ifEmpty { null }
                    )
                }
                _isResolvingFormattedAddress.value = false
            }
        }
        val timeZonePending = if (restoredFrame != null) _isResolvingTimeZone.value
            else existingFrame == null
        if (location != null && timeZonePending) {
            resolveTimeZone()
        }
        loadPictureBitmap()
    }

    private val _lenses = MutableStateFlow(
        roll.camera?.let(cameraRepository::getLinkedLenses)
            ?: lensRepository.lenses
    )

    val frame = _frame.asStateFlow()
    val lens = _lens.asStateFlow()
    val lenses = _lenses.asStateFlow()
    val filters = _filters.asStateFlow()
    val apertureValues = _apertureValues.asStateFlow()
    val isResolvingFormattedAddress = _isResolvingFormattedAddress.asStateFlow()
    val isResolvingTimeZone = _isResolvingTimeZone.asStateFlow()
    val pictureBitmap = _pictureBitmap.asStateFlow()
    val pictureRotation = _pictureRotation.asStateFlow()
    val snackbarMessage = _snackbarMessage.asStateFlow()

    val shutterValues = roll.camera?.shutterSpeedValues(context)?.toList()
        ?: Camera.defaultShutterSpeedValues(context).toList()
    val exposureCompValues = roll.camera?.exposureCompValues(context)?.toList()
        ?: Camera.defaultExposureCompValues(context).toList()

    fun setCount(value: Int) {
        val current = _frame.value
        if (existingFrame == null) {
            _shiftsExistingFrames.value = rollFrames.any { it.count >= value }
            var updated = current.copy(count = value)
            if (!dateWasManuallyChanged) {
                val dateEstimate = estimateFrameDateTime(
                    value,
                    rollFrames,
                    useCurrentDateTimeForAppend = useCurrentDateTimeForAppend,
                    preferPreviousTimeZone = !locationService.isLocationUpdatesEnabled
                )
                _dateEstimateNeedsReview.value = dateEstimate.needsReview
                updated = updated.copy(
                    date = dateEstimate.date,
                    timeZoneId = dateEstimate.timeZoneId,
                    utcOffsetSeconds = dateEstimate.utcOffsetSeconds
                )
            }
            _frame.value = updated.withInheritedFrameDetails(value, current)
        } else {
            _frame.value = current.copy(count = value)
        }
    }

    private fun Frame.withInheritedFrameDetails(count: Int, currentFrame: Frame): Frame {
        val previousFrame = rollFrames
            .filter { it.count < count }
            .maxByOrNull(Frame::count)
        val updated = copy(
            lens = if (lensWasManuallyChanged) currentFrame.lens else previousFrame?.lens,
            shutter = if (shutterWasManuallyChanged) currentFrame.shutter else previousFrame?.shutter,
            aperture = if (apertureWasManuallyChanged) currentFrame.aperture else previousFrame?.aperture,
            filters = if (filtersWereManuallyChanged) currentFrame.filters else previousFrame?.filters.orEmpty(),
            focalLength = if (focalLengthWasManuallyChanged) currentFrame.focalLength else previousFrame?.focalLength ?: 0,
            lightSource = if (lightSourceWasManuallyChanged) currentFrame.lightSource else previousFrame?.lightSource ?: LightSource.Unknown
        )
        if (!lensWasManuallyChanged) {
            _lens.value = roll.camera?.lens ?: previousFrame?.lens
            _filters.value = getFilters(_lens.value)
            _apertureValues.value = getApertureValues(_lens.value)
        }
        return updated
    }

    fun setDate(value: LocalDateTime) {
        dateWasManuallyChanged = true
        _dateEstimateNeedsReview.value = false
        _frame.value = _frame.value.withDate(value)
    }

    fun setNote(value: String) {
        _frame.value = _frame.value.copy(note = value)
    }

    fun setShutter(value: String?) {
        shutterWasManuallyChanged = true
        _frame.value = _frame.value.copy(shutter = value?.toShutterSpeedOrNull())
    }

    fun setAperture(value: String?) {
        if (value == null || value.toDoubleOrNull() != null) {
            apertureWasManuallyChanged = true
            val actualValue = value?.replace(
                regex = "[^\\d.]".toRegex(),
                replacement = ""
            )
            _frame.value = _frame.value.copy(aperture = actualValue)
        }
    }

    fun setExposureComp(value: String) {
        val actualValue = if (value == "0") null else value
        _frame.value = _frame.value.copy(exposureComp = actualValue)
    }

    fun setNoOfExposures(value: Int) {
        if (value >= 1) {
            _frame.value = _frame.value.copy(noOfExposures = value)
        }
    }

    fun setFlashUsed(value: Boolean) {
        _frame.value = _frame.value.copy(flashUsed = value)
    }

    fun setLightSource(value: LightSource) {
        lightSourceWasManuallyChanged = true
        _frame.value = _frame.value.copy(lightSource = value)
    }

    fun submitLens(value: Lens) {
        val lens = if (lensRepository.updateLens(value) == 0) {
            lensRepository.addLens(value)
        } else {
            value
        }
        roll.camera?.let { camera ->
            cameraLensRepository.addCameraLensLink(camera, lens)
        }
        _lenses.value = _lenses.value.plus(lens).sorted()
        setLens(lens)
    }

    fun setLens(value: Lens?) {
        lensWasManuallyChanged = true
        filtersWereManuallyChanged = true
        apertureWasManuallyChanged = true
        focalLengthWasManuallyChanged = true
        val frame = _frame.value
        val filters = getFilters(value)
        val apertureValues = getApertureValues(value)
        _filters.value = filters
        _apertureValues.value = apertureValues
        val aperture = if (!apertureValues.contains(frame.aperture)) null else frame.aperture
        val focalLength = if (value != null && frame.focalLength > value.maxFocalLength)
            value.maxFocalLength
        else if (value != null && frame.focalLength < value.minFocalLength)
            value.minFocalLength
        else
            frame.focalLength
        _lens.value = value
        _frame.value = frame.copy(
            lens = value,
            filters = frame.filters.filter(filters::contains),
            aperture = aperture,
            focalLength = focalLength
        )
    }

    fun submitFilter(value: Filter) {
        val filter = if (filterRepository.updateFilter(value) == 0) {
            filterRepository.addFilter(value)
        } else {
            value
        }
        lens.value?.let {
            lensFilterRepository.addLensFilterLink(filter, it)
        }
        _filters.value = _filters.value.plus(filter).sorted()
        setFilters(_frame.value.filters.plus(filter).sorted())
    }

    fun setFilters(value: List<Filter>) {
        filtersWereManuallyChanged = true
        _frame.value = _frame.value.copy(filters = value)
    }

    fun setFocalLength(value: Int) {
        focalLengthWasManuallyChanged = true
        _frame.value = _frame.value.copy(focalLength = value)
    }

    fun setLocation(location: LatLng?, formattedAddress: String?) {
        val locationChanged = _frame.value.location != location
        _frame.value = _frame.value.copy(
            location = location,
            formattedAddress = formattedAddress
        )
        if (locationChanged) {
            timeZoneResolved = false
            timeZoneJob?.cancel()
            _isResolvingTimeZone.value = false
            // Keep the known time zone until a replacement is resolved.
            if (location != null) resolveTimeZone()
        }
    }

    fun resolveTimeZone() {
        val location = _frame.value.location ?: return
        val previousFrame = _frame.value
        timeZoneJob?.cancel()
        _isResolvingTimeZone.value = true
        timeZoneJob = viewModelScope.launch {
            val zoneId = timeZoneService.getTimeZone(location, _frame.value.date)
            val current = _frame.value
            val preferredOffset = previousFrame.utcOffsetSeconds.takeIf {
                previousFrame.timeZoneId == zoneId && previousFrame.date == current.date
            }
            if (zoneId != null) {
                timeZoneResolved = true
                _frame.value = current.copy(timeZoneId = zoneId, utcOffsetSeconds = preferredOffset)
                    .withTimeZone(zoneId)
            }
            if (zoneId == null) {
                _snackbarMessage.value = SnackbarMessage(
                    message = context.getString(R.string.TimeZoneLookupFailed)
                )
            }
            _isResolvingTimeZone.value = false
        }
    }

    fun setTimeZone(zoneId: String?) {
        timeZoneJob?.cancel()
        _isResolvingTimeZone.value = false
        timeZoneResolved = true
        _frame.value = if (zoneId == null) {
            _frame.value.copy(timeZoneId = null, utcOffsetSeconds = null)
        } else {
            _frame.value.withTimeZone(zoneId)
        }
    }

    fun validate(): Boolean = true

    fun frameForSave(): Frame {
        val frame = _frame.value
        if (timeZoneResolved || existingFrame == null || frame.location != existingFrame.location) {
            return frame
        }
        val saved = frameRepository.getFrame(frame.id) ?: return frame
        if (saved.location != frame.location ||
            (saved.timeZoneId == existingFrame.timeZoneId &&
                saved.utcOffsetSeconds == existingFrame.utcOffsetSeconds)) {
            return frame
        }
        return frame.copy(timeZoneId = saved.timeZoneId, utcOffsetSeconds = saved.utcOffsetSeconds)
            .withDate(frame.date)
    }

    fun clearComplementaryPicture() {
        _frame.value = _frame.value.copy(pictureFilename = null, pictureFileExists = false)
        _pictureBitmap.value = null
    }

    fun createNewPictureFile(): Uri {
        val pictureFile = complementaryPicturesManager.createNewPictureFile()
        placeholderPictureFilename = pictureFile.name
        //Android Nougat requires that the file is given via FileProvider
        val photoUri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            FileProvider.getUriForFile(
                context,
                context.applicationContext.packageName + ".provider", pictureFile
            )
        } else {
            Uri.fromFile(pictureFile)
        }
        return photoUri
    }

    fun commitPlaceholderPictureFile() {
        val filename = placeholderPictureFilename
        placeholderPictureFilename = null
        if (filename == null) {
            return
        }
        _frame.value = _frame.value.copy(pictureFilename = filename, pictureFileExists = true)
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                try {
                    complementaryPicturesManager.compressPictureFile(filename)
                    loadPictureBitmap()
                } catch (_: IOException) {
                    _snackbarMessage.value = SnackbarMessage(
                        message = context.resources.getString(R.string.ErrorCompressingComplementaryPicture)
                    )
                }
            }
        }
    }

    fun setPictureFromUri(uri: Uri) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val pictureFile = complementaryPicturesManager.createNewPictureFile()
                try {
                    // Get the compressed bitmap from the Uri.
                    val pictureBitmap = complementaryPicturesManager
                        .getCompressedBitmap(uri) ?: return@withContext
                    try {
                        // Save the compressed bitmap to the placeholder file.
                        complementaryPicturesManager.saveBitmapToFile(pictureBitmap, pictureFile)
                        // Update the member reference and set the complementary picture.
                        _frame.value = _frame.value.copy(
                            pictureFilename = pictureFile.name,
                            pictureFileExists = true
                        )
                        _pictureBitmap.value = pictureBitmap
                        _pictureRotation.value = getPictureRotation(pictureFile)
                    } catch (_: IOException) {
                        _snackbarMessage.value = SnackbarMessage(
                            message = context.resources.getString(R.string.ErrorSavingSelectedPicture)
                        )
                    }
                } catch (_: FileNotFoundException) {
                    _snackbarMessage.value = SnackbarMessage(
                        message = context.resources.getString(R.string.ErrorLocatingSelectedPicture)
                    )
                }
            }
        }
    }

    fun addPictureToGallery() {
        try {
            complementaryPicturesManager.addPictureToGallery(_frame.value.pictureFilename)
            _snackbarMessage.value = SnackbarMessage(
                message = context.resources.getString(R.string.PictureAddedToGallery)
            )
        } catch (_: Exception) {
            _snackbarMessage.value = SnackbarMessage(
                message = context.resources.getString(R.string.ErrorAddingPictureToGallery)
            )
        }
    }

    fun rotatePictureRight() {
        val filename = _frame.value.pictureFilename
        if (filename.isNullOrEmpty()) {
            return
        }
        try {
            complementaryPicturesManager.rotatePictureRight(filename)
            _pictureRotation.value += 90f
        } catch (_: IOException) {
            _snackbarMessage.value = SnackbarMessage(
                message = context.resources.getString(R.string.ErrorWhileEditingPicturesExifData)
            )
        }
    }

    fun rotatePictureLeft() {
        val filename = _frame.value.pictureFilename
        if (filename.isNullOrEmpty()) {
            return
        }
        try {
            complementaryPicturesManager.rotatePictureLeft(filename)
            _pictureRotation.value -= 90f
        } catch (_: IOException) {
            _snackbarMessage.value = SnackbarMessage(
                message = context.resources.getString(R.string.ErrorWhileEditingPicturesExifData)
            )
        }
    }

    private fun getFilters(lens: Lens?): List<Filter> =
        lens?.let(filterRepository::getLinkedFilters)
            ?: _lens.value?.let(filterRepository::getLinkedFilters)
            ?: filterRepository.filters

    private fun getApertureValues(lens: Lens?): List<String> =
        lens?.apertureValues(context)?.toList()
            ?: _lens.value?.apertureValues(context)?.toList()
            ?: Lens.defaultApertureValues(context).toList()

    private fun loadPictureBitmap() {
        val filename = _frame.value.pictureFilename
        if (filename.isNullOrEmpty()) {
            return
        }
        val pictureFile = complementaryPicturesManager.getPictureFile(filename)
        if (!pictureFile.exists()) {
            _snackbarMessage.value = SnackbarMessage(
                message = context.resources.getString(R.string.PictureSetButNotFound)
            )
            return
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val rotation = getPictureRotation(pictureFile)
                val bitmap = BitmapFactory.decodeFile(pictureFile.absolutePath)
                // The picture may have been replaced while it was being loaded.
                if (_frame.value.pictureFilename == filename) {
                    _pictureRotation.value = rotation
                    _pictureBitmap.value = bitmap
                }
            }
        }
    }

    private fun getPictureRotation(file: File) =
        try {
            val exifInterface = ExifInterface(file.absolutePath)
            val orientation = exifInterface.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } catch (_: Exception) {
            0f
        }
}
