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

package com.tommihirvonen.exifnotes.screens.gear.lenses

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import com.tommihirvonen.exifnotes.R
import com.tommihirvonen.exifnotes.core.entities.Camera
import com.tommihirvonen.exifnotes.core.entities.Filter
import com.tommihirvonen.exifnotes.core.entities.Lens
import com.tommihirvonen.exifnotes.screens.MultiChoiceDialog
import com.tommihirvonen.exifnotes.screens.gear.GearViewModel
import com.tommihirvonen.exifnotes.screens.gear.withThreadSize
import com.tommihirvonen.exifnotes.util.LoadState
import com.tommihirvonen.exifnotes.util.mapNonUniqueToNameWithSerial

@Composable
fun LensSelectCompatibleCamerasDialog(
    gearViewModel: GearViewModel,
    lens: Lens,
    onDismiss: () -> Unit
) {
    val camerasState = gearViewModel.cameras.collectAsState()
    val cameraInventory = when (val c = camerasState.value) {
        is LoadState.Success -> c.data
        else -> emptyList()
    }
    val cameras = cameraInventory.filter(Camera::isNotFixedLens)
    val cameraNames = remember(cameras, cameraInventory) {
        cameras.mapNonUniqueToNameWithSerial(cameraInventory).associate { (camera, name) -> camera.id to name }
    }
    SelectCompatibleCamerasDialogContent(
        cameras = cameras.associateWith { lens.cameraIds.contains(it.id) },
        cameraNames = cameraNames,
        onDismiss = onDismiss,
        onConfirm = { selectedCameras ->
            val added = selectedCameras.filterNot { lens.cameraIds.contains(it.id) }
            val removed = lens.cameraIds
                .filter { id ->
                    selectedCameras.none { camera -> camera.id == id }
                }
                .mapNotNull { id ->
                    cameras.firstOrNull { camera -> camera.id == id }
                }
            val foldResult = added.fold(lens) { lens, camera ->
                val (_, l) = gearViewModel.addCameraLensLink(camera, lens)
                l
            }
            removed.fold(foldResult) { lens, camera ->
                val (_, l) = gearViewModel.deleteCameraLensLink(camera, lens)
                l
            }
        }
    )
}

@Composable
private fun SelectCompatibleCamerasDialogContent(
    cameras: Map<Camera, Boolean>,
    cameraNames: Map<Long, String>,
    onDismiss: () -> Unit,
    onConfirm: (List<Camera>) -> Unit
) {
    val title = stringResource(R.string.SelectCompatibleCameras)
    MultiChoiceDialog(
        title = title,
        initialItems = cameras,
        itemText = { cameraNames[it.id] ?: it.name },
        sortItemsBy = { cameraNames[it.id] ?: it.name },
        onDismiss = onDismiss,
        onConfirm = onConfirm
    )
}

@Composable
fun LensSelectCompatibleFiltersDialog(
    gearViewModel: GearViewModel,
    lens: Lens,
    onDismiss: () -> Unit
) {
    val filters = gearViewModel.filters.collectAsState()
    SelectCompatibleFiltersDialogContent(
        lens = lens,
        filters = filters.value,
        onDismiss = onDismiss,
        onConfirm = { selectedFilters ->
            val added = selectedFilters.filterNot { lens.filterIds.contains(it.id) }
            val removed = lens.filterIds
                .filter { id ->
                    selectedFilters.none { filter -> filter.id == id }
                }
                .mapNotNull { id ->
                    filters.value.firstOrNull { filter -> filter.id == id }
                }
            val foldResult = added.fold(lens) { lens, filter ->
                val (_, l) = gearViewModel.addLensFilterLink(filter, lens, fixedLensCamera = null)
                l
            }
            removed.fold(foldResult) { lens, filter ->
                val (_, l) = gearViewModel.deleteLensFilterLink(filter, lens, fixedLensCamera = null)
                l
            }
        }
    )
}

@Composable
internal fun SelectCompatibleFiltersDialogContent(
    lens: Lens,
    filters: List<Filter>,
    onDismiss: () -> Unit,
    onConfirm: (List<Filter>) -> Unit
) {
    val title = stringResource(R.string.SelectCompatibleFilters)
    MultiChoiceDialog(
        title = title,
        initialItems = filters.associateWith { lens.filterIds.contains(it.id) },
        matchingItems = filters.filter { it.matchesThreadSize(lens) },
        itemText = { it.name.withThreadSize(it.threadSize) },
        sortItemsBy = { it.name },
        onDismiss = onDismiss,
        onConfirm = onConfirm
    )
}
