/*
 * Exif Notes
 * Copyright (C) 2024  Tommi Hirvonen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.tommihirvonen.exifnotes.data.repositories

import android.content.ContentValues
import android.database.Cursor
import com.tommihirvonen.exifnotes.core.entities.Camera
import com.tommihirvonen.exifnotes.core.entities.Format
import com.tommihirvonen.exifnotes.core.entities.Increment
import com.tommihirvonen.exifnotes.core.entities.Lens
import com.tommihirvonen.exifnotes.core.entities.PartialIncrement
import com.tommihirvonen.exifnotes.data.Database
import com.tommihirvonen.exifnotes.data.constants.*
import com.tommihirvonen.exifnotes.data.dsl.*
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CameraRepository @Inject constructor(
    private val database: Database, private val lenses: LensRepository) {

    private fun Camera.fixedLensForSave(inheritedName: Boolean = false): Lens? {
        val fixed = lens ?: return null
        val useCameraName = inheritedName || (fixed.make.isNullOrBlank() && fixed.model.isNullOrBlank())
        // Both lens name columns are NOT NULL, even when only one part was entered.
        return fixed.copy(
            make = if (useCameraName) make else fixed.make.orEmpty().trim(),
            model = if (useCameraName) model else fixed.model.orEmpty().trim(),
            serialNumber = fixed.serialNumber?.takeIf(String::isNotBlank)
        )
    }

    fun addCamera(camera: Camera): Camera {
        val lens = camera.fixedLensForSave()?.let { lenses.addLens(it) }
        val id = database.insert(TABLE_CAMERAS, buildCameraContentValues(camera.copy(lens = lens)))
        return camera.copy(id = id, lens = lens)
    }

    private fun cameraMapper(cursor: Cursor, lensIds: (Long) -> HashSet<Long>): Camera {
        val id = cursor.getLong(KEY_CAMERA_ID)
        return Camera(
            id = id,
            make = cursor.getStringOrNull(KEY_CAMERA_MAKE),
            model = cursor.getStringOrNull(KEY_CAMERA_MODEL),
            serialNumber = cursor.getStringOrNull(KEY_CAMERA_SERIAL_NO),
            minShutter = cursor.getStringOrNull(KEY_CAMERA_MIN_SHUTTER),
            maxShutter = cursor.getStringOrNull(KEY_CAMERA_MAX_SHUTTER),
            shutterIncrements = Increment.from(cursor.getInt(KEY_CAMERA_SHUTTER_INCREMENTS)),
            exposureCompIncrements = PartialIncrement.from(cursor.getInt(
                KEY_CAMERA_EXPOSURE_COMP_INCREMENTS
            )),
            format = Format.from(cursor.getInt(KEY_CAMERA_FORMAT)),
            lens = cursor.getLongOrNull(KEY_LENS_ID)?.let(lenses::getLens),
            lensIds = lensIds(id)
        )
    }

    fun getCamera(cameraId: Long): Camera? {
        val lenses = database
            .from(TABLE_LINK_CAMERA_LENS)
            .select(KEY_LENS_ID)
            .where { KEY_CAMERA_ID eq cameraId }
            .map { it.getLong(KEY_LENS_ID) }
            .toHashSet()
        return database.from(TABLE_CAMERAS)
            .where { KEY_CAMERA_ID eq cameraId }
            .firstOrNull { cameraMapper(it) { lenses } }
    }

    val cameras: List<Camera> get() {
        val lenses = database
            .from(TABLE_LINK_CAMERA_LENS)
            .map { it.getLong(KEY_CAMERA_ID) to it.getLong(KEY_LENS_ID) }
            .groupBy(Pair<Long, Long>::first, Pair<Long, Long>::second)
        return database
            .from(TABLE_CAMERAS)
            .orderBy {
                KEY_CAMERA_MAKE.asc().ignoreCase()
                KEY_CAMERA_MODEL.asc().ignoreCase()
            }
            .map {
                cameraMapper(it) { id -> lenses[id]?.toHashSet() ?: HashSet() }
            }
    }

    fun deleteCamera(camera: Camera): Int {
        // In case of fixed lens cameras, also delete the lens from database.
        camera.lens?.let(lenses::deleteLens)
        return database
            .from(TABLE_CAMERAS)
            .where { KEY_CAMERA_ID eq camera.id }
            .delete()
    }

    fun isCameraBeingUsed(camera: Camera) = database
        .from(TABLE_ROLLS)
        .where { KEY_CAMERA_ID eq camera.id }
        .exists()

    fun updateCamera(camera: Camera): Pair<Int, Camera> {
        return database.writeTransaction {
            // Older fixed lenses store the camera's name. Compare both parts before a rename.
            val (previousLensId, inheritedName) = from(TABLE_CAMERAS)
                .select(KEY_LENS_ID, KEY_CAMERA_MAKE, KEY_CAMERA_MODEL)
                .where { KEY_CAMERA_ID eq camera.id }
                .firstOrNull { row ->
                    val id = row.getLongOrNull(KEY_LENS_ID) ?: 0L
                    val lens = camera.lens
                    val inherited = id > 0 && lens?.id == id &&
                        lens.make == row.getString(KEY_CAMERA_MAKE) &&
                        lens.model == row.getString(KEY_CAMERA_MODEL)
                    id to inherited
                } ?: (0L to false)

            // If the camera currently has a fixed lens, update/add it to the database.
            // This needs to be done first since the cameras table references the lenses table.
            val lens = camera.fixedLensForSave(inheritedName)
                ?.let { l ->
                    if (lenses.updateLens(l, this) == 0) {
                        lenses.addLens(l, this)
                    } else {
                        l
                    }
                }
            val contentValues = buildCameraContentValues(camera.copy(lens = lens))
            val affectedRows = this
                .from(TABLE_CAMERAS)
                .where { KEY_CAMERA_ID eq camera.id }
                .update(contentValues)
            if (affectedRows == 0) {
                // If there are no affected rows, then the camera does not yet exist
                // in the database. Returning here rolls back the transaction.
                return 0 to camera
            }

            // If the camera now has a fixed lens (converted from an interchangeable-lens camera),
            // delete any compatible interchangeable-lens links without deleting those lenses.
            val convertedToFixedLens = previousLensId == 0L && lens != null
            if (convertedToFixedLens) {
                this.from(TABLE_LINK_CAMERA_LENS)
                    .where { KEY_CAMERA_ID eq camera.id }
                    .delete()
            }

            // If the camera's current lens is null, delete the old fixed lens from the database.
            if (previousLensId > 0 && camera.lens == null) {
                lenses.deleteLens(Lens(id = previousLensId), this)
            }

            // Camera and possible fixed lens were updated completely.
            // Commit transaction and return affected row count.
            val updatedCamera = if (convertedToFixedLens) {
                camera.copy(lens = lens, lensIds = HashSet())
            } else {
                camera.copy(lens = lens)
            }
            affectedRows to updatedCamera
        }
    }

    fun getLinkedLenses(camera: Camera): List<Lens> {
        val lensIds = database
            .from(TABLE_LINK_CAMERA_LENS)
            .select(KEY_LENS_ID)
            .where { KEY_CAMERA_ID eq camera.id }
            .map { it.getLong(KEY_LENS_ID) }
        return lensIds
            .mapNotNull(lenses::getLens)
            .sortedWith(compareBy(Lens::make).thenBy(Lens::model))
    }

    private fun buildCameraContentValues(camera: Camera) = ContentValues().apply {
        put(KEY_CAMERA_MAKE, camera.make)
        put(KEY_CAMERA_MODEL, camera.model)
        put(KEY_CAMERA_SERIAL_NO, camera.serialNumber)
        put(KEY_CAMERA_MIN_SHUTTER, camera.minShutter)
        put(KEY_CAMERA_MAX_SHUTTER, camera.maxShutter)
        put(KEY_CAMERA_SHUTTER_INCREMENTS, camera.shutterIncrements.ordinal)
        put(KEY_CAMERA_EXPOSURE_COMP_INCREMENTS, camera.exposureCompIncrements.ordinal)
        put(KEY_CAMERA_FORMAT, camera.format.ordinal)
        val lens = camera.lens
        if (lens != null) put(KEY_LENS_ID, lens.id)
        else putNull(KEY_LENS_ID)
    }
}