package com.tommihirvonen.exifnotes.database.repositories

import android.content.Context
import com.tommihirvonen.exifnotes.core.entities.FilmProcess
import com.tommihirvonen.exifnotes.core.entities.FilmType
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
class FilmStockRepositoryTest {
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
    fun custom_and_pre_added_film_stocks_round_trip_sort_and_update() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val zulu = testFixture.filmStockRepository.addFilmStock(
            TestEntities.customFilmStock(make = "Zulu Test", model = "Color 200")
        )
        val alpha = testFixture.filmStockRepository.addFilmStock(
            TestEntities.customFilmStock(make = "Alpha Test", model = "Color 400")
        )
        val preAdded = testFixture.filmStockRepository.addFilmStock(
            TestEntities.filmStock(
                make = "Preset Test",
                model = "BW 100",
                iso = 100,
                type = FilmType.BWNegative,
                process = FilmProcess.BWNegative,
                isPreAdded = true
            )
        )

        assertEquals("Alpha Test", testFixture.filmStockRepository.getFilmStock(alpha.id)?.make)
        assertEquals(200, testFixture.filmStockRepository.getFilmStock(zulu.id)?.iso)
        assertTrue(testFixture.filmStockRepository.getFilmStock(alpha.id)?.isPreAdded == false)
        assertTrue(testFixture.filmStockRepository.getFilmStock(preAdded.id)?.isPreAdded == true)
        assertTrue(testFixture.filmStockRepository.getFilmStock(preAdded.id)?.type == FilmType.BWNegative)
        assertTrue(testFixture.filmStockRepository.getFilmStock(preAdded.id)?.process == FilmProcess.BWNegative)

        val allStocks = testFixture.filmStockRepository.filmStocks
        val alphaIndex = allStocks.indexOfFirst { it.id == alpha.id }
        val zuluIndex = allStocks.indexOfFirst { it.id == zulu.id }
        assertTrue(alphaIndex >= 0)
        assertTrue(zuluIndex > alphaIndex)

        val updated = alpha.copy(
            make = "Updated Test",
            model = "Color 800",
            iso = 800,
            type = FilmType.ColorNegative,
            process = FilmProcess.C41,
            isPreAdded = true
        )
        assertEquals(1, testFixture.filmStockRepository.updateFilmStock(updated))
        assertEquals(updated, testFixture.filmStockRepository.getFilmStock(alpha.id))
        assertEquals(0, testFixture.filmStockRepository.updateFilmStock(updated.copy(id = Long.MAX_VALUE)))
    }

    @Test
    fun film_stock_use_check_and_delete_update_roll_reference() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture
        val filmStock = testFixture.filmStockRepository.addFilmStock(TestEntities.customFilmStock())
        assertTrue(!testFixture.filmStockRepository.isFilmStockBeingUsed(filmStock))

        val roll = testFixture.rollRepository.addRoll(TestEntities.roll(filmStock = filmStock))
        assertTrue(testFixture.filmStockRepository.isFilmStockBeingUsed(filmStock))
        assertEquals(filmStock.id, testFixture.rollRepository.getRoll(roll.id)?.filmStock?.id)

        // Callers can check usage before deleting; the database clears the nullable roll reference.
        assertEquals(1, testFixture.filmStockRepository.deleteFilmStock(filmStock))
        assertNull(testFixture.filmStockRepository.getFilmStock(filmStock.id))
        assertNull(testFixture.rollRepository.getRoll(roll.id)?.filmStock)
        assertEquals(0, testFixture.filmStockRepository.deleteFilmStock(filmStock))
    }

    @Test
    fun all_film_types_and_processes_round_trip() {
        val testFixture = DatabaseTestFixture(context)
        fixture = testFixture

        for (type in FilmType.entries) {
            val added = testFixture.filmStockRepository.addFilmStock(
                TestEntities.filmStock(make = "Type Test", model = type.name, type = type)
            )
            assertEquals(type, testFixture.filmStockRepository.getFilmStock(added.id)?.type)
        }

        for (process in FilmProcess.entries) {
            val added = testFixture.filmStockRepository.addFilmStock(
                TestEntities.filmStock(make = "Process Test", model = process.name, process = process)
            )
            assertEquals(process, testFixture.filmStockRepository.getFilmStock(added.id)?.process)
        }
    }
}
