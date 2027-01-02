package com.tommihirvonen.exifnotes.database.repositories

import android.content.Context
import com.tommihirvonen.exifnotes.core.entities.Format
import com.tommihirvonen.exifnotes.core.entities.Increment
import com.tommihirvonen.exifnotes.core.entities.PartialIncrement
import com.tommihirvonen.exifnotes.database.fixtures.DatabaseTestFixture
import com.tommihirvonen.exifnotes.database.fixtures.TestEntities
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CameraRepositoryTest {
    private lateinit var context: Context
    private var fixture: DatabaseTestFixture? = null

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.deleteDatabase("filmnotes.db")
    }

    @After
    fun tearDown() {
        fixture?.close()
        context.deleteDatabase("filmnotes.db")
    }

    @Test
    fun fixed_lens_camera_add_get_update_and_removal_round_trip() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val added = testFixture.cameraRepository.addCamera(
            TestEntities.fixedLensCamera(
                make = "Contax",
                model = "T2",
                minShutter = "1/500",
                maxShutter = "8",
                shutterIncrements = Increment.Half,
                format = Format.MM35
            )
        )

        assertTrue(added.id > 0)
        assertTrue((added.lens?.id ?: 0L) > 0L)
        val loaded = testFixture.cameraRepository.getCamera(added.id)
        assertEquals("Contax", loaded?.make)
        assertEquals("T2", loaded?.model)
        assertEquals("1/500", loaded?.minShutter)
        assertEquals("8", loaded?.maxShutter)
        assertEquals(Increment.Half, loaded?.shutterIncrements)
        assertEquals(Format.MM35, loaded?.format)
        assertEquals("Contax", loaded?.lens?.make)
        assertEquals("T2", loaded?.lens?.model)
        assertEquals(38, loaded?.lens?.minFocalLength)

        val updated = loaded!!.copy(
            make = "Updated Contax",
            model = "T2 Revised",
            maxShutter = "16",
            lens = loaded.lens!!.copy(minAperture = "2.0", customApertureValues = listOf(2.8f))
        )
        val updateResult = testFixture.cameraRepository.updateCamera(updated)
        assertEquals(1, updateResult.first)
        assertEquals("Updated Contax", updateResult.second.make)
        assertEquals("Updated Contax", updateResult.second.lens?.make)
        val reloaded = testFixture.cameraRepository.getCamera(added.id)
        assertEquals("T2 Revised", reloaded?.model)
        assertEquals("16", reloaded?.maxShutter)
        assertEquals("2.0", reloaded?.lens?.minAperture)
        assertEquals(listOf(2.8f), reloaded?.lens?.customApertureValues)

        val fixedLensId = reloaded!!.lens!!.id
        val removedFixedLens = testFixture.cameraRepository.updateCamera(reloaded.copy(lens = null))
        assertEquals(1, removedFixedLens.first)
        assertNull(testFixture.cameraRepository.getCamera(added.id)?.lens)
        assertNull(testFixture.lensRepository.getLens(fixedLensId))
        assertEquals(1, testFixture.cameraRepository.deleteCamera(removedFixedLens.second))
        assertNull(testFixture.cameraRepository.getCamera(added.id))

        val removableFixedCamera = testFixture.cameraRepository.addCamera(TestEntities.fixedLensCamera())
        val removableLensId = removableFixedCamera.lens!!.id
        assertEquals(1, testFixture.cameraRepository.deleteCamera(removableFixedCamera))
        assertNull(testFixture.cameraRepository.getCamera(removableFixedCamera.id))
        assertNull(testFixture.lensRepository.getLens(removableLensId))
    }

    @Test
    fun fixed_lens_keeps_its_name_and_serial_when_the_camera_is_renamed() {
        val db = DatabaseTestFixture(context)
        fixture = db
        val lens = TestEntities.lens(make = "Carl Zeiss Jena", model = "Tessar", serialNumber = "12345")
        val camera = db.cameraRepository.addCamera(
            TestEntities.fixedLensCamera(make = "Zeiss Ikon", model = "Ikonta", lens = lens)
        )
        val loaded = db.cameraRepository.getCamera(camera.id)!!
        val fixed = loaded.lens!!
        assertEquals(lens.copy(id = fixed.id), fixed)
        val roll = db.rollRepository.addRoll(TestEntities.roll(camera = loaded))
        val frame = db.frameRepository.addFrame(TestEntities.frame(rollId = roll.id, lens = fixed))

        db.cameraRepository.updateCamera(loaded.copy(model = "Ikonta 521/2"))
        assertEquals(fixed, db.frameRepository.getFrame(frame.id)?.lens)

        val renamed = db.cameraRepository.getCamera(camera.id)!!
        db.cameraRepository.updateCamera(renamed.copy(lens = fixed.copy(make = "", model = " ")))
        val inherited = db.frameRepository.getFrame(frame.id)!!.lens!!
        assertEquals(fixed.copy(make = renamed.make, model = renamed.model), inherited)
    }

    @Test
    fun update_adds_a_new_fixed_lens_and_roll_links_mark_camera_in_use() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val camera = testFixture.cameraRepository.addCamera(TestEntities.camera())
        assertTrue(!testFixture.cameraRepository.isCameraBeingUsed(camera))

        val withLens = camera.copy(lens = TestEntities.lens(id = 0, make = camera.make, model = camera.model))
        val updated = testFixture.cameraRepository.updateCamera(withLens)
        assertEquals(1, updated.first)
        val fixedLensId = updated.second.lens?.id ?: 0L
        assertTrue(fixedLensId > 0L)
        assertEquals(fixedLensId, testFixture.cameraRepository.getCamera(camera.id)?.lens?.id)
        assertNull(testFixture.lensRepository.lenses.find { it.id == fixedLensId })

        testFixture.rollRepository.addRoll(TestEntities.roll(camera = updated.second))
        assertTrue(testFixture.cameraRepository.isCameraBeingUsed(camera))
    }

    @Test
    fun converting_interchangeable_camera_to_fixed_lens_removes_links_without_deleting_lenses() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val camera = testFixture.cameraRepository.addCamera(TestEntities.camera(make = "Nikon", model = "FM2"))
        val lensA = testFixture.lensRepository.addLens(TestEntities.lens(make = "Nikon", model = "50mm f/1.4"))
        val lensB = testFixture.lensRepository.addLens(TestEntities.lens(make = "Nikon", model = "28mm f/2.8"))
        testFixture.cameraLensRepository.addCameraLensLink(camera, lensA)
        testFixture.cameraLensRepository.addCameraLensLink(camera, lensB)

        val loaded = testFixture.cameraRepository.getCamera(camera.id)!!
        assertEquals(setOf(lensA.id, lensB.id), loaded.lensIds)

        val converted = testFixture.cameraRepository.updateCamera(
            loaded.copy(lens = TestEntities.lens(id = 0, make = camera.make, model = camera.model))
        )
        assertEquals(1, converted.first)
        val fixedLensId = converted.second.lens!!.id
        assertTrue(converted.second.lensIds.isEmpty())

        val reloaded = testFixture.cameraRepository.getCamera(camera.id)!!
        assertEquals(fixedLensId, reloaded.lens?.id)
        assertTrue(reloaded.lensIds.isEmpty())
        assertTrue(testFixture.cameraRepository.getLinkedLenses(reloaded).isEmpty())

        // The previously linked interchangeable lenses must remain intact, only unlinked.
        val reloadedLensA = testFixture.lensRepository.getLens(lensA.id)
        val reloadedLensB = testFixture.lensRepository.getLens(lensB.id)
        assertTrue(reloadedLensA != null && reloadedLensA.cameraIds.isEmpty())
        assertTrue(reloadedLensB != null && reloadedLensB.cameraIds.isEmpty())
        assertEquals(
            setOf(lensA.id, lensB.id),
            testFixture.lensRepository.lenses.map { it.id }.toSet()
        )
        assertNull(testFixture.lensRepository.lenses.find { it.id == fixedLensId })
    }

    @Test
    fun converting_fixed_lens_camera_to_interchangeable_clears_frame_lens_references() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val fixedCamera = testFixture.cameraRepository.addCamera(TestEntities.fixedLensCamera())
        val fixedLens = fixedCamera.lens!!
        val roll = testFixture.rollRepository.addRoll(TestEntities.roll(camera = fixedCamera))
        val frame = testFixture.frameRepository.addFrame(TestEntities.frame(rollId = roll.id, lens = fixedLens))

        val converted = testFixture.cameraRepository.updateCamera(fixedCamera.copy(lens = null))
        assertEquals(1, converted.first)
        assertNull(converted.second.lens)
        assertNull(testFixture.cameraRepository.getCamera(fixedCamera.id)?.lens)
        assertNull(testFixture.lensRepository.getLens(fixedLens.id))
        assertNull(testFixture.frameRepository.getFrame(frame.id)?.lens)
    }

    @Test
    fun all_formats_and_increment_modes_round_trip() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture

        for (format in Format.entries) {
            val added = testFixture.cameraRepository.addCamera(
                TestEntities.camera(
                    make = "Format Test",
                    model = format.name,
                    format = format,
                    shutterIncrements = Increment.Full,
                    exposureCompIncrements = PartialIncrement.Half
                )
            )
            val loaded = testFixture.cameraRepository.getCamera(added.id)
            assertEquals(format, loaded?.format)
            assertEquals(Increment.Full, loaded?.shutterIncrements)
            assertEquals(PartialIncrement.Half, loaded?.exposureCompIncrements)
        }
    }

    @Test
    fun cameras_and_linked_lenses_are_ordered_and_links_are_deduplicated() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val zulu = testFixture.cameraRepository.addCamera(TestEntities.camera(make = "Zulu", model = "One"))
        val alphaB = testFixture.cameraRepository.addCamera(TestEntities.camera(make = "Alpha", model = "B"))
        val alphaA = testFixture.cameraRepository.addCamera(TestEntities.camera(make = "Alpha", model = "A"))
        val linkedLensB = testFixture.lensRepository.addLens(TestEntities.lens(make = "Brand", model = "B"))
        val linkedLensA = testFixture.lensRepository.addLens(TestEntities.lens(make = "Brand", model = "A"))
        val unlinkedLens = testFixture.lensRepository.addLens(TestEntities.lens(make = "Other", model = "Lens"))

        testFixture.cameraLensRepository.addCameraLensLink(alphaA, linkedLensB)
        testFixture.cameraLensRepository.addCameraLensLink(alphaA, linkedLensA)
        testFixture.cameraLensRepository.addCameraLensLink(alphaA, linkedLensA)

        assertEquals(
            listOf(alphaA.id, alphaB.id, zulu.id),
            testFixture.cameraRepository.cameras.map { it.id }
        )
        assertEquals(
            listOf(linkedLensA.id, linkedLensB.id),
            testFixture.cameraRepository.getLinkedLenses(alphaA).map { it.id }
        )
        assertEquals(
            setOf(linkedLensA.id, linkedLensB.id),
            testFixture.cameraRepository.getCamera(alphaA.id)?.lensIds
        )
        assertEquals(1, testFixture.cameraLensRepository.deleteCameraLensLink(alphaA, linkedLensA))
        assertEquals(listOf(linkedLensB.id), testFixture.cameraRepository.getLinkedLenses(alphaA).map { it.id })
        assertTrue(testFixture.cameraRepository.getLinkedLenses(alphaB).isEmpty())
        assertTrue(testFixture.lensRepository.getLens(unlinkedLens.id)?.cameraIds?.isEmpty() == true)
    }
}
