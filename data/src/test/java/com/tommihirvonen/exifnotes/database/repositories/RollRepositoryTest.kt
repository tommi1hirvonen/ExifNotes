package com.tommihirvonen.exifnotes.database.repositories

import android.content.Context
import com.tommihirvonen.exifnotes.core.entities.Format
import com.tommihirvonen.exifnotes.core.entities.RollFilterMode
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
class RollRepositoryTest {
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
    fun add_get_update_and_delete_preserve_roll_fields_and_relationships() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val camera = testFixture.cameraRepository.addCamera(TestEntities.camera())
        val filmStock = testFixture.filmStockRepository.addFilmStock(TestEntities.customFilmStock())
        val originalLabel = testFixture.labelRepository.addLabel(TestEntities.label(name = "Original"))
        val replacementLabel = testFixture.labelRepository.addLabel(TestEntities.label(name = "Replacement"))
        val date = LocalDateTime.of(2023, 5, 6, 7, 8)
        val unloaded = date.plusDays(2)
        val developed = date.plusDays(12)

        val added = testFixture.rollRepository.addRoll(
            TestEntities.roll(
                name = "Roll with details",
                date = date,
                unloaded = unloaded,
                developed = developed,
                note = "Stored roll note",
                camera = camera,
                filmStock = filmStock,
                iso = 400,
                pushPull = "+1",
                format = Format.MediumFormat66,
                archived = true,
                favorite = true,
                labels = listOf(originalLabel)
            )
        )
        testFixture.frameRepository.addFrame(TestEntities.frame(rollId = added.id))

        val loaded = testFixture.rollRepository.getRoll(added.id)
        assertEquals(added.id, loaded?.id)
        assertEquals("Roll with details", loaded?.name)
        assertEquals(date, loaded?.date)
        assertEquals(unloaded, loaded?.unloaded)
        assertEquals(developed, loaded?.developed)
        assertEquals("Stored roll note", loaded?.note)
        assertEquals(camera.id, loaded?.camera?.id)
        assertEquals(filmStock.id, loaded?.filmStock?.id)
        assertEquals(400, loaded?.iso)
        assertEquals("+1", loaded?.pushPull)
        assertEquals(Format.MediumFormat66, loaded?.format)
        assertTrue(loaded?.archived == true)
        assertTrue(loaded?.favorite == true)
        assertEquals(listOf(originalLabel.id), loaded?.labels?.map { it.id })
        assertEquals(1, loaded?.frameCount)

        val updated = loaded!!.copy(
            name = "Updated roll",
            note = null,
            iso = 800,
            archived = false,
            favorite = false,
            labels = listOf(replacementLabel)
        )
        assertEquals(1, testFixture.rollRepository.updateRoll(updated))

        val reloaded = testFixture.rollRepository.getRoll(added.id)
        assertEquals("Updated roll", reloaded?.name)
        assertNull(reloaded?.note)
        assertEquals(800, reloaded?.iso)
        assertTrue(reloaded?.archived == false)
        assertTrue(reloaded?.favorite == false)
        assertEquals(listOf(replacementLabel.id), reloaded?.labels?.map { it.id })

        assertEquals(1, testFixture.rollRepository.deleteRoll(updated))
        assertNull(testFixture.rollRepository.getRoll(added.id))
        assertTrue(testFixture.frameRepository.getFrames(updated).isEmpty())
        assertEquals(0, testFixture.rollRepository.deleteRoll(updated))
    }

    @Test
    fun get_rolls_filters_and_orders_multiple_records_and_roll_counts_match() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val label = testFixture.labelRepository.addLabel(TestEntities.label(name = "Travel"))
        val date = LocalDateTime.of(2024, 1, 1, 12, 0)

        val oldestActiveFavorite = addRoll(
            testFixture,
            name = "Old active favorite",
            date = date,
            favorite = true,
            labels = listOf(label)
        )
        val newestActive = addRoll(
            testFixture,
            name = "Newest active",
            date = date.plusDays(4)
        )
        val middleArchived = addRoll(
            testFixture,
            name = "Middle archived",
            date = date.plusDays(2),
            archived = true,
            labels = listOf(label)
        )
        val newerArchivedFavorite = addRoll(
            testFixture,
            name = "Newer archived favorite",
            date = date.plusDays(3),
            archived = true,
            favorite = true,
            labels = listOf(label)
        )
        val secondActiveLabelled = addRoll(
            testFixture,
            name = "Second active labelled",
            date = date.plusDays(1),
            labels = listOf(label)
        )

        assertEquals(
            listOf(newestActive.id, newerArchivedFavorite.id, middleArchived.id,
                secondActiveLabelled.id, oldestActiveFavorite.id),
            testFixture.rollRepository.getRolls(RollFilterMode.All).map { it.id }
        )
        assertEquals(
            listOf(newestActive.id, secondActiveLabelled.id, oldestActiveFavorite.id),
            testFixture.rollRepository.getRolls(RollFilterMode.Active).map { it.id }
        )
        assertEquals(
            listOf(newerArchivedFavorite.id, middleArchived.id),
            testFixture.rollRepository.getRolls(RollFilterMode.Archived).map { it.id }
        )
        assertEquals(
            listOf(newerArchivedFavorite.id, oldestActiveFavorite.id),
            testFixture.rollRepository.getRolls(RollFilterMode.Favorites).map { it.id }
        )
        assertEquals(
            listOf(newerArchivedFavorite.id, middleArchived.id,
                secondActiveLabelled.id, oldestActiveFavorite.id),
            testFixture.rollRepository.getRolls(RollFilterMode.HasLabel(label)).map { it.id }
        )
        assertEquals(3, testFixture.rollRepository.rollCounts.active)
        assertEquals(2, testFixture.rollRepository.rollCounts.archived)
        assertEquals(2, testFixture.rollRepository.rollCounts.favorites)
    }

    private fun addRoll(
        fixture: DatabaseTestFixture,
        name: String,
        date: LocalDateTime,
        archived: Boolean = false,
        favorite: Boolean = false,
        labels: List<com.tommihirvonen.exifnotes.core.entities.Label> = emptyList()
    ) = fixture.rollRepository.addRoll(
        TestEntities.roll(
            name = name,
            date = date,
            archived = archived,
            favorite = favorite,
            labels = labels
        )
    )
}
