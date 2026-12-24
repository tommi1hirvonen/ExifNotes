package com.tommihirvonen.exifnotes.screens.settings

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

interface SettingsDocumentGateway {
    @Throws(IOException::class) fun displayName(uri: Uri): String?
    @Throws(IOException::class) fun openInput(uri: Uri): InputStream?
    @Throws(IOException::class) fun openOutput(uri: Uri): OutputStream?
    @Throws(IOException::class) fun cacheCopy(uri: Uri): File
}

@Singleton
class ContentResolverSettingsDocumentGateway @Inject constructor(
    @ApplicationContext private val context: Context
) : SettingsDocumentGateway {
    override fun displayName(uri: Uri): String? {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) return cursor.getString(index)
            }
        }
        return null
    }

    override fun openInput(uri: Uri): InputStream? = context.contentResolver.openInputStream(uri)
    override fun openOutput(uri: Uri): OutputStream? = context.contentResolver.openOutputStream(uri)

    override fun cacheCopy(uri: Uri): File {
        val input = openInput(uri) ?: throw IOException("Could not open source document")
        val outputFile = File.createTempFile("database", ".db", context.externalCacheDir)
        input.use { source -> FileOutputStream(outputFile).use { destination -> source.copyTo(destination) } }
        return outputFile
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SettingsDocumentGatewayModule {
    @Binds
    @Singleton
    abstract fun bindSettingsDocumentGateway(
        implementation: ContentResolverSettingsDocumentGateway
    ): SettingsDocumentGateway
}
