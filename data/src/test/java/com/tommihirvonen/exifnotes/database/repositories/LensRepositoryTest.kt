package com.tommihirvonen.exifnotes.database.repositories

import android.content.Context
import com.tommihirvonen.exifnotes.core.entities.AttachmentType
import com.tommihirvonen.exifnotes.core.entities.Increment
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
class LensRepositoryTest {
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
    fun add_get_and_update_round_trip_lens_values_and_link_ids() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val camera = testFixture.cameraRepository.addCamera(TestEntities.camera())
        val filter = testFixture.filterRepository.addFilter(
            TestEntities.teleconverter(factor = 1.4)
        )
        val lens = testFixture.lensRepository.addLens(
            TestEntities.lens(
                make = "Lens Brand",
                model = "Zoom 24-70",
                serialNumber = "L-24-70",
                minAperture = "2.8",
                maxAperture = "22",
                minFocalLength = 24,
                maxFocalLength = 70,
                apertureIncrements = Increment.Half,
                customApertureValues = listOf(3.2f, 4.5f)
            )
        )
        testFixture.cameraLensRepository.addCameraLensLink(camera, lens)
        testFixture.lensFilterRepository.addLensFilterLink(filter, lens)
        testFixture.lensFilterRepository.addLensFilterLink(filter, lens)

        val loaded = testFixture.lensRepository.getLens(lens.id)
        assertEquals("Lens Brand", loaded?.make)
        assertEquals("Zoom 24-70", loaded?.model)
        assertEquals("L-24-70", loaded?.serialNumber)
        assertEquals("2.8", loaded?.minAperture)
        assertEquals("22", loaded?.maxAperture)
        assertEquals(24, loaded?.minFocalLength)
        assertEquals(70, loaded?.maxFocalLength)
        assertEquals(Increment.Half, loaded?.apertureIncrements)
        assertEquals(listOf(3.2f, 4.5f), loaded?.customApertureValues)
        assertEquals(setOf(filter.id), loaded?.filterIds)
        assertEquals(setOf(camera.id), loaded?.cameraIds)

        val updated = loaded!!.copy(serialNumber = null, minAperture = "3.5", customApertureValues = emptyList())
        assertEquals(1, testFixture.lensRepository.updateLens(updated))
        val reloaded = testFixture.lensRepository.getLens(lens.id)
        assertNull(reloaded?.serialNumber)
        assertEquals("3.5", reloaded?.minAperture)
        assertTrue(reloaded?.customApertureValues?.isEmpty() == true)

        assertEquals(1, testFixture.lensFilterRepository.deleteLensFilterLink(filter, lens))
        assertTrue(testFixture.lensRepository.getLens(lens.id)?.filterIds?.isEmpty() == true)
        assertEquals(1, testFixture.cameraLensRepository.deleteCameraLensLink(camera, lens))
        assertTrue(testFixture.lensRepository.getLens(lens.id)?.cameraIds?.isEmpty() == true)
        assertEquals(1, testFixture.lensRepository.deleteLens(lens))
        assertNull(testFixture.lensRepository.getLens(lens.id))
        assertEquals(0, testFixture.lensRepository.deleteLens(lens))
    }

    @Test
    fun lens_list_is_ordered_excludes_fixed_camera_lenses_and_reports_frame_usage() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val zulu = testFixture.lensRepository.addLens(TestEntities.lens(make = "Zulu", model = "One"))
        val alphaB = testFixture.lensRepository.addLens(TestEntities.lens(make = "Alpha", model = "B"))
        val alphaA = testFixture.lensRepository.addLens(TestEntities.lens(make = "Alpha", model = "A"))
        val fixedCamera = testFixture.cameraRepository.addCamera(TestEntities.fixedLensCamera())
        val roll = testFixture.rollRepository.addRoll(TestEntities.roll())

        assertEquals(
            listOf(alphaA.id, alphaB.id, zulu.id),
            testFixture.lensRepository.lenses.map { it.id }
        )
        assertTrue(!testFixture.lensRepository.isLensInUse(alphaA))
        testFixture.frameRepository.addFrame(TestEntities.frame(rollId = roll.id, lens = alphaA))
        assertTrue(testFixture.lensRepository.isLensInUse(alphaA))
        assertEquals(alphaA.id, testFixture.frameRepository.getFrames(roll).single().lens?.id)

        val fixedLensId = fixedCamera.lens!!.id
        assertNull(testFixture.lensRepository.lenses.find { it.id == fixedLensId })
        assertTrue(testFixture.lensRepository.getLens(fixedLensId) != null)
    }

    @Test
    fun deleting_lens_clears_nullable_parent_references_and_link_rows() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val fixedCamera = testFixture.cameraRepository.addCamera(TestEntities.fixedLensCamera())
        val fixedLens = fixedCamera.lens!!
        val filter = testFixture.filterRepository.addFilter(TestEntities.filter())
        testFixture.lensFilterRepository.addLensFilterLink(filter, fixedLens)
        val roll = testFixture.rollRepository.addRoll(TestEntities.roll())
        val frame = testFixture.frameRepository.addFrame(TestEntities.frame(rollId = roll.id, lens = fixedLens))

        assertEquals(1, testFixture.lensRepository.deleteLens(fixedLens))
        assertNull(testFixture.cameraRepository.getCamera(fixedCamera.id)?.lens)
        assertNull(testFixture.frameRepository.getFrame(frame.id)?.lens)
        assertTrue(testFixture.filterRepository.getLinkedFilters(fixedLens).isEmpty())
    }

    @Test
    fun all_aperture_increment_modes_round_trip() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture

        for (increment in Increment.entries) {
            val added = testFixture.lensRepository.addLens(
                TestEntities.lens(
                    make = "Increment Test",
                    model = increment.name,
                    apertureIncrements = increment
                )
            )
            assertEquals(increment, testFixture.lensRepository.getLens(added.id)?.apertureIncrements)
        }
    }
}
