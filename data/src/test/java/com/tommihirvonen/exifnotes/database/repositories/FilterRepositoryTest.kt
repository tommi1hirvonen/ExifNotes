package com.tommihirvonen.exifnotes.database.repositories

import android.content.Context
import com.tommihirvonen.exifnotes.core.entities.AttachmentType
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
class FilterRepositoryTest {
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
    fun filter_crud_and_lens_links_round_trip_sorted_values_and_attachment_data() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val lens = testFixture.lensRepository.addLens(TestEntities.lens())
        val zulu = testFixture.filterRepository.addFilter(
            TestEntities.filter(make = "Zulu", model = "UV")
        )
        val alphaB = testFixture.filterRepository.addFilter(
            TestEntities.filter(make = "Alpha", model = "B")
        )
        val alphaA = testFixture.filterRepository.addFilter(
            TestEntities.filter(make = "Alpha", model = "A")
        )
        testFixture.lensFilterRepository.addLensFilterLink(alphaA, lens)
        testFixture.lensFilterRepository.addLensFilterLink(alphaB, lens)
        testFixture.lensFilterRepository.addLensFilterLink(alphaA, lens)

        assertEquals(
            listOf(alphaA.id, alphaB.id, zulu.id),
            testFixture.filterRepository.filters.map { it.id }
        )
        assertEquals(setOf(lens.id), testFixture.filterRepository.getFilter(alphaA.id)?.lensIds)
        assertEquals(
            setOf(alphaA.id, alphaB.id),
            testFixture.filterRepository.getLinkedFilters(lens).map { it.id }.toSet()
        )
        assertEquals(setOf(alphaA.id, alphaB.id), testFixture.lensRepository.getLens(lens.id)?.filterIds)

        val updated = alphaA.copy(
            type = AttachmentType.FocalReducer,
            factor = 0.71,
            make = "Updated Filter Co.",
            model = "Updated reducer"
        )
        assertEquals(1, testFixture.filterRepository.updateFilter(updated))
        val reloaded = testFixture.filterRepository.getFilter(alphaA.id)
        assertEquals("Updated Filter Co.", reloaded?.make)
        assertEquals("Updated reducer", reloaded?.model)
        assertEquals(AttachmentType.FocalReducer, reloaded?.type)
        assertEquals(0.71, reloaded?.factor!!, 0.0)
        assertEquals(setOf(lens.id), reloaded.lensIds)

        assertEquals(1, testFixture.lensFilterRepository.deleteLensFilterLink(alphaA, lens))
        assertTrue(testFixture.filterRepository.getFilter(alphaA.id)?.lensIds?.isEmpty() == true)
        assertTrue(testFixture.filterRepository.getLinkedFilters(lens).none { it.id == alphaA.id })
    }

    @Test
    fun all_attachment_types_round_trip_type_and_factor() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val samples = mapOf(
            AttachmentType.Filter to TestEntities.filter(make = "Hoya", model = "Red 25A", factor = 1.0),
            AttachmentType.Accessory to TestEntities.accessory(make = "Nikon", model = "HN-3 Hood", factor = 1.0),
            AttachmentType.Teleconverter to TestEntities.teleconverter(make = "Nikon", model = "TC-14E", factor = 1.4),
            AttachmentType.FocalReducer to TestEntities.focalReducer(make = "Metabones", model = "Speed Booster", factor = 0.71),
            AttachmentType.ExtensionTube to TestEntities.extensionTube(make = "Kenko", model = "20mm Tube", extensionMillimeters = 20.0)
        )
        assertEquals(AttachmentType.entries.toSet(), samples.keys)

        val addedByType = samples.mapValues { (_, sample) ->
            testFixture.filterRepository.addFilter(sample)
        }

        for ((type, added) in addedByType) {
            val loaded = testFixture.filterRepository.getFilter(added.id)
            assertEquals(type, loaded?.type)
            assertEquals(added.factor, loaded?.factor!!, 0.0)
            assertEquals(type != AttachmentType.Filter, loaded.isAccessory)
        }

        val allLoaded = testFixture.filterRepository.filters.associateBy { it.id }
        for ((type, added) in addedByType) {
            val fromList = allLoaded[added.id]
            assertEquals(type, fromList?.type)
            assertEquals(added.factor, fromList?.factor!!, 0.0)
        }
    }

    @Test
    fun filter_use_checks_and_delete_clean_up_frame_filter_links() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val roll = testFixture.rollRepository.addRoll(TestEntities.roll())
        val filterToDelete = testFixture.filterRepository.addFilter(TestEntities.teleconverter())
        val retainedFilter = testFixture.filterRepository.addFilter(TestEntities.extensionTube())
        assertTrue(!testFixture.filterRepository.isFilterBeingUsed(filterToDelete))

        val frame = testFixture.frameRepository.addFrame(
            TestEntities.frame(rollId = roll.id, filters = listOf(filterToDelete, retainedFilter))
        )
        assertTrue(testFixture.filterRepository.isFilterBeingUsed(filterToDelete))
        assertEquals(
            setOf(filterToDelete.id, retainedFilter.id),
            testFixture.frameRepository.getFrame(frame.id)?.filters?.map { it.id }?.toSet()
        )

        assertEquals(1, testFixture.filterRepository.deleteFilter(filterToDelete))
        assertNull(testFixture.filterRepository.getFilter(filterToDelete.id))
        assertTrue(!testFixture.filterRepository.isFilterBeingUsed(filterToDelete))
        assertEquals(
            listOf(retainedFilter.id),
            testFixture.frameRepository.getFrame(frame.id)?.filters?.map { it.id }
        )
        assertEquals(1, testFixture.filterRepository.deleteFilter(retainedFilter))
        assertTrue(testFixture.frameRepository.getFrame(frame.id)?.filters?.isEmpty() == true)
        assertEquals(0, testFixture.filterRepository.deleteFilter(retainedFilter))
    }
}
