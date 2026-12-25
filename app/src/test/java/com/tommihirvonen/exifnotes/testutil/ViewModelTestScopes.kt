package com.tommihirvonen.exifnotes.testutil

import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.junit.Assert.assertTrue
import org.robolectric.Shadows.shadowOf

/** Cancels viewModelScope jobs and waits for them to finish after each test. */
class ViewModelTestScopes {
    private val scopes = mutableListOf<CoroutineScope>()

    fun <T : ViewModel> track(viewModel: T): T = viewModel.also { scopes += it.viewModelScope }

    fun cancelAll(timeoutMillis: Long = 3_000) {
        val jobs = scopes.mapNotNull { it.coroutineContext[Job] }
        scopes.clear()
        jobs.forEach { it.cancel() }
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (jobs.any { !it.isCompleted } && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(
            "ViewModel coroutine scopes did not finish within ${timeoutMillis}ms",
            jobs.all { it.isCompleted }
        )
    }
}
