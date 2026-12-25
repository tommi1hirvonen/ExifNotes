package com.tommihirvonen.exifnotes.screens.settings

import android.content.Context
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

interface SettingsWorkScheduler {
    fun enqueue(request: OneTimeWorkRequest)
}

@Singleton
class WorkManagerSettingsScheduler @Inject constructor(
    private val workManager: WorkManager
) : SettingsWorkScheduler {
    override fun enqueue(request: OneTimeWorkRequest) {
        workManager.enqueue(request)
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SettingsWorkSchedulerModule {
    @Binds
    @Singleton
    abstract fun bindSettingsWorkScheduler(implementation: WorkManagerSettingsScheduler): SettingsWorkScheduler

    companion object {
        @Provides
        @Singleton
        fun provideWorkManager(@ApplicationContext context: Context): WorkManager = WorkManager.getInstance(context)
    }
}
