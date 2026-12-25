package com.tommihirvonen.exifnotes.database.fixtures

import android.content.Context
import com.tommihirvonen.exifnotes.core.entities.Camera
import com.tommihirvonen.exifnotes.core.entities.Filter
import com.tommihirvonen.exifnotes.core.entities.Frame
import com.tommihirvonen.exifnotes.core.entities.Label
import com.tommihirvonen.exifnotes.core.entities.Lens
import com.tommihirvonen.exifnotes.core.entities.Roll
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
import java.io.Closeable

/** Opens the production database and wires its repositories for test setup and assertions. */
internal class DatabaseTestFixture(context: Context) : Closeable {
    val database = Database(context)
    val lensRepository = LensRepository(database)
    val cameraRepository = CameraRepository(database, lensRepository)
    val filterRepository = FilterRepository(database)
    val filmStockRepository = FilmStockRepository(database)
    val labelRepository = LabelRepository(database)
    val cameraLensRepository = CameraLensRepository(database)
    val lensFilterRepository = LensFilterRepository(database)
    val frameRepository = FrameRepository(database, filterRepository, lensRepository)
    val rollRepository = RollRepository(
        database,
        cameraRepository,
        labelRepository,
        filmStockRepository
    )

    init {
        // Force creation now so every seed helper works against a ready production schema.
        database.writableDatabase
    }

    fun seedCameraLensFilter(
        camera: Camera = TestEntities.camera(),
        lens: Lens = TestEntities.lens(),
        filter: Filter = TestEntities.filter()
    ): CameraLensFilterSeed {
        val savedCamera = cameraRepository.addCamera(camera)
        val savedLens = lensRepository.addLens(lens)
        val savedFilter = filterRepository.addFilter(filter)
        cameraLensRepository.addCameraLensLink(savedCamera, savedLens)
        lensFilterRepository.addLensFilterLink(savedFilter, savedLens)
        return CameraLensFilterSeed(savedCamera, savedLens, savedFilter)
    }

    fun seedRollFrameLabel(
        roll: Roll = TestEntities.roll(),
        frame: Frame = TestEntities.frame(),
        label: Label = TestEntities.label(),
        filters: List<Filter> = emptyList()
    ): RollFrameLabelSeed {
        val savedLabel = if (label.id == 0L) labelRepository.addLabel(label) else label
        val savedRoll = rollRepository.addRoll(roll.copy(labels = roll.labels + savedLabel))
        val savedFilters = filters.map { filter ->
            if (filter.id == 0L) filterRepository.addFilter(filter) else filter
        }
        val savedFrame = frameRepository.addFrame(
            frame.copy(rollId = savedRoll.id, filters = savedFilters)
        )
        return RollFrameLabelSeed(savedRoll, savedFrame, savedLabel, savedFilters)
    }

    override fun close() = database.close()
}

internal data class CameraLensFilterSeed(
    val camera: Camera,
    val lens: Lens,
    val filter: Filter
)

internal data class RollFrameLabelSeed(
    val roll: Roll,
    val frame: Frame,
    val label: Label,
    val filters: List<Filter>
)
