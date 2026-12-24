package com.tommihirvonen.exifnotes.database.fixtures

import android.content.Context
import com.tommihirvonen.exifnotes.core.entities.AttachmentType
import com.tommihirvonen.exifnotes.core.entities.Format
import com.tommihirvonen.exifnotes.core.entities.Increment
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DatabaseTestFixtureTest {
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
    fun seed_helpers_create_entities_and_requested_relationships() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture

        val gear = testFixture.seedCameraLensFilter()
        assertTrue(gear.camera.id > 0)
        assertTrue(gear.lens.id > 0)
        assertTrue(gear.filter.id > 0)
        assertEquals(
            listOf(gear.lens.id),
            testFixture.cameraRepository.getLinkedLenses(gear.camera).map { it.id }
        )
        assertEquals(
            listOf(gear.filter.id),
            testFixture.filterRepository.getLinkedFilters(gear.lens).map { it.id }
        )

        val rollData = testFixture.seedRollFrameLabel(filters = listOf(TestEntities.filter()))
        assertTrue(rollData.roll.id > 0)
        assertTrue(rollData.frame.id > 0)
        assertTrue(rollData.label.id > 0)
        assertEquals(
            listOf(rollData.label.id),
            testFixture.rollRepository.getRoll(rollData.roll.id)?.labels?.map { it.id }
        )
        assertEquals(
            listOf(rollData.filters.single().id),
            testFixture.frameRepository.getFrame(rollData.frame.id)?.filters?.map { it.id }
        )
        assertEquals(rollData.roll.id, testFixture.frameRepository.getFrame(rollData.frame.id)?.rollId)
    }

    @Test
    fun builders_cover_custom_film_fixed_lens_camera_and_optical_accessories() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture

        val customFilm = testFixture.filmStockRepository.addFilmStock(TestEntities.customFilmStock())
        val fixedLensCamera = testFixture.cameraRepository.addCamera(
            TestEntities.fixedLensCamera(
                minShutter = "1/1000",
                maxShutter = "15",
                shutterIncrements = Increment.Third,
                format = Format.MediumFormat66
            )
        )

        val storedCamera = testFixture.cameraRepository.getCamera(fixedLensCamera.id)
        assertTrue(storedCamera?.isFixedLens == true)
        assertEquals("1/1000", storedCamera?.minShutter)
        assertEquals("15", storedCamera?.maxShutter)
        assertEquals(Format.MediumFormat66, storedCamera?.format)
        assertEquals("Custom Color 200", testFixture.filmStockRepository.getFilmStock(customFilm.id)?.model)

        val seeded = testFixture.seedRollFrameLabel(
            roll = TestEntities.roll(
                camera = fixedLensCamera,
                filmStock = customFilm,
                format = Format.Sheet4x5
            ),
            frame = TestEntities.frame(lens = fixedLensCamera.lens),
            filters = listOf(TestEntities.teleconverter(), TestEntities.extensionTube())
        )

        val storedRoll = testFixture.rollRepository.getRoll(seeded.roll.id)
        assertEquals(Format.Sheet4x5, storedRoll?.format)
        assertEquals(customFilm.id, storedRoll?.filmStock?.id)
        assertEquals(fixedLensCamera.id, storedRoll?.camera?.id)
        val storedFrame = testFixture.frameRepository.getFrame(seeded.frame.id)
        assertEquals(
            listOf(AttachmentType.Teleconverter, AttachmentType.ExtensionTube),
            storedFrame?.filters?.map { it.type }
        )
        assertEquals(listOf(2.0, 12.0), storedFrame?.filters?.map { it.factor })
    }
}
