package com.tommihirvonen.exifnotes.testutil

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel

/** Cancels viewModelScope jobs after each test, including background repository loads. */
class ViewModelTestScopes {
    private val scopes = mutableListOf<CoroutineScope>()

    fun <T : ViewModel> track(viewModel: T): T = viewModel.also { scopes += it.viewModelScope }

    fun cancelAll() {
        scopes.forEach { it.cancel() }
        scopes.clear()
    }
}
