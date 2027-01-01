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

package com.tommihirvonen.exifnotes.di.pictures

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Context.NOTIFICATION_SERVICE
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.tommihirvonen.exifnotes.R
import com.tommihirvonen.exifnotes.data.repositories.FrameRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.CoroutineContext

class ComplementaryPicturesExportWorker internal constructor(
    private val context: Context,
    parameters: WorkerParameters,
    private val readFilenames: () -> List<String>
) : CoroutineWorker(context, parameters) {

    // WorkManager's default WorkerFactory calls this constructor by reflection.
    @Suppress("unused")
    constructor(context: Context, parameters: WorkerParameters) : this(context, parameters, {
        EntryPointAccessors
            .fromApplication(context.applicationContext, ExportWorkerEntryPoint::class.java)
            .frameRepository()
            .complementaryPictureFilenames
    })

    companion object {
        const val TARGET_URI = "TARGET_URI"
        private const val LOG_TAG = "PicturesExportWorker"
    }

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ExportWorkerEntryPoint {
        fun frameRepository(): FrameRepository
    }

    private val notificationManager =
        context.getSystemService(NOTIFICATION_SERVICE) as NotificationManager

    private val channelId = "exif_notes_complementary_pictures_export"

    private val progressNotificationId = 2
    private val resultNotificationId = 1

    private var progress = 0
    private var total = 0

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val title = applicationContext
            .getString(R.string.NotificationComplementaryPicturesExportTitle)
        val cancel = applicationContext.getString(R.string.Cancel)
        // This PendingIntent can be used to cancel the worker
        val intent = WorkManager.getInstance(applicationContext)
            .createCancelPendingIntent(id)

        // Create a Notification channel if necessary
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            createChannel()
        }

        val message = "$progress/$total"
        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setContentTitle(title)
            .setTicker(title)
            .setContentText(message)
            .setProgress(total, progress, false)
            .setOngoing(true)
            .setSmallIcon(R.drawable.ic_notification_icon)
            .addAction(android.R.drawable.ic_delete, cancel, intent)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(progressNotificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(progressNotificationId, notification)
        }
    }

    override suspend fun doWork(): Result {
        val targetUri = inputData.getString(TARGET_URI)?.toUri()
        val outcome = try {
            if (targetUri == null || runAttemptCount > 0) {
                PicturesExportOutcome(PicturesExportStatus.FAILED)
            } else {
                exportPictures(targetUri)
            }
        } catch (e: IOException) {
            exportFailure(e)
        } catch (e: SecurityException) {
            exportFailure(e)
        } catch (e: SQLiteException) {
            exportFailure(e)
        }
        currentCoroutineContext().ensureActive()

        if (!outcome.hasArchive && targetUri != null && runAttemptCount == 0) {
            withContext(Dispatchers.IO) { deleteUnusedDestination(targetUri) }
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ActivityCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            try {
                NotificationManagerCompat.from(applicationContext)
                    .notify(resultNotificationId, createResultNotification(outcome))
            } catch (e: SecurityException) {
                Log.w(LOG_TAG, "Could not post export result", e)
            }
        }

        val outputData = outcome.toData()
        return when (outcome.status) {
            PicturesExportStatus.ALL_MISSING, PicturesExportStatus.FAILED -> Result.failure(outputData)
            else -> Result.success(outputData)
        }
    }

    private fun exportFailure(exception: Exception): PicturesExportOutcome {
        Log.w(LOG_TAG, "Could not export complementary pictures", exception)
        return PicturesExportOutcome(PicturesExportStatus.FAILED)
    }

    private suspend fun exportPictures(targetUri: Uri): PicturesExportOutcome = withContext(Dispatchers.IO) {
        val filenames = readFilenames().toSet()
        if (filenames.isEmpty()) {
            return@withContext PicturesExportOutcome(PicturesExportStatus.NOTHING_TO_EXPORT)
        }

        val picturesDirectory = ComplementaryPicturesDirectoryProvider(context).directory
            ?: throw IOException("Pictures directory is unavailable")
        val pictureFiles = picturesDirectory.listFiles { _, name -> name in filenames }
            ?: throw IOException("Could not list the pictures directory")
        val missing = filenames.size - pictureFiles.size
        if (pictureFiles.isEmpty()) {
            return@withContext PicturesExportOutcome(PicturesExportStatus.ALL_MISSING, missing = missing)
        }

        total = pictureFiles.size
        setForeground(getForegroundInfo())

        val exportContext = currentCoroutineContext()
        val cacheDirectory = applicationContext.externalCacheDir ?: applicationContext.cacheDir
        val tempFile = File.createTempFile("complementary_pictures", ".zip", cacheDirectory)
        try {
            ZipOutputStream(tempFile.outputStream().buffered()).use { output ->
                pictureFiles.forEachIndexed { index, file ->
                    if (!file.isFile) throw IOException("Referenced picture is not a regular file")
                    file.inputStream().buffered().use { input ->
                        output.putNextEntry(ZipEntry(file.name))
                        copyWhileActive(input, output, exportContext)
                        output.closeEntry()
                    }
                    progress = index + 1
                    setForeground(getForegroundInfo())
                }
            }

            exportContext.ensureActive()
            val output = applicationContext.contentResolver.openOutputStream(targetUri, "wt")
                ?: throw IOException("Could not open the export destination")
            output.use { destination ->
                tempFile.inputStream().use { input -> copyWhileActive(input, destination, exportContext) }
            }
        } finally {
            tempFile.delete()
        }

        val status = if (missing == 0) PicturesExportStatus.COMPLETE else PicturesExportStatus.INCOMPLETE
        PicturesExportOutcome(status, written = pictureFiles.size, missing = missing)
    }

    private fun copyWhileActive(input: InputStream, output: OutputStream, exportContext: CoroutineContext) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            exportContext.ensureActive()
            val count = input.read(buffer)
            if (count < 0) return
            output.write(buffer, 0, count)
        }
    }

    private fun deleteUnusedDestination(uri: Uri) {
        try {
            if (DocumentsContract.isDocumentUri(context, uri)) {
                DocumentsContract.deleteDocument(context.contentResolver, uri)
            }
        } catch (e: IOException) {
            Log.w(LOG_TAG, "Could not remove unused export destination", e)
        } catch (e: RuntimeException) {
            Log.w(LOG_TAG, "Could not remove unused export destination", e)
        }
    }

    private fun createResultNotification(outcome: PicturesExportOutcome): Notification {
        val title = applicationContext.getString(outcome.status.title)
        val message = outcome.message(applicationContext)
        // Create a Notification channel if necessary
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            createChannel()
        }
        return NotificationCompat.Builder(applicationContext, channelId)
            .setContentTitle(title)
            .setTicker(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSmallIcon(R.drawable.ic_notification_icon)
            .build()
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun createChannel() {
        val name = applicationContext
            .getString(R.string.NotificationComplementaryPicturesExportName)
        val descriptionText = applicationContext
            .getString(R.string.NotificationComplementaryPicturesExportDescription)
        val importance = NotificationManager.IMPORTANCE_LOW
        val channel = NotificationChannel(channelId, name, importance)
        channel.description = descriptionText
        notificationManager.createNotificationChannel(channel)
    }
}

internal enum class PicturesExportStatus(val title: Int, val message: Int) {
    NOTHING_TO_EXPORT(R.string.PicturesExportNothingTitle, R.string.PicturesExportNothingMessage),
    COMPLETE(R.string.NotificationComplementaryPicturesExportSuccessTitle, R.string.PicturesExportCompleteMessage),
    INCOMPLETE(R.string.PicturesExportIncompleteTitle, R.string.PicturesExportIncompleteMessage),
    ALL_MISSING(R.string.NotificationComplementaryPicturesExportFailTitle, R.string.PicturesExportAllMissingMessage),
    FAILED(R.string.NotificationComplementaryPicturesExportFailTitle, R.string.PicturesExportFailedMessage)
}

internal data class PicturesExportOutcome(
    val status: PicturesExportStatus,
    val written: Int = 0,
    val missing: Int = 0
) {
    val hasArchive: Boolean
        get() = status == PicturesExportStatus.COMPLETE || status == PicturesExportStatus.INCOMPLETE

    fun message(context: Context): String = when (status) {
        PicturesExportStatus.COMPLETE -> context.getString(status.message, written)
        PicturesExportStatus.INCOMPLETE -> context.getString(status.message, written, missing)
        PicturesExportStatus.ALL_MISSING -> context.getString(status.message, missing)
        else -> context.getString(status.message)
    }

    fun toData(): Data = workDataOf("status" to status.name, "written" to written, "missing" to missing)

    companion object {
        fun fromData(data: Data): PicturesExportOutcome {
            val name = data.getString("status")
            val status = PicturesExportStatus.entries.firstOrNull { it.name == name }
                ?: PicturesExportStatus.FAILED
            return PicturesExportOutcome(status, data.getInt("written", 0), data.getInt("missing", 0))
        }
    }
}
