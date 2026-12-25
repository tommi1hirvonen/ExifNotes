package com.tommihirvonen.exifnotes.database.repositories

import android.content.Context
import com.google.android.gms.maps.model.LatLng
import com.tommihirvonen.exifnotes.core.entities.LightSource
import com.tommihirvonen.exifnotes.core.entities.Lens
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
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FrameRepositoryTest {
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
    fun add_and_get_round_trip_populated_frame_values_and_filter_links() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val roll = testFixture.rollRepository.addRoll(TestEntities.roll())
        val lens = testFixture.lensRepository.addLens(TestEntities.lens())
        val filter = testFixture.filterRepository.addFilter(TestEntities.filter())
        val date = LocalDateTime.of(2024, 6, 1, 10, 20)
        val location = LatLng(60.1699, 24.9384)
        val frame = TestEntities.frame(
            rollId = roll.id,
            count = 4,
            date = date,
            timeZoneId = "Europe/Helsinki",
            utcOffsetSeconds = 10_800,
            lens = lens,
            filters = listOf(filter),
            shutter = "1/250",
            aperture = "8",
            note = "Populated frame",
            location = location,
            focalLength = 50,
            exposureComp = "+1/3",
            noOfExposures = 2,
            flashUsed = true,
            pictureFilename = "frame-004.jpg"
        ).copy(
            flashPower = "1/2",
            flashComp = "+1",
            meteringMode = 3,
            formattedAddress = "Helsinki, Finland",
            lightSource = LightSource.Daylight
        )

        val added = testFixture.frameRepository.addFrame(frame)
        val loaded = testFixture.frameRepository.getFrame(added.id)

        assertTrue(added.id > 0)
        assertEquals(roll.id, loaded?.rollId)
        assertEquals(4, loaded?.count)
        assertEquals(date, loaded?.date)
        assertEquals("Europe/Helsinki", loaded?.timeZoneId)
        assertEquals(10_800, loaded?.utcOffsetSeconds)
        assertEquals("1/250", loaded?.shutter)
        assertEquals("8", loaded?.aperture)
        assertEquals("Populated frame", loaded?.note)
        assertEquals(location, loaded?.location)
        assertEquals("Helsinki, Finland", loaded?.formattedAddress)
        assertEquals(50, loaded?.focalLength)
        assertEquals("+1/3", loaded?.exposureComp)
        assertEquals(2, loaded?.noOfExposures)
        assertTrue(loaded?.flashUsed == true)
        assertEquals("1/2", loaded?.flashPower)
        assertEquals("+1", loaded?.flashComp)
        assertEquals(3, loaded?.meteringMode)
        assertEquals("frame-004.jpg", loaded?.pictureFilename)
        assertEquals(LightSource.Daylight, loaded?.lightSource)
        assertEquals(lens.id, loaded?.lens?.id)
        assertEquals(listOf(filter.id), loaded?.filters?.map { it.id })
    }

    @Test
    fun update_replaces_filter_links_and_round_trips_nullable_values() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val roll = testFixture.rollRepository.addRoll(TestEntities.roll())
        val oldFilter = testFixture.filterRepository.addFilter(TestEntities.filter(model = "Old filter"))
        val newFilter = testFixture.filterRepository.addFilter(TestEntities.filter(model = "New filter"))
        val added = testFixture.frameRepository.addFrame(
            TestEntities.frame(rollId = roll.id, filters = listOf(oldFilter))
        )

        val updated = added.copy(
            note = null,
            location = null,
            lens = null,
            filters = listOf(newFilter)
        )
        assertEquals(1, testFixture.frameRepository.updateFrame(updated))

        val loaded = testFixture.frameRepository.getFrame(added.id)
        assertNull(loaded?.note)
        assertEquals("Europe/Helsinki", loaded?.timeZoneId)
        assertEquals(10_800, loaded?.utcOffsetSeconds)
        assertNull(loaded?.location)
        assertNull(loaded?.lens)
        assertEquals(listOf(newFilter.id), loaded?.filters?.map { it.id })
        assertEquals(0, testFixture.frameRepository.updateFrame(updated.copy(id = Long.MAX_VALUE)))

        val noTimezone = testFixture.frameRepository.addFrame(
            TestEntities.frame(
                rollId = roll.id,
                count = 2,
                timeZoneId = null,
                utcOffsetSeconds = null
            )
        )
        val loadedWithoutTimezone = testFixture.frameRepository.getFrame(noTimezone.id)
        assertNull(loadedWithoutTimezone?.timeZoneId)
        assertNull(loadedWithoutTimezone?.utcOffsetSeconds)
    }

    @Test
    fun get_frames_orders_by_count_and_only_returns_the_requested_roll() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val firstRoll = testFixture.rollRepository.addRoll(TestEntities.roll(name = "First roll"))
        val secondRoll = testFixture.rollRepository.addRoll(TestEntities.roll(name = "Second roll"))

        val countThree = testFixture.frameRepository.addFrame(
            TestEntities.frame(rollId = firstRoll.id, count = 3, note = "three")
        )
        val countOne = testFixture.frameRepository.addFrame(
            TestEntities.frame(rollId = firstRoll.id, count = 1, note = "one")
        )
        testFixture.frameRepository.addFrame(TestEntities.frame(rollId = secondRoll.id, count = 0))
        val countTwo = testFixture.frameRepository.addFrame(
            TestEntities.frame(rollId = firstRoll.id, count = 2, note = "two")
        )

        val frames = testFixture.frameRepository.getFrames(firstRoll)
        assertEquals(listOf(countOne.id, countTwo.id, countThree.id), frames.map { it.id })
        assertEquals(listOf(1, 2, 3), frames.map { it.count })
        assertTrue(frames.all { it.rollId == firstRoll.id })
    }

    @Test
    fun insert_frame_shifts_existing_counts_at_and_after_insert_position() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val roll = testFixture.rollRepository.addRoll(TestEntities.roll())
        testFixture.frameRepository.addFrame(TestEntities.frame(rollId = roll.id, count = 1))
        val oldSecond = testFixture.frameRepository.addFrame(TestEntities.frame(rollId = roll.id, count = 2))
        val oldThird = testFixture.frameRepository.addFrame(TestEntities.frame(rollId = roll.id, count = 3))

        val inserted = testFixture.frameRepository.insertFrame(
            TestEntities.frame(rollId = roll.id, count = 2, note = "Inserted between frames")
        )

        val frames = testFixture.frameRepository.getFrames(roll)
        assertEquals(listOf(1, 2, 3, 4), frames.map { it.count })
        assertEquals(inserted.id, frames[1].id)
        assertEquals(3, testFixture.frameRepository.getFrame(oldSecond.id)?.count)
        assertEquals(4, testFixture.frameRepository.getFrame(oldThird.id)?.count)
    }

    @Test
    fun failed_insert_frame_rolls_back_prior_count_shifts() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val roll = testFixture.rollRepository.addRoll(TestEntities.roll())
        testFixture.frameRepository.addFrame(TestEntities.frame(rollId = roll.id, count = 1))
        testFixture.frameRepository.addFrame(TestEntities.frame(rollId = roll.id, count = 2))

        var failed = false
        try {
            testFixture.frameRepository.insertFrame(
                TestEntities.frame(rollId = roll.id, count = 2, lens = Lens(id = Long.MAX_VALUE))
            )
        } catch (_: IllegalStateException) {
            failed = true
        }

        assertTrue("Expected insertion with a missing lens to fail", failed)
        assertEquals(listOf(1, 2), testFixture.frameRepository.getFrames(roll).map { it.count })
    }

    @Test
    fun delete_frame_removes_it_and_its_filter_links() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val roll = testFixture.rollRepository.addRoll(TestEntities.roll())
        val filter = testFixture.filterRepository.addFilter(TestEntities.filter())
        val frame = testFixture.frameRepository.addFrame(
            TestEntities.frame(rollId = roll.id, filters = listOf(filter))
        )

        assertEquals(1, testFixture.frameRepository.deleteFrame(frame))
        assertNull(testFixture.frameRepository.getFrame(frame.id))
        assertTrue(testFixture.filterRepository.getLinkedFilters(frame.id).isEmpty())
        assertEquals(0, testFixture.frameRepository.deleteFrame(frame))
    }

    @Test
    fun complementary_picture_filenames_omits_null_values() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val roll = testFixture.rollRepository.addRoll(TestEntities.roll())
        testFixture.frameRepository.addFrame(
            TestEntities.frame(rollId = roll.id, count = 1, pictureFilename = "first.jpg")
        )
        testFixture.frameRepository.addFrame(
            TestEntities.frame(rollId = roll.id, count = 2, pictureFilename = null)
        )
        testFixture.frameRepository.addFrame(
            TestEntities.frame(rollId = roll.id, count = 3, pictureFilename = "third.jpg")
        )

        assertEquals(setOf("first.jpg", "third.jpg"), testFixture.frameRepository.complementaryPictureFilenames.toSet())
    }

    @Test
    fun bulb_shutter_exposure_comp_and_all_light_sources_round_trip() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val roll = testFixture.rollRepository.addRoll(TestEntities.roll())

        val bulbFrame = testFixture.frameRepository.addFrame(
            TestEntities.frame(
                rollId = roll.id,
                count = 1,
                shutter = "B",
                exposureComp = "-2/3"
            )
        )
        val loadedBulb = testFixture.frameRepository.getFrame(bulbFrame.id)
        assertEquals("B", loadedBulb?.shutter)
        assertEquals("-2/3", loadedBulb?.exposureComp)

        LightSource.entries.forEachIndexed { index, lightSource ->
            val added = testFixture.frameRepository.addFrame(
                TestEntities.frame(
                    rollId = roll.id,
                    count = index + 2,
                    shutter = "1/60",
                    exposureComp = "0"
                ).copy(lightSource = lightSource)
            )
            val loaded = testFixture.frameRepository.getFrame(added.id)
            assertEquals(lightSource, loaded?.lightSource)
            assertEquals("0", loaded?.exposureComp)
        }
    }
}
