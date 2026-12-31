/*
 * Exif Notes
 * Copyright (C) 2026 Exif Notes Contributors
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

package com.tommihirvonen.exifnotes.di.export

import com.tommihirvonen.exifnotes.core.entities.Frame
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Writes a roll's JSON export and the complementary pictures of its frames to a zip file.
 */
@Singleton
class RollZipWriter @Inject constructor() {

    /**
     * Get the frames whose complementary picture can not be found in the pictures directory.
     */
    fun getFramesMissingPicture(frames: List<Frame>, picturesDirectory: File?): List<Frame> =
        if (picturesDirectory == null) {
            frames.filter { it.pictureFilename != null }
        } else {
            frames.filter { frame ->
                frame.pictureFilename?.let { !File(picturesDirectory, it).isFile } ?: false
            }
        }

    /**
     * Writes the zip file and closes the output stream. Missing pictures are skipped.
     *
     * @return the frames whose complementary picture was missing
     */
    fun write(
        jsonFilename: String,
        json: String,
        frames: List<Frame>,
        picturesDirectory: File?,
        outputStream: OutputStream
    ): List<Frame> {
        val missing = getFramesMissingPicture(frames, picturesDirectory)
        // Multiple frames can reference the same picture, but zip entries have to be unique.
        val pictureFilenames = (frames - missing.toSet()).mapNotNull(Frame::pictureFilename).distinct()
        ZipOutputStream(outputStream.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(jsonFilename))
            zip.write(json.toByteArray())
            pictureFilenames.forEach { filename ->
                File(picturesDirectory, filename).inputStream().use { inputStream ->
                    zip.putNextEntry(ZipEntry(filename))
                    inputStream.copyTo(zip)
                }
            }
        }
        return missing
    }
}
