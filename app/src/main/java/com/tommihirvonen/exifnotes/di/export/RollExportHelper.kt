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

package com.tommihirvonen.exifnotes.di.export

import android.content.Context
import androidx.documentfile.provider.DocumentFile
import com.tommihirvonen.exifnotes.core.entities.Frame
import com.tommihirvonen.exifnotes.core.entities.Roll
import com.tommihirvonen.exifnotes.di.pictures.ComplementaryPicturesDirectoryProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.io.OutputStreamWriter
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RollExportHelper @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val builder: RollExportBuilder,
    private val rollZipWriter: RollZipWriter,
    private val picturesDirectoryProvider: ComplementaryPicturesDirectoryProvider) {

    /**
     * @return the frames whose complementary picture was missing from the exported zip file
     */
    fun export(
        roll: Roll,
        options: List<RollExportOptionData>,
        targetDirectory: DocumentFile
    ): List<Frame> {
        val exports = builder.create(roll, options)
        var missing = emptyList<Frame>()
        exports.forEach { export ->
            val (option, filename, content) = export
            val file = when (option) {
                is RollExportOptionData.CSV -> {
                    targetDirectory.createFile("text/plain", filename)
                }
                is RollExportOptionData.ExifTool -> {
                    targetDirectory.createFile("text/plain", filename)
                }
                is RollExportOptionData.JSON -> {
                    targetDirectory.createFile("application/json", filename)
                }
                is RollExportOptionData.JSONZip -> {
                    missing = exportZip(export, targetDirectory)
                    return@forEach
                }
            } ?: return@forEach
            val stream = context.contentResolver.openOutputStream(file.uri) ?: return@forEach
            val writer = OutputStreamWriter(stream)
            writer.write(content)
            writer.flush()
            writer.close()
            stream.close()
        }
        return missing
    }

    private fun exportZip(export: RollExport, targetDirectory: DocumentFile): List<Frame> {
        val (_, filename, content, frames) = export
        val file = targetDirectory.createFile("application/zip", filename)
            ?: throw IOException("Could not create file $filename")
        try {
            val stream = context.contentResolver.openOutputStream(file.uri)
                ?: throw IOException("Could not open file $filename")
            val jsonFilename = "${File(filename).nameWithoutExtension}.json"
            return rollZipWriter.write(
                jsonFilename, content, frames, picturesDirectoryProvider.directory, stream
            )
        } catch (e: Exception) {
            // Do not leave an incomplete zip file behind.
            file.delete()
            throw e
        }
    }
}