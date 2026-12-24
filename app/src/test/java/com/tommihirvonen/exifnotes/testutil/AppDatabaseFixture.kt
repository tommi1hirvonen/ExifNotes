package com.tommihirvonen.exifnotes.testutil

import android.content.Context
import com.tommihirvonen.exifnotes.data.Database
import com.tommihirvonen.exifnotes.data.repositories.CameraLensRepository
import com.tommihirvonen.exifnotes.data.repositories.CameraRepository
import com.tommihirvonen.exifnotes.data.repositories.FilterRepository
import com.tommihirvonen.exifnotes.data.repositories.FilmStockRepository
import com.tommihirvonen.exifnotes.data.repositories.FrameRepository
import com.tommihirvonen.exifnotes.data.repositories.LabelRepository
import com.tommihirvonen.exifnotes.data.repositories.LensFilterRepository
import com.tommihirvonen.exifnotes.data.repositories.LensRepository
import com.tommihirvonen.exifnotes.data.repositories.RollRepository

/** Wires repositories to an isolated database created by the production Database class. */
class AppDatabaseFixture(context: Context) : AutoCloseable {
    val database = Database(context)
    val lensRepository = LensRepository(database)
    val filterRepository = FilterRepository(database)
    val cameraRepository = CameraRepository(database, lensRepository)
    val cameraLensRepository = CameraLensRepository(database)
    val lensFilterRepository = LensFilterRepository(database)
    val labelRepository = LabelRepository(database)
    val filmStockRepository = FilmStockRepository(database)
    val rollRepository = RollRepository(
        database,
        cameraRepository,
        labelRepository,
        filmStockRepository
    )
    val frameRepository = FrameRepository(database, filterRepository, lensRepository)

    override fun close() = database.close()
}
