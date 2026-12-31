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
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream

class RollZipWriterTest {

    @get:Rule
    val picturesDirectory = TemporaryFolder()

    private val json = """{"name": "Test roll name"}"""

    @Test
    fun zip_contains_json_and_referenced_pictures() {
        picture("frame1.jpg", byteArrayOf(1, 2, 3))
        picture("unreferenced.jpg", byteArrayOf(4, 5, 6))
        val frames = listOf(
            Frame(rollId = 1, count = 1, pictureFilename = "frame1.jpg"),
            Frame(rollId = 1, count = 2)
        )

        val (entries, missing) = writeZip(frames)

        assertEquals(listOf("roll.json", "frame1.jpg"), entries.map { it.first })
        assertEquals(json, entries[0].second.decodeToString())
        assertArrayEquals(byteArrayOf(1, 2, 3), entries[1].second)
        assertEquals(emptyList<Frame>(), missing)
    }

    @Test
    fun picture_shared_by_frames_is_added_once() {
        picture("shared.jpg", byteArrayOf(1, 2, 3))
        val frames = listOf(
            Frame(rollId = 1, count = 1, pictureFilename = "shared.jpg"),
            Frame(rollId = 1, count = 2, pictureFilename = "shared.jpg")
        )

        val (entries, _) = writeZip(frames)

        assertEquals(listOf("roll.json", "shared.jpg"), entries.map { it.first })
    }

    @Test
    fun missing_picture_is_skipped_and_reported() {
        picture("frame2.jpg", byteArrayOf(1, 2, 3))
        val frames = listOf(
            Frame(rollId = 1, count = 1, pictureFilename = "missing.jpg"),
            Frame(rollId = 1, count = 2, pictureFilename = "frame2.jpg")
        )

        val (entries, missing) = writeZip(frames)

        assertEquals(listOf("roll.json", "frame2.jpg"), entries.map { it.first })
        assertEquals(listOf(frames[0]), missing)
    }

    @Test
    fun null_pictures_directory_reports_referenced_pictures_as_missing() {
        val frames = listOf(
            Frame(rollId = 1, count = 1, pictureFilename = "frame1.jpg"),
            Frame(rollId = 1, count = 2)
        )

        val (entries, missing) = writeZip(frames, directory = null)

        assertEquals(listOf("roll.json"), entries.map { it.first })
        assertEquals(listOf(frames[0]), missing)
    }

    private fun picture(filename: String, bytes: ByteArray) =
        File(picturesDirectory.root, filename).writeBytes(bytes)

    /**
     * Write the zip and read back its entries in order, along with the reported frames.
     */
    private fun writeZip(
        frames: List<Frame>,
        directory: File? = picturesDirectory.root
    ): Pair<List<Pair<String, ByteArray>>, List<Frame>> {
        val outputStream = ByteArrayOutputStream()
        val missing = RollZipWriter()
            .write("roll.json", json, frames, directory, outputStream)
        val entries = ZipInputStream(ByteArrayInputStream(outputStream.toByteArray())).use { zip ->
            generateSequence { zip.nextEntry }
                .map { it.name to zip.readBytes() }
                .toList()
        }
        return entries to missing
    }
}
