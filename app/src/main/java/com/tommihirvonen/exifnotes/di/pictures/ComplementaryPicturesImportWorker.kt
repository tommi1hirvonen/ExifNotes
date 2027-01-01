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
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.tommihirvonen.exifnotes.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException

class ComplementaryPicturesImportWorker(
    private val context: Context,
    parameters: WorkerParameters
) : CoroutineWorker(context, parameters) {

    companion object {
        const val TARGET_URI = "TARGET_URI"
    }

    private val complementaryPicturesDirectoryProvider =
        ComplementaryPicturesDirectoryProvider(context)

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private val channelId = "exif_notes_complementary_pictures_import"

    private val progressNotificationId = 10
    private val resultNotificationId = 11

    private var progress = 0
    private var total = 0

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val title = applicationContext
            .getString(R.string.NotificationComplementaryPicturesImportTitle)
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
        val picturesUri = inputData.getString(TARGET_URI)?.toUri()
            ?: return Result.failure()

        val succeeded = withContext(Dispatchers.IO) {
            val checkActive = {
                ensureActive()
                if (isStopped) throw CancellationException("Picture import stopped")
            }
            try {
                val targetDirectory = complementaryPicturesDirectoryProvider.directory
                    ?: throw IOException("Picture directory is unavailable")
                val pictureImport = ComplementaryPicturesImport(targetDirectory)
                if (runAttemptCount > 0) {
                    pictureImport.recover()
                    return@withContext false
                }
                pictureImport.run(
                    openArchive = {
                        applicationContext.contentResolver.openInputStream(picturesUri)
                            ?: throw IOException("Could not open picture archive")
                    },
                    checkActive = checkActive
                ) { completed, entryCount ->
                    progress = completed
                    total = entryCount
                    setForeground(getForegroundInfo())
                }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("PicturesImport", "Could not import complementary pictures", e)
                false
            }
        }

        with(NotificationManagerCompat.from(applicationContext)) {
            val notification = createResultNotification(succeeded)
            if (ActivityCompat.checkSelfPermission(context,
                    Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                return@with
            }
            notify(resultNotificationId, notification)
        }

        return if (succeeded) Result.success() else Result.failure()
    }

    private fun createResultNotification(success: Boolean): Notification {
        val (title, message) = if (success) {
            applicationContext.getString(R.string.NotificationComplementaryPicturesImportSuccessTitle) to
                    applicationContext.getString(R.string.NotificationComplementaryPicturesImportSuccessMessage)
        } else {
            applicationContext.getString(R.string.NotificationComplementaryPicturesImportFailTitle) to
                    applicationContext.getString(R.string.NotificationComplementaryPicturesImportFailMessage)
        }
        // Create a Notification channel if necessary
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            createChannel()
        }
        return NotificationCompat.Builder(applicationContext, channelId)
            .setContentTitle(title)
            .setTicker(title)
            .setContentText(message)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSmallIcon(R.drawable.ic_notification_icon)
            .build()
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun createChannel() {
        val name = applicationContext
            .getString(R.string.NotificationComplementaryPicturesImportName)
        val descriptionText = applicationContext
            .getString(R.string.NotificationComplementaryPicturesImportDescription)
        val importance = NotificationManager.IMPORTANCE_LOW
        val channel = NotificationChannel(channelId, name, importance)
        channel.description = descriptionText
        notificationManager.createNotificationChannel(channel)
    }
}
