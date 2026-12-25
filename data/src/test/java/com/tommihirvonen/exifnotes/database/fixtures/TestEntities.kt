package com.tommihirvonen.exifnotes.database.fixtures

import com.google.android.gms.maps.model.LatLng
import com.tommihirvonen.exifnotes.core.entities.AttachmentType
import com.tommihirvonen.exifnotes.core.entities.Camera
import com.tommihirvonen.exifnotes.core.entities.FilmProcess
import com.tommihirvonen.exifnotes.core.entities.FilmStock
import com.tommihirvonen.exifnotes.core.entities.FilmType
import com.tommihirvonen.exifnotes.core.entities.Filter
import com.tommihirvonen.exifnotes.core.entities.Format
import com.tommihirvonen.exifnotes.core.entities.Frame
import com.tommihirvonen.exifnotes.core.entities.Increment
import com.tommihirvonen.exifnotes.core.entities.Label
import com.tommihirvonen.exifnotes.core.entities.Lens
import com.tommihirvonen.exifnotes.core.entities.PartialIncrement
import com.tommihirvonen.exifnotes.core.entities.Roll
import java.time.LocalDateTime

/** Deterministic entity values for data module tests. Override only the fields relevant to a case. */
internal object TestEntities {
    private val dateTime = LocalDateTime.of(2024, 6, 1, 10, 20, 30)

    fun camera(
        id: Long = 0,
        make: String? = "Test Camera Co.",
        model: String? = "Test Camera",
        serialNumber: String? = "CAM-001",
        minShutter: String? = "1/1000",
        maxShutter: String? = "30",
        shutterIncrements: Increment = Increment.Third,
        exposureCompIncrements: PartialIncrement = PartialIncrement.Third,
        format: Format = Format.MM35,
        lens: Lens? = null
    ) = Camera(
        id = id,
        make = make,
        model = model,
        serialNumber = serialNumber,
        minShutter = minShutter,
        maxShutter = maxShutter,
        shutterIncrements = shutterIncrements,
        exposureCompIncrements = exposureCompIncrements,
        format = format,
        lens = lens
    )

    fun fixedLensCamera(
        id: Long = 0,
        make: String? = "Test Camera Co.",
        model: String? = "Test Fixed Lens",
        serialNumber: String? = "CAM-FIXED-001",
        lens: Lens = lens(make = make, model = model, minFocalLength = 38, maxFocalLength = 38),
        minShutter: String? = "1/500",
        maxShutter: String? = "8",
        shutterIncrements: Increment = Increment.Half,
        format: Format = Format.MM35
    ) = camera(
        id = id,
        make = make,
        model = model,
        serialNumber = serialNumber,
        minShutter = minShutter,
        maxShutter = maxShutter,
        shutterIncrements = shutterIncrements,
        format = format,
        lens = lens
    )

    fun lens(
        id: Long = 0,
        make: String? = "Test Lens Co.",
        model: String? = "Test 35mm",
        serialNumber: String? = "LENS-001",
        minAperture: String? = "1.8",
        maxAperture: String? = "16",
        minFocalLength: Int = 35,
        maxFocalLength: Int = 35,
        apertureIncrements: Increment = Increment.Third,
        customApertureValues: List<Float> = listOf(2.2f)
    ) = Lens(
        id = id,
        make = make,
        model = model,
        serialNumber = serialNumber,
        minAperture = minAperture,
        maxAperture = maxAperture,
        minFocalLength = minFocalLength,
        maxFocalLength = maxFocalLength,
        apertureIncrements = apertureIncrements,
        customApertureValues = customApertureValues
    )

    fun filter(
        id: Long = 0,
        make: String? = "Test Filter Co.",
        model: String? = "Test UV",
        type: AttachmentType = AttachmentType.Filter,
        factor: Double = 1.0
    ) = Filter(id = id, make = make, model = model, type = type, factor = factor)

    fun accessory(
        make: String? = "Test Accessory Co.",
        model: String? = "Lens Hood",
        factor: Double = 1.0
    ) = filter(make = make, model = model, type = AttachmentType.Accessory, factor = factor)

    fun teleconverter(
        make: String? = "Test Optics Co.",
        model: String? = "2x Teleconverter",
        factor: Double = 2.0
    ) = filter(make = make, model = model, type = AttachmentType.Teleconverter, factor = factor)

    fun focalReducer(
        make: String? = "Test Optics Co.",
        model: String? = "0.71x Focal Reducer",
        factor: Double = 0.71
    ) = filter(make = make, model = model, type = AttachmentType.FocalReducer, factor = factor)

    fun extensionTube(
        make: String? = "Test Optics Co.",
        model: String? = "12mm Extension Tube",
        extensionMillimeters: Double = 12.0
    ) = filter(
        make = make,
        model = model,
        type = AttachmentType.ExtensionTube,
        factor = extensionMillimeters
    )

    fun filmStock(
        id: Long = 0,
        make: String? = "Test Film Co.",
        model: String? = "Test 100",
        iso: Int = 100,
        type: FilmType = FilmType.BWNegative,
        process: FilmProcess = FilmProcess.BWNegative,
        isPreAdded: Boolean = false
    ) = FilmStock(
        id = id,
        make = make,
        model = model,
        iso = iso,
        type = type,
        process = process,
        isPreAdded = isPreAdded
    )

    fun customFilmStock(
        make: String? = "Custom Film Co.",
        model: String? = "Custom Color 200",
        iso: Int = 200,
        type: FilmType = FilmType.ColorNegative,
        process: FilmProcess = FilmProcess.C41
    ) = filmStock(
        make = make,
        model = model,
        iso = iso,
        type = type,
        process = process,
        isPreAdded = false
    )

    fun roll(
        id: Long = 0,
        name: String? = "Test roll",
        date: LocalDateTime = dateTime,
        unloaded: LocalDateTime? = null,
        developed: LocalDateTime? = null,
        note: String? = "Test roll note",
        camera: Camera? = null,
        filmStock: FilmStock? = null,
        iso: Int = 100,
        pushPull: String? = null,
        format: Format = Format.MM35,
        archived: Boolean = false,
        favorite: Boolean = false,
        labels: List<Label> = emptyList()
    ) = Roll(
        id = id,
        name = name,
        date = date,
        unloaded = unloaded,
        developed = developed,
        note = note,
        camera = camera,
        filmStock = filmStock,
        iso = iso,
        pushPull = pushPull,
        format = format,
        archived = archived,
        favorite = favorite,
        labels = labels
    )

    fun frame(
        rollId: Long = 1,
        id: Long = 0,
        count: Int = 1,
        date: LocalDateTime = dateTime,
        timeZoneId: String? = "Europe/Helsinki",
        utcOffsetSeconds: Int? = 10_800,
        lens: Lens? = null,
        filters: List<Filter> = emptyList(),
        shutter: String? = "1/125",
        aperture: String? = "5.6",
        note: String? = "Test frame",
        location: LatLng? = LatLng(60.1699, 24.9384),
        focalLength: Int = 35,
        exposureComp: String? = null,
        noOfExposures: Int = 1,
        flashUsed: Boolean = false,
        pictureFilename: String? = null
    ) = Frame(
        id = id,
        rollId = rollId,
        count = count,
        date = date,
        timeZoneId = timeZoneId,
        utcOffsetSeconds = utcOffsetSeconds,
        shutter = shutter,
        aperture = aperture,
        note = note,
        location = location,
        focalLength = focalLength,
        exposureComp = exposureComp,
        noOfExposures = noOfExposures,
        flashUsed = flashUsed,
        pictureFilename = pictureFilename,
        lens = lens,
        filters = filters
    )

    fun label(
        id: Long = 0,
        name: String = "Test label",
        rollCount: Int = 0
    ) = Label(id = id, name = name, rollCount = rollCount)
}
