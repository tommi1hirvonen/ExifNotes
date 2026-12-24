package com.tommihirvonen.exifnotes.database.repositories

import android.content.Context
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
class LabelRepositoryTest {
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
    fun labels_crud_ordering_and_roll_counts_are_derived_from_links() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val zulu = testFixture.labelRepository.addLabel(TestEntities.label(name = "Zulu"))
        val alpha = testFixture.labelRepository.addLabel(TestEntities.label(name = "alpha"))
        val bravo = testFixture.labelRepository.addLabel(TestEntities.label(name = "Bravo"))

        assertEquals(
            listOf(alpha.id, bravo.id, zulu.id),
            testFixture.labelRepository.labels.map { it.id }
        )
        assertEquals(0, testFixture.labelRepository.getLabel(alpha.id)?.rollCount)

        val firstRoll = testFixture.rollRepository.addRoll(
            TestEntities.roll(name = "First labeled roll", labels = listOf(alpha, bravo))
        )
        val secondRoll = testFixture.rollRepository.addRoll(
            TestEntities.roll(name = "Second labeled roll", labels = listOf(alpha))
        )
        assertEquals(2, testFixture.labelRepository.getLabel(alpha.id)?.rollCount)
        assertEquals(1, testFixture.labelRepository.getLabel(bravo.id)?.rollCount)
        assertEquals(listOf(alpha.id, bravo.id), testFixture.labelRepository.getLabels(firstRoll).map { it.id })
        assertEquals(listOf(alpha.id), testFixture.labelRepository.getLabels(secondRoll).map { it.id })

        val updatedBravo = bravo.copy(name = "Beta")
        assertEquals(1, testFixture.labelRepository.updateLabel(updatedBravo))
        assertEquals("Beta", testFixture.labelRepository.getLabel(bravo.id)?.name)
        assertEquals(
            listOf(alpha.id, bravo.id, zulu.id),
            testFixture.labelRepository.labels.map { it.id }
        )

        assertEquals(1, testFixture.labelRepository.deleteLabel(zulu))
        assertNull(testFixture.labelRepository.getLabel(zulu.id))
        assertEquals(0, testFixture.labelRepository.deleteLabel(zulu))
    }

    @Test
    fun roll_label_updates_add_remove_and_ignore_duplicate_assignments() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val alpha = testFixture.labelRepository.addLabel(TestEntities.label(name = "Alpha"))
        val bravo = testFixture.labelRepository.addLabel(TestEntities.label(name = "Bravo"))
        val charlie = testFixture.labelRepository.addLabel(TestEntities.label(name = "Charlie"))
        val roll = testFixture.rollRepository.addRoll(
            TestEntities.roll(name = "Labels change", labels = listOf(alpha, bravo))
        )

        val initial = testFixture.rollRepository.getRoll(roll.id)!!
        val changed = initial.copy(name = "Updated labels", labels = listOf(bravo, charlie))
        assertEquals(1, testFixture.rollRepository.updateRoll(changed))
        assertEquals(
            listOf(bravo.id, charlie.id),
            testFixture.labelRepository.getLabels(roll).map { it.id }
        )
        assertEquals(0, testFixture.labelRepository.getLabel(alpha.id)?.rollCount)
        assertEquals(1, testFixture.labelRepository.getLabel(bravo.id)?.rollCount)
        assertEquals(1, testFixture.labelRepository.getLabel(charlie.id)?.rollCount)

        val repeatedAssignment = changed.copy(labels = listOf(bravo, charlie, charlie))
        assertEquals(1, testFixture.rollRepository.updateRoll(repeatedAssignment))
        assertEquals(
            setOf(bravo.id, charlie.id),
            testFixture.rollRepository.getRoll(roll.id)?.labels?.map { it.id }?.toSet()
        )

        assertEquals(1, testFixture.labelRepository.deleteLabel(charlie))
        assertEquals(listOf(bravo.id), testFixture.rollRepository.getRoll(roll.id)?.labels?.map { it.id })
        assertTrue(testFixture.labelRepository.getLabels(roll).none { it.id == charlie.id })
    }
}
