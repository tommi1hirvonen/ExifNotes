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

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.tommihirvonen.exifnotes.R
import com.tommihirvonen.exifnotes.core.entities.Frame
import com.tommihirvonen.exifnotes.core.entities.Roll
import com.tommihirvonen.exifnotes.data.repositories.FrameRepository
import com.tommihirvonen.exifnotes.di.pictures.ComplementaryPicturesDirectoryProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RollShareIntentBuilder @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val builder: RollExportBuilder,
    private val frameRepository: FrameRepository,
    private val rollZipWriter: RollZipWriter,
    private val picturesDirectoryProvider: ComplementaryPicturesDirectoryProvider) {

    /**
     * Get the frames whose complementary picture will be missing from the shared zip file.
     */
    fun getFramesMissingPicture(roll: Roll, options: List<RollExportOptionData>): List<Frame> =
        if (options.contains(RollExportOptionData.JSONZip)) {
            rollZipWriter.getFramesMissingPicture(
                frameRepository.getFrames(roll), picturesDirectoryProvider.directory
            )
        } else {
            emptyList()
        }

    fun create(roll: Roll, options: List<RollExportOptionData>): Intent? {

        if (options.isEmpty()) {
            return null
        }

        //Create the Intent to be shared, no initialization yet
        val shareIntent: Intent

        //Get the external storage path (not the same as SD card)
        val externalStorageDir = context.getExternalFilesDir(null)

        val exports = builder.create(roll, options)
        val files: List<File>
        try {
            files = exports.map { export ->
                val (option, filename, content, frames) = export
                if (option is RollExportOptionData.JSONZip) {
                    val file = File(context.externalCacheDir, filename)
                    val jsonFilename = "${file.nameWithoutExtension}.json"
                    rollZipWriter.write(
                        jsonFilename, content, frames,
                        picturesDirectoryProvider.directory, file.outputStream()
                    )
                    file
                } else {
                    val file = File(externalStorageDir, filename)
                    file.writeText(content)
                    file
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            // This can be called from a background thread, but toasts need the main thread.
            ContextCompat.getMainExecutor(context).execute {
                Toast.makeText(context, R.string.ErrorExporting, Toast.LENGTH_SHORT).show()
            }
            return null
        }

        val containsZip = options.contains(RollExportOptionData.JSONZip)

        if (files.count() == 1) {
            // Only one file is being shared

            shareIntent = Intent(Intent.ACTION_SEND)
            shareIntent.type = if (containsZip) "application/zip" else "text/plain"
            val file = files.first()

            //Android Nougat requires that the file is given via FileProvider
            val uri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                FileProvider.getUriForFile(context, context.applicationContext
                    .packageName + ".provider", file)
            } else {
                Uri.fromFile(file)
            }
            shareIntent.putExtra(Intent.EXTRA_STREAM, uri)
            shareIntent.clipData = ClipData.newUri(context.contentResolver, file.name, uri)
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            // Multiple files are being shared

            shareIntent = Intent(Intent.ACTION_SEND_MULTIPLE)
            shareIntent.type = if (containsZip) "*/*" else "text/plain"

            val uris = files.map { file ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    FileProvider.getUriForFile(context, context.applicationContext
                        .packageName + ".provider", file)
                } else {
                    Uri.fromFile(file)
                }
            }
            val arrayList = arrayListOf<Uri>().apply {
                addAll(uris)
            }
            shareIntent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayList)
            shareIntent.clipData = ClipData.newUri(
                context.contentResolver, files.first().name, uris.first()
            ).apply {
                uris.drop(1).forEach { uri -> addItem(ClipData.Item(uri)) }
            }
            shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return shareIntent
    }
}