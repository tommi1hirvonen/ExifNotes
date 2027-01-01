/*
 * Exif Notes
 * Copyright (C) 2027 Tommi Hirvonen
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

import android.system.ErrnoException
import android.system.Os
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import java.util.zip.ZipException
import java.util.zip.ZipFile

internal class ComplementaryPicturesImport(
    directory: File,
    private val openStagedFile: (File) -> OutputStream = File::outputStream,
    private val installPicture: (File, File) -> Unit = ::rename
) {
    private val pictures = directory.canonicalFile
    private val workspace = File(pictures.parentFile, ".complementary-pictures-import")
    private val staging = File(workspace, "staging")
    private val pending = File(workspace, "pending")

    suspend fun run(
        openArchive: () -> InputStream,
        checkActive: () -> Unit,
        onProgress: suspend (completed: Int, total: Int) -> Unit
    ) = importMutex.withLock {
        checkActive()
        commitMutex.withLock {
            recoverPending()
            clearStaging()
            makeDirectory(staging)
        }
        try {
            val archive = File(staging, "archive.zip")
            openArchive().use { input ->
                archive.outputStream().use { input.copyChecked(it, checkActive) }
            }
            val entries = extract(archive, checkActive, onProgress)
            delete(archive)
            commitMutex.withLock {
                commit(entries, checkActive)
            }
        } finally {
            discardStaging()
        }
    }

    suspend fun recover(afterRecovery: () -> Unit = {}) = commitMutex.withLock {
        recoverPending()
        // An import that is still extracting owns the staging directory.
        if (importMutex.tryLock()) {
            try {
                discardStaging()
            } finally {
                importMutex.unlock()
            }
        }
        afterRecovery()
    }

    private fun commit(entries: Entries, checkActive: () -> Unit) {
        val journal = prepareCommit(entries, checkActive)
        File(staging, "journal.json").writeText(Json.encodeToString(journal))
        checkActive()
        rename(staging, pending)
        try {
            for (path in journal.newDirectories) {
                checkActive()
                makeDirectory(destination(path))
            }
            for ((path, _) in journal.files) {
                checkActive()
                installPicture(File(pending, "files/$path"), destination(path))
            }
            checkActive()
            // Renaming the whole workspace marks the commit before cleanup can remove backups.
            rename(pending, staging)
        } catch (failure: Exception) {
            try {
                recoverPending()
            } catch (rollbackFailure: Exception) {
                failure.addSuppressed(rollbackFailure)
            }
            throw failure
        }
    }

    private suspend fun extract(
        archive: File,
        checkActive: () -> Unit,
        onProgress: suspend (completed: Int, total: Int) -> Unit
    ): Entries = withContext(Dispatchers.IO) {
        ZipFile(archive).use { zip ->
            val total = zip.size()
            if (total == 0) throw ZipException("Empty picture archive")
            onProgress(0, total)
            val files = linkedSetOf<String>()
            val directories = mutableSetOf<String>()
            zip.entries().asSequence().forEachIndexed { index, entry ->
                checkActive()
                val path = entryPath(entry.name)
                val staged = File(staging, "files/$path")
                if (entry.isDirectory) {
                    directories.add(path)
                    makeDirectory(staged)
                } else {
                    if (!files.add(path) || staged.exists()) {
                        throw ZipException("Conflicting picture entry: ${entry.name}")
                    }
                    makeDirectory(checkNotNull(staged.parentFile))
                }

                val crc = CRC32()
                val size = CheckedInputStream(zip.getInputStream(entry), crc).use { input ->
                    if (entry.isDirectory) {
                        if (input.read() != -1) throw ZipException("Directory entry contains data")
                        0L
                    } else {
                        openStagedFile(staged).use { input.copyChecked(it, checkActive) }
                    }
                }
                if (size != entry.size || crc.value != entry.crc) {
                    throw ZipException("Damaged picture entry: ${entry.name}")
                }

                generateSequence(path.substringBeforeLast('/', "")) {
                    it.substringBeforeLast('/', "")
                }.takeWhile { it.isNotEmpty() }.forEach { directories.add(it) }
                onProgress(index + 1, total)
            }
            Entries(files, directories)
        }
    }

    private fun prepareCommit(entries: Entries, checkActive: () -> Unit): Journal {
        val newDirectories = entries.directories.sortedBy { path -> path.count { it == '/' } }
            .filter { path ->
                checkActive()
                val target = destination(path)
                if (target.exists() && !target.isDirectory) {
                    throw IOException("Picture directory conflicts with a file: $path")
                }
                !target.exists()
            }
        val files = entries.files.map { path ->
            checkActive()
            val target = destination(path)
            val hadOriginal = target.exists()
            if (hadOriginal) {
                if (!target.isFile) throw IOException("Picture conflicts with a directory: $path")
                val backup = File(staging, "originals/$path")
                makeDirectory(checkNotNull(backup.parentFile))
                target.inputStream().use { input ->
                    backup.outputStream().use { input.copyChecked(it, checkActive) }
                }
            }
            PictureChange(path, hadOriginal)
        }
        return Journal(files, newDirectories)
    }

    private fun recoverPending() {
        if (pending.exists()) {
            val journal = Json.decodeFromString<Journal>(File(pending, "journal.json").readText())
            for ((path, existed) in journal.files.asReversed()) {
                // A missing staged file means it was installed before the interruption.
                if (File(pending, "files/$path").exists()) continue
                val target = destination(path)
                if (existed) {
                    val backup = File(pending, "originals/$path")
                    // A missing backup means a previous rollback already restored this file.
                    if (backup.exists()) rename(backup, target)
                } else {
                    delete(target)
                }
            }
            for (path in journal.newDirectories.asReversed()) {
                delete(destination(path))
            }
            rename(pending, staging)
        }
    }

    private fun clearStaging() {
        discardStaging()
        if (staging.exists()) throw IOException("Could not clear previous picture import workspace")
    }

    private fun discardStaging() {
        if (!staging.deleteRecursively()) {
            Log.w("PicturesImport", "Could not clear temporary picture import files")
        }
    }

    private fun destination(path: String): File {
        val target = File(pictures, path)
        if (entryPath(path) != path || target.canonicalFile != target) {
            throw SecurityException("Invalid picture destination: $path")
        }
        return target
    }

    private data class Entries(val files: Set<String>, val directories: Set<String>)

    @Serializable
    private data class PictureChange(val path: String, val existed: Boolean)

    @Serializable
    private data class Journal(val files: List<PictureChange>, val newDirectories: List<String>)

    private companion object {
        val importMutex = Mutex()
        val commitMutex = Mutex()

        fun entryPath(name: String): String {
            val parts = name.split('/')
            if (name.startsWith('/') || parts.contains("..") || '\u0000' in name) {
                throw SecurityException("Invalid picture entry path: $name")
            }
            val path = parts.filter { it.isNotEmpty() && it != "." }.joinToString("/")
            if (path.isEmpty()) throw ZipException("Empty picture entry path")
            return path
        }

        fun rename(source: File, target: File) {
            try {
                Os.rename(source.path, target.path)
            } catch (e: ErrnoException) {
                throw IOException("Could not rename $source to $target", e)
            }
        }

        fun makeDirectory(directory: File) {
            if (!directory.mkdirs() && !directory.isDirectory) {
                throw IOException("Could not create directory: $directory")
            }
        }

        fun delete(file: File) {
            if (!file.delete() && file.exists()) throw IOException("Could not delete: $file")
        }

        fun InputStream.copyChecked(output: OutputStream, checkActive: () -> Unit): Long {
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var copied = 0L
            while (true) {
                checkActive()
                val count = read(buffer)
                if (count == -1) return copied
                output.write(buffer, 0, count)
                copied += count
            }
        }
    }
}
