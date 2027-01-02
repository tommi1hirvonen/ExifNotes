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

package com.tommihirvonen.exifnotes.database.demo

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
import com.tommihirvonen.exifnotes.core.entities.LightSource
import com.tommihirvonen.exifnotes.core.entities.PartialIncrement
import com.tommihirvonen.exifnotes.core.entities.Roll
import com.tommihirvonen.exifnotes.database.fixtures.DatabaseTestFixture
import java.time.LocalDateTime

/**
 * Populates a fresh Exif Notes database with a realistic, deterministic demo dataset
 * using the production domain entities and `:data` repositories.
 */
internal object DemoDatabaseSeed {

    private data class GearSet(
        val nikonFm2: Camera,
        val canonA1: Camera,
        val olympus35Rc: Camera,
        val hasselblad500cm: Camera,
        val nikon28: Lens,
        val nikon50: Lens,
        val nikon105: Lens,
        val nikon35to70: Lens,
        val canon24: Lens,
        val canon50: Lens,
        val canon135: Lens,
        val hasselblad80: Lens,
        val bwUv: Filter,
        val hoyaCpl52: Filter,
        val hoyaCpl62: Filter,
        val bwYellow: Filter,
        val hoyaNd8: Filter,
        val olympusSkylight: Filter,
        val hasselbladYellow: Filter,
        val nikonHood: Filter,
        val nikonTc201: Filter,
        val focalReducer: Filter,
        val extensionTube: Filter
    )

    private data class Waypoint(
        val lat: Double,
        val lng: Double,
        val address: String?,
        val note: String? = null
    )

    fun seed(fixture: DatabaseTestFixture) {
        val gear = seedGear(fixture)
        val labels = seedLabels(fixture)
        val customVision3 = seedCustomFilmStock(fixture)

        val hp5 = requirePreAddedStock(fixture, "ILFORD", "HP5 PLUS")
        val gold200 = requirePreAddedStock(fixture, "Kodak", "Gold 200")
        val velvia50 = requirePreAddedStock(fixture, "Fujifilm", "Velvia 50")
        val portra400 = requirePreAddedStock(fixture, "Kodak", "Professional Portra 400")
        val cinestill800t = requirePreAddedStock(fixture, "CineStill", "Xpro C-41 800 Tungsten (800T)")
        val delta100 = requirePreAddedStock(fixture, "ILFORD", "Delta 100 Professional")

        seedHelsinkiStreetWalk(fixture, gear, labels, hp5)
        seedStockholmWeekend(fixture, gear, labels, gold200)
        seedRepovesiNationalPark(fixture, gear, labels, velvia50)
        seedBerlinDay(fixture, gear, labels, portra400)
        seedBerlinNight(fixture, gear, labels, cinestill800t)
        seedHelsinkiAutumn(fixture, gear, labels, customVision3)
        seedSuomenlinnaMediumFormat(fixture, gear, labels, delta100)
    }

    private fun seedGear(fixture: DatabaseTestFixture): GearSet {
        val nikonFm2 = fixture.cameraRepository.addCamera(
            Camera(
                make = "Nikon",
                model = "FM2",
                serialNumber = "N 7482913",
                minShutter = "1/4000",
                maxShutter = "1\"",
                shutterIncrements = Increment.Full,
                exposureCompIncrements = PartialIncrement.Third,
                format = Format.MM35
            )
        )
        val canonA1 = fixture.cameraRepository.addCamera(
            Camera(
                make = "Canon",
                model = "A-1",
                serialNumber = "1498302",
                minShutter = "1/1000",
                maxShutter = "30\"",
                shutterIncrements = Increment.Half,
                exposureCompIncrements = PartialIncrement.Third,
                format = Format.MM35
            )
        )
        fixture.cameraRepository.addCamera(
            Camera(
                make = "Olympus",
                model = "XA",
                serialNumber = "428175",
                minShutter = "1/500",
                maxShutter = "10\"",
                shutterIncrements = Increment.Third,
                exposureCompIncrements = PartialIncrement.Third,
                format = Format.MM35,
                lens = Lens(
                    minAperture = "22",
                    maxAperture = "2.8",
                    minFocalLength = 35,
                    maxFocalLength = 35,
                    apertureIncrements = Increment.Third
                )
            )
        )
        val hasselblad500cm = fixture.cameraRepository.addCamera(
            Camera(
                make = "Hasselblad",
                model = "500C/M",
                serialNumber = "UI 129482",
                minShutter = "1/500",
                maxShutter = "1\"",
                shutterIncrements = Increment.Full,
                exposureCompIncrements = PartialIncrement.Third,
                format = Format.MediumFormat66
            )
        )
        val olympus35Rc = fixture.cameraRepository.addCamera(
            Camera(
                make = "Olympus",
                model = "35 RC",
                minShutter = "1/500",
                maxShutter = "1/15",
                shutterIncrements = Increment.Full,
                format = Format.MM35,
                lens = Lens(
                    minAperture = "22",
                    maxAperture = "2.8",
                    minFocalLength = 42,
                    maxFocalLength = 42,
                    apertureIncrements = Increment.Half,
                    threadSize = 43.5
                )
            )
        )

        // Nikon F-mount lenses
        val nikon28 = fixture.lensRepository.addLens(
            Lens(
                make = "Nikon",
                model = "Nikkor 28mm f/2.8 AI-S",
                serialNumber = "624918",
                minAperture = "22",
                maxAperture = "2.8",
                minFocalLength = 28,
                maxFocalLength = 28,
                apertureIncrements = Increment.Full,
                threadSize = 52.0
            )
        )
        val nikon50 = fixture.lensRepository.addLens(
            Lens(
                make = "Nikon",
                model = "Nikkor 50mm f/1.4 AI-S",
                serialNumber = "5390112",
                minAperture = "16",
                maxAperture = "1.4",
                minFocalLength = 50,
                maxFocalLength = 50,
                apertureIncrements = Increment.Full,
                threadSize = 52.0
            )
        )
        val nikon105 = fixture.lensRepository.addLens(
            Lens(
                make = "Nikon",
                model = "Nikkor 105mm f/2.5 AI-S",
                serialNumber = "918204",
                minAperture = "32",
                maxAperture = "2.5",
                minFocalLength = 105,
                maxFocalLength = 105,
                apertureIncrements = Increment.Third,
                threadSize = 52.0
            )
        )
        val nikon35to70 = fixture.lensRepository.addLens(
            Lens(
                make = "Nikon",
                model = "Zoom-Nikkor 35-70mm f/3.5 AI-S Macro",
                serialNumber = "827341",
                minAperture = "22",
                maxAperture = "3.5",
                minFocalLength = 35,
                maxFocalLength = 70,
                apertureIncrements = Increment.Half,
                threadSize = 62.0
            )
        )

        // Canon FD-mount lenses
        val canon24 = fixture.lensRepository.addLens(
            Lens(
                make = "Canon",
                model = "New FD 24mm f/2.8",
                serialNumber = "841092",
                minAperture = "22",
                maxAperture = "2.8",
                minFocalLength = 24,
                maxFocalLength = 24,
                apertureIncrements = Increment.Half,
                threadSize = 52.0
            )
        )
        val canon50 = fixture.lensRepository.addLens(
            Lens(
                make = "Canon",
                model = "New FD 50mm f/1.8",
                serialNumber = "3104821",
                minAperture = "16",
                maxAperture = "1.8",
                minFocalLength = 50,
                maxFocalLength = 50,
                apertureIncrements = Increment.Half,
                customApertureValues = listOf(2.2f),
                threadSize = 52.0
            )
        )
        val canon135 = fixture.lensRepository.addLens(
            Lens(
                make = "Canon",
                model = "New FD 135mm f/2.8",
                serialNumber = "502914",
                minAperture = "32",
                maxAperture = "2.8",
                minFocalLength = 135,
                maxFocalLength = 135,
                apertureIncrements = Increment.Half,
                threadSize = 52.0
            )
        )

        // The Planar C takes Bay 50 bayonet filters.
        val hasselblad80 = fixture.lensRepository.addLens(
            Lens(
                make = "Carl Zeiss",
                model = "Planar 80mm f/2.8 C",
                serialNumber = "6034921",
                minAperture = "22",
                maxAperture = "2.8",
                minFocalLength = 80,
                maxFocalLength = 80,
                apertureIncrements = Increment.Full
            )
        )

        // Camera <-> Lens links
        listOf(nikon28, nikon50, nikon105, nikon35to70).forEach {
            fixture.cameraLensRepository.addCameraLensLink(nikonFm2, it)
        }
        listOf(canon24, canon50, canon135).forEach {
            fixture.cameraLensRepository.addCameraLensLink(canonA1, it)
        }
        fixture.cameraLensRepository.addCameraLensLink(hasselblad500cm, hasselblad80)

        // Filters & accessories covering all AttachmentType variants
        val bwUv = fixture.filterRepository.addFilter(
            Filter(make = "B+W", model = "010 UV-Haze", threadSize = 52.0)
        )
        val hoyaCpl52 = fixture.filterRepository.addFilter(
            Filter(make = "Hoya", model = "Circular Polarizer", threadSize = 52.0)
        )
        val hoyaCpl62 = fixture.filterRepository.addFilter(
            Filter(make = "Hoya", model = "Circular Polarizer", threadSize = 62.0)
        )
        val bwYellow = fixture.filterRepository.addFilter(
            Filter(make = "B+W", model = "022 Yellow #8", threadSize = 52.0)
        )
        val hoyaNd8 = fixture.filterRepository.addFilter(
            Filter(make = "Hoya", model = "ND8 (3-stop)", threadSize = 62.0)
        )
        val olympusSkylight = fixture.filterRepository.addFilter(
            Filter(make = "Olympus", model = "Skylight 1A", threadSize = 43.5)
        )
        val hasselbladYellow = fixture.filterRepository.addFilter(
            Filter(make = "Hasselblad", model = "Bay 50 Yellow 1.5×")
        )
        val nikonHood = fixture.filterRepository.addFilter(
            Filter(make = "Nikon", model = "HN-1 Metal Lens Hood", type = AttachmentType.Accessory, factor = 1.0)
        )
        val nikonTc201 = fixture.filterRepository.addFilter(
            Filter(make = "Nikon", model = "TC-201 2x Teleconverter", type = AttachmentType.Teleconverter, factor = 2.0)
        )
        val focalReducer = fixture.filterRepository.addFilter(
            Filter(make = "Metabones", model = "0.71x Speed Booster", type = AttachmentType.FocalReducer, factor = 0.71)
        )
        val extensionTube = fixture.filterRepository.addFilter(
            Filter(make = "Nikon", model = "PK-12 12mm Extension Tube", type = AttachmentType.ExtensionTube, factor = 12.0)
        )

        // Lens <-> Filter/Accessory links
        listOf(nikon28, nikon50, nikon105, canon24, canon50).forEach {
            fixture.lensFilterRepository.addLensFilterLink(bwUv, it)
        }
        listOf(nikon28, canon24, canon50, canon135).forEach {
            fixture.lensFilterRepository.addLensFilterLink(hoyaCpl52, it)
        }
        listOf(nikon28, nikon50, nikon105).forEach {
            fixture.lensFilterRepository.addLensFilterLink(bwYellow, it)
        }
        fixture.lensFilterRepository.addLensFilterLink(hoyaCpl62, nikon35to70)
        fixture.lensFilterRepository.addLensFilterLink(hoyaNd8, nikon35to70)
        fixture.lensFilterRepository.addLensFilterLink(olympusSkylight, requireNotNull(olympus35Rc.lens))
        fixture.lensFilterRepository.addLensFilterLink(hasselbladYellow, hasselblad80)
        fixture.lensFilterRepository.addLensFilterLink(nikonHood, nikon28)
        fixture.lensFilterRepository.addLensFilterLink(nikonTc201, nikon105)
        fixture.lensFilterRepository.addLensFilterLink(focalReducer, canon50)
        fixture.lensFilterRepository.addLensFilterLink(extensionTube, nikon50)
        fixture.lensFilterRepository.addLensFilterLink(extensionTube, nikon105)

        return GearSet(
            nikonFm2 = nikonFm2,
            canonA1 = canonA1,
            olympus35Rc = olympus35Rc,
            hasselblad500cm = hasselblad500cm,
            nikon28 = nikon28,
            nikon50 = nikon50,
            nikon105 = nikon105,
            nikon35to70 = nikon35to70,
            canon24 = canon24,
            canon50 = canon50,
            canon135 = canon135,
            hasselblad80 = hasselblad80,
            bwUv = bwUv,
            hoyaCpl52 = hoyaCpl52,
            hoyaCpl62 = hoyaCpl62,
            bwYellow = bwYellow,
            hoyaNd8 = hoyaNd8,
            olympusSkylight = olympusSkylight,
            hasselbladYellow = hasselbladYellow,
            nikonHood = nikonHood,
            nikonTc201 = nikonTc201,
            focalReducer = focalReducer,
            extensionTube = extensionTube
        )
    }

    private fun seedLabels(fixture: DatabaseTestFixture): Map<String, Label> {
        val names = listOf(
            "Street", "Travel", "Nature", "Architecture", "Night", "B&W", "Color", "Slide"
        )
        return names.associateWith { name -> fixture.labelRepository.addLabel(Label(name = name)) }
    }

    private fun seedCustomFilmStock(fixture: DatabaseTestFixture): FilmStock =
        fixture.filmStockRepository.addFilmStock(
            FilmStock(
                make = "Helsinki Lab",
                model = "Re-spooled Vision3 250D",
                iso = 250,
                type = FilmType.MotionPictureColorNegative,
                process = FilmProcess.ECN2,
                isPreAdded = false
            )
        )

    private fun requirePreAddedStock(
        fixture: DatabaseTestFixture,
        make: String,
        model: String
    ): FilmStock = fixture.filmStockRepository.filmStocks.firstOrNull {
        it.make == make && it.model == model
    } ?: error("Expected pre-added film stock not found: $make $model")

    private fun seedHelsinkiStreetWalk(
        fixture: DatabaseTestFixture,
        gear: GearSet,
        labels: Map<String, Label>,
        stock: FilmStock
    ) {
        val start = LocalDateTime.of(2025, 5, 17, 9, 40, 0)
        val roll = fixture.rollRepository.addRoll(
            Roll(
                name = "Helsinki Street Walk",
                date = start,
                note = "Pushed +1 stop for crisp street contrast. Developed in Rodinal 1+50.",
                camera = gear.nikonFm2,
                filmStock = stock,
                iso = 800,
                pushPull = "+1",
                format = Format.MM35,
                archived = false,
                favorite = true,
                labels = listOfNotNull(labels["Street"], labels["B&W"])
            )
        )
        val waypoints = listOf(
            Waypoint(60.1719, 24.9414, "Helsinki Central Station, Kaivokatu 1, Helsinki", "Morning light on the granite façade"),
            Waypoint(60.1704, 24.9522, "Senate Square, Helsinki", "Long shadows across the steps"),
            Waypoint(60.1681, 24.9537, "Market Square, Eteläranta, Helsinki", "Coffee stall steam against the sea"),
            Waypoint(60.1674, 24.9478, "Esplanadi Park, Helsinki", "Couple walking past the lime trees"),
            Waypoint(60.1652, 24.9389, "Bulevardi, Helsinki", "Tram 6 approaching through trees"),
            Waypoint(60.1628, 24.9301, "Hietalahti Market Hall, Helsinki", "Cyclist passing brick warehouse"),
            Waypoint(60.1583, 24.9395, "Punavuori, Iso Roobertinkatu, Helsinki", "Storefront reflection"),
            Waypoint(60.1566, 24.9461, "Ullanlinna, Tehtaankatu, Helsinki", "Art Nouveau doorway"),
            Waypoint(60.1605, 24.9554, "Kaivopuisto, Helsinki", "Windy afternoon by the shoreline"),
            Waypoint(60.1795, 24.9497, "Kallio, Helsinginkatu, Helsinki", "Neon sign waking up early")
        )
        val shutters = listOf("1/500", "1/250", "1/1000", "1/125", "1/500", "1/250", "1/60")
        val apertures = listOf("5.6", "8", "4.0", "11", "2.8", "5.6", "8")
        val lights = listOf(
            LightSource.Sunny,
            LightSource.Daylight,
            LightSource.Cloudy,
            LightSource.Shade,
            LightSource.Sunny
        )
        for (i in 1..37) {
            val wp = waypoints[(i - 1) % waypoints.size]
            val jitter = ((i - 1) / waypoints.size) * 0.00045
            val lens = when {
                i == 12 -> gear.nikon28
                i % 5 == 0 -> gear.nikon105
                i % 2 == 0 -> gear.nikon50
                else -> gear.nikon28
            }
            val filters = when {
                i == 12 -> listOf(gear.bwYellow, gear.nikonHood)
                i % 3 == 0 -> listOf(gear.bwYellow)
                i % 7 == 0 -> listOf(gear.bwUv)
                else -> emptyList()
            }
            val isDoubleExposure = i == 19
            fixture.frameRepository.addFrame(
                Frame(
                    rollId = roll.id,
                    count = i,
                    date = start.plusMinutes(i * 6L),
                    timeZoneId = "Europe/Helsinki",
                    utcOffsetSeconds = 10_800,
                    shutter = shutters[(i - 1) % shutters.size],
                    aperture = apertures[(i - 1) % apertures.size],
                    note = when {
                        isDoubleExposure -> "Intentional double exposure: tram window + cathedral"
                        i % 4 == 0 -> null
                        else -> wp.note
                    },
                    location = LatLng(wp.lat + jitter, wp.lng - jitter * 0.6),
                    formattedAddress = if (i % 9 == 0) null else wp.address,
                    focalLength = lens.minFocalLength,
                    exposureComp = if (i % 6 == 0) "+1/3" else null,
                    noOfExposures = if (isDoubleExposure) 2 else 1,
                    flashUsed = false,
                    lightSource = lights[(i - 1) % lights.size],
                    lens = lens,
                    filters = filters
                )
            )
        }
    }

    private fun seedStockholmWeekend(
        fixture: DatabaseTestFixture,
        gear: GearSet,
        labels: Map<String, Label>,
        stock: FilmStock
    ) {
        val start = LocalDateTime.of(2025, 6, 13, 14, 0, 0)
        val roll = fixture.rollRepository.addRoll(
            Roll(
                name = "Stockholm Weekend",
                date = start,
                unloaded = start.plusDays(2).plusHours(6),
                developed = start.plusDays(8),
                note = "Sunny summer weekend across Gamla Stan, Djurgården, and Södermalm.",
                camera = gear.canonA1,
                filmStock = stock,
                iso = 200,
                format = Format.MM35,
                archived = true,
                favorite = false,
                labels = listOfNotNull(labels["Travel"], labels["Color"])
            )
        )
        val waypoints = listOf(
            Waypoint(59.3251, 18.0711, "Stortorget, Gamla Stan, Stockholm", "Warm ochre façades in afternoon sun"),
            Waypoint(59.3268, 18.0717, "Kungliga Slottet, Stockholm", "Courtyard symmetry"),
            Waypoint(59.3293, 18.0686, "Strömbron, Stockholm", "Ferry wake sparkling on water"),
            Waypoint(59.3275, 18.0914, "Strandvägen, Stockholm", "Vintage tram passing waterfront"),
            Waypoint(59.3253, 18.1030, "Djurgården, Stockholm", "Wooden bridge over the canal"),
            Waypoint(59.3204, 18.0604, "Monteliusvägen, Södermalm, Stockholm", "Golden hour skyline panorama"),
            Waypoint(59.3175, 18.0734, "Katarinahissen, Slussen, Stockholm", "Harbor cranes at sunset"),
            Waypoint(59.3144, 18.0819, "Götgatan, Södermalm, Stockholm", "Café terrace under awnings")
        )
        val shutters = listOf("1/500", "1/250", "1/350", "1/125", "1/1000", "1/180")
        val apertures = listOf("8", "5.6", "4.0", "11", "2.8", "5.6")
        for (i in 1..36) {
            val wp = waypoints[(i - 1) % waypoints.size]
            val jitter = ((i - 1) / waypoints.size) * 0.0004
            val lens = when {
                i % 6 == 0 -> gear.canon135
                i % 3 == 0 -> gear.canon24
                else -> gear.canon50
            }
            val filters = when {
                i % 5 == 0 -> listOf(gear.hoyaCpl52)
                i == 14 -> listOf(gear.focalReducer)
                else -> emptyList()
            }
            val aperture = if (i == 14) "2.2" else apertures[(i - 1) % apertures.size]
            fixture.frameRepository.addFrame(
                Frame(
                    rollId = roll.id,
                    count = i,
                    date = start.plusHours((i - 1) / 3L).plusMinutes(((i - 1) % 3) * 18L),
                    timeZoneId = "Europe/Stockholm",
                    utcOffsetSeconds = 7_200,
                    shutter = shutters[(i - 1) % shutters.size],
                    aperture = aperture,
                    note = if (i == 14) "Testing 0.71x speed booster + custom f/2.2 aperture" else wp.note,
                    location = LatLng(wp.lat + jitter, wp.lng + jitter * 0.5),
                    formattedAddress = wp.address,
                    focalLength = lens.minFocalLength,
                    exposureComp = when {
                        i % 8 == 0 -> "+2/3"
                        i % 11 == 0 -> "-1/3"
                        else -> null
                    },
                    noOfExposures = 1,
                    flashUsed = false,
                    lightSource = if (i in 28..36) LightSource.Sunny else LightSource.Daylight,
                    lens = lens,
                    filters = filters
                )
            )
        }
    }

    private fun seedRepovesiNationalPark(
        fixture: DatabaseTestFixture,
        gear: GearSet,
        labels: Map<String, Label>,
        stock: FilmStock
    ) {
        val start = LocalDateTime.of(2025, 8, 9, 8, 15, 0)
        val roll = fixture.rollRepository.addRoll(
            Roll(
                name = "Repovesi National Park",
                date = start,
                unloaded = start.plusDays(1).plusHours(9),
                developed = start.plusDays(12),
                note = "Overnight hike on Ketunlenkki trail. Metered carefully for slide latitude.",
                camera = gear.nikonFm2,
                filmStock = stock,
                iso = 50,
                format = Format.MM35,
                archived = true,
                favorite = true,
                labels = listOfNotNull(labels["Nature"], labels["Color"], labels["Slide"])
            )
        )
        val waypoints = listOf(
            Waypoint(61.1862, 26.8674, "Lapinsalmi Suspension Bridge, Repovesi", "Mist lifting above the suspension bridge"),
            Waypoint(61.1889, 26.8548, "Katajavuori Lookout, Repovesi", "Wide granite ridge overlooking the lake"),
            Waypoint(61.1835, 26.8891, "Olhavanvuori Cliff, Repovesi", "Vertical granite wall reflected in calm water"),
            Waypoint(61.1792, 26.8765, "Ketunlossi Ferry Crossing, Repovesi", "Hand-pulled cable ferry at dawn"),
            Waypoint(61.1818, 26.8462, "Kuutinlahti Bay, Repovesi", "Still pine shoreline"),
            Waypoint(61.1903, 26.8620, "Kapiavesi Forest Trail, Repovesi", "Sunbeams through mossy spruce trees")
        )
        val zoomFocalLengths = listOf(35, 42, 50, 58, 70)
        for (i in 1..36) {
            val wp = waypoints[(i - 1) % waypoints.size]
            val jitter = ((i - 1) / waypoints.size) * 0.0007
            val isMacro = i in listOf(10, 22)
            val isTelephoto = i in listOf(15, 29)
            val isLongExposure = i in listOf(4, 24)
            val lens = when {
                isMacro -> gear.nikon50
                isTelephoto -> gear.nikon105
                isLongExposure || i % 3 == 0 -> gear.nikon35to70
                else -> gear.nikon28
            }
            val focalLength = if (lens.id == gear.nikon35to70.id) {
                zoomFocalLengths[i % zoomFocalLengths.size]
            } else {
                lens.minFocalLength
            }
            val filters = when {
                isMacro -> listOf(gear.extensionTube)
                isTelephoto -> listOf(gear.nikonTc201)
                isLongExposure -> listOf(gear.hoyaNd8, gear.hoyaCpl62)
                i % 4 == 0 -> listOf(if (lens == gear.nikon35to70) gear.hoyaCpl62 else gear.hoyaCpl52)
                else -> emptyList()
            }
            fixture.frameRepository.addFrame(
                Frame(
                    rollId = roll.id,
                    count = i,
                    date = start.plusMinutes(i * 19L),
                    timeZoneId = "Europe/Helsinki",
                    utcOffsetSeconds = 10_800,
                    shutter = when {
                        isLongExposure -> "2\""
                        isTelephoto -> "1/250"
                        else -> listOf("1/125", "1/60", "1/250", "1/30")[i % 4]
                    },
                    aperture = when {
                        isLongExposure -> "16"
                        isMacro -> "5.6"
                        else -> listOf("8", "11", "5.6", "4.0")[i % 4]
                    },
                    note = when {
                        isMacro -> "Close-up of dew on reindeer moss with 12mm extension tube"
                        isTelephoto -> "Loon across the bay with 2x teleconverter"
                        isLongExposure -> "Silky water on tripod with ND8 + CPL"
                        else -> wp.note
                    },
                    location = LatLng(wp.lat + jitter, wp.lng - jitter * 0.8),
                    formattedAddress = wp.address,
                    focalLength = focalLength,
                    exposureComp = if (i % 7 == 0) "-1/3" else null,
                    noOfExposures = 1,
                    flashUsed = false,
                    lightSource = when {
                        i % 5 == 0 -> LightSource.Cloudy
                        i % 3 == 0 -> LightSource.Shade
                        else -> LightSource.Daylight
                    },
                    lens = lens,
                    filters = filters
                )
            )
        }
    }

    private fun seedBerlinDay(
        fixture: DatabaseTestFixture,
        gear: GearSet,
        labels: Map<String, Label>,
        stock: FilmStock
    ) {
        val start = LocalDateTime.of(2025, 9, 19, 10, 0, 0)
        val roll = fixture.rollRepository.addRoll(
            Roll(
                name = "Berlin Long Weekend – Day",
                date = start,
                unloaded = start.plusDays(2).plusHours(5),
                developed = start.plusDays(9),
                note = "Architecture and river walks across Mitte, Kreuzberg, and Charlottenburg.",
                camera = gear.canonA1,
                filmStock = stock,
                iso = 400,
                format = Format.MM35,
                archived = true,
                favorite = false,
                labels = listOfNotNull(labels["Travel"], labels["Architecture"], labels["Color"])
            )
        )
        val waypoints = listOf(
            Waypoint(52.5163, 13.3777, "Brandenburg Gate, Pariser Platz, Berlin", "Clean symmetry before the crowds"),
            Waypoint(52.5186, 13.3762, "Reichstag Building, Berlin", "Glass dome catching high clouds"),
            Waypoint(52.5170, 13.4019, "Museum Island, Berlin", "Colonnade shadows across stone"),
            Waypoint(52.5219, 13.4132, "Alexanderplatz, Berlin", "Brutalist angles near Fernsehturm"),
            Waypoint(52.5015, 13.4450, "Oberbaum Bridge, Berlin", "Red brick towers over the Spree"),
            Waypoint(52.5050, 13.4397, "East Side Gallery, Berlin", "Mural colors in soft overcast light"),
            Waypoint(52.5145, 13.3501, "Victory Column, Tiergarten, Berlin", "Tree-lined avenue perspective"),
            Waypoint(52.4937, 13.4216, "Landwehr Canal, Kreuzberg, Berlin", "Autumn reflections along the bank")
        )
        for (i in 1..37) {
            val wp = waypoints[(i - 1) % waypoints.size]
            val jitter = ((i - 1) / waypoints.size) * 0.0005
            val lens = when {
                i % 4 == 0 -> gear.canon24
                i % 7 == 0 -> gear.canon135
                else -> gear.canon50
            }
            val isTriple = i == 27
            fixture.frameRepository.addFrame(
                Frame(
                    rollId = roll.id,
                    count = i,
                    date = start.plusHours((i - 1) / 3L).plusMinutes(((i - 1) % 3) * 17L),
                    timeZoneId = "Europe/Berlin",
                    utcOffsetSeconds = 7_200,
                    shutter = listOf("1/500", "1/250", "1/1000", "1/180", "1/350")[i % 5],
                    aperture = listOf("5.6", "8", "4.0", "11", "2.8")[i % 5],
                    note = if (isTriple) "Three-layer architectural double/triple exposure" else wp.note,
                    location = LatLng(wp.lat - jitter, wp.lng + jitter),
                    formattedAddress = wp.address,
                    focalLength = lens.minFocalLength,
                    exposureComp = if (i % 5 == 0) "+1/3" else null,
                    noOfExposures = if (isTriple) 3 else 1,
                    flashUsed = false,
                    lightSource = if (i % 3 == 0) LightSource.Cloudy else LightSource.Daylight,
                    lens = lens,
                    filters = if (i % 6 == 0) listOf(gear.hoyaCpl52) else emptyList()
                )
            )
        }
    }

    private fun seedBerlinNight(
        fixture: DatabaseTestFixture,
        gear: GearSet,
        labels: Map<String, Label>,
        stock: FilmStock
    ) {
        val start = LocalDateTime.of(2025, 9, 20, 20, 30, 0)
        val roll = fixture.rollRepository.addRoll(
            Roll(
                name = "Berlin Long Weekend – Night",
                date = start,
                unloaded = start.plusDays(1).plusHours(2),
                note = "Night walk with the Olympus 35 RC. Waiting to send for ECN-2 lab.",
                camera = gear.olympus35Rc,
                filmStock = stock,
                iso = 800,
                format = Format.MM35,
                archived = false,
                favorite = true,
                labels = listOfNotNull(labels["Travel"], labels["Night"], labels["Street"], labels["Color"])
            )
        )
        val waypoints = listOf(
            Waypoint(52.5234, 13.4009, "Hackescher Markt, Berlin", "Neon reflections after light rain"),
            Waypoint(52.5260, 13.3946, "Oranienburger Straße, Berlin", "Warm halation around streetlamps"),
            Waypoint(52.5003, 13.4239, "Kottbusser Tor, Berlin", "Elevated U-Bahn station glow"),
            Waypoint(52.4991, 13.4184, "Oranienstraße, Kreuzberg, Berlin", "Late-night bakery window"),
            Waypoint(52.5200, 13.4095, "Marx-Engels-Forum, Berlin", "Wet cobblestones mirroring the tower"),
            Waypoint(52.5177, 13.3890, "Friedrichstraße Station, Berlin", "Headlights streaking under the bridge")
        )
        val lens = requireNotNull(gear.olympus35Rc.lens)
        val shutters = listOf("1/15", "1/30", "1/15", "B", "1/60", "1/30", "B")
        val apertures = listOf("2.8", "2.8", "4.0", "2.8", "5.6", "2.8", "8")
        for (i in 1..36) {
            val wp = waypoints[(i - 1) % waypoints.size]
            val jitter = ((i - 1) / waypoints.size) * 0.00035
            val flash = i in listOf(7, 18, 29)
            val light = when {
                flash -> LightSource.Flash
                i % 3 == 0 -> LightSource.Fluorescent
                i % 5 == 0 -> LightSource.Unknown
                else -> LightSource.Tungsten
            }
            fixture.frameRepository.addFrame(
                Frame(
                    rollId = roll.id,
                    count = i,
                    date = start.plusMinutes(i * 4L),
                    timeZoneId = "Europe/Berlin",
                    utcOffsetSeconds = 7_200,
                    shutter = if (flash) "1/60" else shutters[(i - 1) % shutters.size],
                    aperture = apertures[(i - 1) % apertures.size],
                    note = if (flash) "Fill flash portrait of friend outside café" else wp.note,
                    location = LatLng(wp.lat + jitter * 0.7, wp.lng + jitter),
                    formattedAddress = if (i % 10 == 0) null else wp.address,
                    focalLength = lens.minFocalLength,
                    exposureComp = if (i % 8 == 0) "+1 1/3" else null,
                    noOfExposures = 1,
                    flashUsed = flash,
                    lightSource = light,
                    lens = lens,
                    filters = if (i % 4 == 0) listOf(gear.olympusSkylight) else emptyList()
                )
            )
        }
    }

    private fun seedHelsinkiAutumn(
        fixture: DatabaseTestFixture,
        gear: GearSet,
        labels: Map<String, Label>,
        customStock: FilmStock
    ) {
        val start = LocalDateTime.of(2025, 10, 28, 15, 20, 0)
        val roll = fixture.rollRepository.addRoll(
            Roll(
                name = "Helsinki Autumn (In Progress)",
                date = start,
                note = "Testing local lab re-spooled Vision3 250D with remjet removed.",
                camera = gear.canonA1,
                filmStock = customStock,
                iso = 250,
                format = Format.MM35,
                archived = false,
                favorite = false,
                labels = listOfNotNull(labels["Street"], labels["Color"])
            )
        )
        val waypoints = listOf(
            Waypoint(60.1756, 24.9342, "Töölönlahti Bay, Helsinki", "Birch leaves drifting across the path"),
            Waypoint(60.1763, 24.9290, "Finlandia Hall, Helsinki", "Low autumn sun grazing white marble"),
            Waypoint(60.1802, 24.9265, "Hesperia Park, Helsinki", "Overcast walkway with benches"),
            Waypoint(60.1710, 24.9247, "Etu-Töölö, Museokatu, Helsinki", "Warm yellow apartment block")
        )
        val samplePictures = mapOf(
            1 to "demo-helsinki-autumn-01.jpg",
            2 to "demo-helsinki-autumn-02.jpg",
            3 to "demo-helsinki-autumn-03.jpg",
            4 to "demo-helsinki-autumn-04.jpg"
        )
        for (i in 1..12) {
            val wp = waypoints[(i - 1) % waypoints.size]
            val jitter = ((i - 1) / waypoints.size) * 0.0004
            val lens = if (i % 2 == 0) gear.canon50 else gear.canon24
            fixture.frameRepository.addFrame(
                Frame(
                    rollId = roll.id,
                    count = i,
                    date = start.plusDays((i - 1) / 3L).plusMinutes(i * 11L),
                    timeZoneId = "Europe/Helsinki",
                    utcOffsetSeconds = 7_200,
                    shutter = listOf("1/125", "1/250", "1/60", "1/180")[i % 4],
                    aperture = listOf("4.0", "5.6", "2.8", "8")[i % 4],
                    note = wp.note,
                    location = LatLng(wp.lat + jitter, wp.lng - jitter),
                    formattedAddress = wp.address,
                    focalLength = lens.minFocalLength,
                    noOfExposures = 1,
                    flashUsed = false,
                    pictureFilename = samplePictures[i],
                    lightSource = if (i % 2 == 0) LightSource.Cloudy else LightSource.Daylight,
                    lens = lens,
                    filters = if (i == 5) listOf(gear.hoyaCpl52) else emptyList()
                )
            )
        }
    }

    private fun seedSuomenlinnaMediumFormat(
        fixture: DatabaseTestFixture,
        gear: GearSet,
        labels: Map<String, Label>,
        stock: FilmStock
    ) {
        val start = LocalDateTime.of(2025, 7, 5, 13, 0, 0)
        val roll = fixture.rollRepository.addRoll(
            Roll(
                name = "Suomenlinna Afternoon",
                date = start,
                unloaded = start.plusHours(5),
                developed = start.plusDays(4),
                note = "12-exposure 6×6 square roll. Developed in Ilfotec DD-X 1+4.",
                camera = gear.hasselblad500cm,
                filmStock = stock,
                iso = 100,
                format = Format.MediumFormat66,
                archived = true,
                favorite = false,
                labels = listOfNotNull(labels["Nature"], labels["Architecture"], labels["B&W"])
            )
        )
        val waypoints = listOf(
            Waypoint(60.1483, 24.9854, "Suomenlinna Jetty, Helsinki", "Ferry bow approaching the pier"),
            Waypoint(60.1454, 24.9885, "Susisaari Fortress Walls, Suomenlinna", "Sea breeze across wild grass"),
            Waypoint(60.1423, 24.9845, "King's Gate, Suomenlinna", "Granite archway framed square"),
            Waypoint(60.1449, 24.9810, "Suomenlinna Dry Dock, Helsinki", "Classic wooden hulls resting in dock")
        )
        for (i in 1..12) {
            val wp = waypoints[(i - 1) % waypoints.size]
            val jitter = ((i - 1) / waypoints.size) * 0.0005
            fixture.frameRepository.addFrame(
                Frame(
                    rollId = roll.id,
                    count = i,
                    date = start.plusMinutes(i * 18L),
                    timeZoneId = "Europe/Helsinki",
                    utcOffsetSeconds = 10_800,
                    shutter = listOf("1/250", "1/125", "1/500", "1/60")[i % 4],
                    aperture = listOf("8", "11", "5.6", "16")[i % 4],
                    note = wp.note,
                    location = LatLng(wp.lat - jitter, wp.lng + jitter),
                    formattedAddress = wp.address,
                    focalLength = 80,
                    noOfExposures = 1,
                    flashUsed = false,
                    lightSource = if (i % 3 == 0) LightSource.Sunny else LightSource.Daylight,
                    lens = gear.hasselblad80,
                    filters = if (i % 2 == 0) listOf(gear.hasselbladYellow) else emptyList()
                )
            )
        }
    }
}
