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

package com.tommihirvonen.exifnotes.screens.main

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tommihirvonen.exifnotes.R
import com.tommihirvonen.exifnotes.core.entities.Label
import com.tommihirvonen.exifnotes.core.entities.Roll
import com.tommihirvonen.exifnotes.core.entities.RollFilterMode
import com.tommihirvonen.exifnotes.core.entities.RollSortMode
import com.tommihirvonen.exifnotes.core.entities.sorted
import com.tommihirvonen.exifnotes.data.repositories.LabelRepository
import com.tommihirvonen.exifnotes.data.repositories.RollCounts
import com.tommihirvonen.exifnotes.data.repositories.RollRepository
import com.tommihirvonen.exifnotes.di.EventBus
import com.tommihirvonen.exifnotes.util.LoadState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    application: Application,
    private val rollRepository: RollRepository,
    private val labelRepository: LabelRepository,
    private val eventBus: EventBus
) : AndroidViewModel(application) {

    val rolls: StateFlow<LoadState<List<Roll>>> get() = mRolls
    val selectedRolls: StateFlow<HashSet<Roll>> get() = mSelectedRolls
    val labels: StateFlow<List<Label>> get() = mLabels
    val rollCounts: StateFlow<RollCounts> get() = mRollCounts
    val toolbarSubtitle: StateFlow<String> get() = mToolbarSubtitle
    val rollFilterMode: StateFlow<RollFilterMode> get() = mRollFilterMode
    val rollSortMode: StateFlow<RollSortMode> get() = mRollSortMode

    private val mRolls = MutableStateFlow<LoadState<List<Roll>>>(LoadState.InProgress())
    private val mSelectedRolls = MutableStateFlow(hashSetOf<Roll>())
    private val mLabels = MutableStateFlow(emptyList<Label>())
    private val mRollCounts = MutableStateFlow(RollCounts(0, 0, 0))
    private val mToolbarSubtitle = MutableStateFlow(context.resources.getString(R.string.ActiveRolls))
    private val mRollFilterMode = MutableStateFlow<RollFilterMode>(RollFilterMode.Active)
    private val mRollSortMode = MutableStateFlow(RollSortMode.Date)

    private val context get() = getApplication<Application>()
    private var rollList = emptyList<Roll>()
    private var loadRollsJob: Job? = null
    private var rollsGeneration = 0L

    init {
        loadAll()
        viewModelScope.launch {
            eventBus.frameCountRefreshEvents.collect(::refreshFrameCount)
        }
    }

    fun toggleRollSelection(roll: Roll) {
        val rolls = selectedRolls.value.toHashSet()
        if (rolls.contains(roll)) {
            rolls.remove(roll)
        } else {
            rolls.add(roll)
        }
        mSelectedRolls.value = rolls
    }

    fun toggleRollSelectionAll() {
        mSelectedRolls.value = rollList.toHashSet()
    }

    fun toggleRollSelectionNone() {
        mSelectedRolls.value = hashSetOf()
    }

    fun setRollFilterMode(rollFilterMode: RollFilterMode) {
        mRollFilterMode.value = rollFilterMode
        val text = when(rollFilterMode) {
            is RollFilterMode.Active -> context.resources.getString(R.string.ActiveRolls)
            is RollFilterMode.Archived -> context.resources.getString(R.string.ArchivedRolls)
            is RollFilterMode.All -> context.resources.getString(R.string.AllRolls)
            is RollFilterMode.Favorites -> context.resources.getString(R.string.Favorites)
            is RollFilterMode.HasLabel -> rollFilterMode.label.name
        }
        mToolbarSubtitle.value = text
        launchLoadRolls()
    }

    fun setRollSortMode(rollSortMode: RollSortMode) {
        mRollSortMode.value = rollSortMode
        rollList = rollList.sorted(rollSortMode)
        mRolls.value = LoadState.Success(rollList)
    }

    fun loadAll() {
        launchLoadRolls()
        viewModelScope.launch {
            loadRollCounts()
            loadLabels()
        }
    }

    fun submitRoll(value: Roll) {
        val roll = if (rollRepository.updateRoll(value) == 0) {
            rollRepository.addRoll(value)
        } else {
            value
        }
        invalidateOrReloadRolls()
        val filterMode = mRollFilterMode.value
        val removeRollFromList = when {
            filterMode == RollFilterMode.Active && roll.archived -> true
            filterMode == RollFilterMode.Archived && !roll.archived -> true
            filterMode == RollFilterMode.Favorites && !roll.favorite -> true
            filterMode is RollFilterMode.HasLabel -> {
                !roll.labels.any { filterMode.label.id == it.id }
            }
            else -> false
        }
        if (removeRollFromList) {
            rollList = rollList.filterNot { it.id == roll.id }
            mRolls.value = LoadState.Success(rollList)
        } else {
            replaceRoll(roll)
        }
        viewModelScope.launch {
            loadRollCounts()
            loadLabels()
        }
    }

    fun deleteRoll(roll: Roll) {
        rollRepository.deleteRoll(roll)
        invalidateOrReloadRolls()
        rollList = rollList.filterNot { it.id == roll.id }
        mSelectedRolls.value = mSelectedRolls.value.filterNot { it.id == roll.id }.toHashSet()
        mRolls.value = LoadState.Success(rollList)
        viewModelScope.launch {
            loadRollCounts()
            loadLabels()
        }
    }

    fun submitLabel(value: Label) {
        val label = if (labelRepository.updateLabel(value) == 0) {
            labelRepository.addLabel(value)
        } else {
            value
        }
        val labels = labels.value
            .filter { it.id != label.id }
            .plus(label)
            .sortedBy { it.name }
        mLabels.value = labels
    }

    fun deleteLabel(label: Label) {
        labelRepository.deleteLabel(label)
        mLabels.value = labels.value.minus(label)
    }

    suspend fun refreshFrameCount(rollId: Long) {
        val roll = withContext(Dispatchers.IO) {
            rollRepository.getRoll(rollId)
        }
        roll?.let(::replaceRoll)
    }

    private fun replaceRoll(roll: Roll) {
        val sortMode = mRollSortMode.value
        rollList = rollList.filterNot { it.id == roll.id }.plus(roll).sorted(sortMode)
        mRolls.value = LoadState.Success(rollList)
    }

    private fun launchLoadRolls() {
        loadRollsJob?.cancel()
        val generation = ++rollsGeneration
        val filterMode = rollFilterMode.value
        loadRollsJob = viewModelScope.launch {
            mRolls.value = LoadState.InProgress()
            val loadedRolls = withContext(Dispatchers.IO) {
                rollRepository.getRolls(filterMode)
            }
            if (generation != rollsGeneration) return@launch
            rollList = loadedRolls.sorted(mRollSortMode.value)
            mRolls.value = LoadState.Success(rollList)
        }
    }

    private fun invalidateOrReloadRolls() {
        val wasLoading = loadRollsJob?.isActive == true
        loadRollsJob?.cancel()
        rollsGeneration++
        if (wasLoading && mRolls.value !is LoadState.Success) {
            launchLoadRolls()
        }
    }

    private suspend fun loadLabels() {
        withContext(Dispatchers.IO) {
            mLabels.value = labelRepository.labels
        }
    }

    private suspend fun loadRollCounts() {
        withContext(Dispatchers.IO) {
            mRollCounts.value = rollRepository.rollCounts
        }
    }
}
