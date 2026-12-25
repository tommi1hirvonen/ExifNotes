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

package com.tommihirvonen.exifnotes.screens.frameedit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.tommihirvonen.exifnotes.R
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timeZoneOffsetFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("xxx")

private data class TimeZoneOption(
    val id: String,
    val offsetLabel: String?
)

@Composable
internal fun TimeZonePickerDialog(
    selectedZoneId: String?,
    referenceDate: LocalDateTime,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val allOptions = remember(referenceDate) {
        val deviceZoneId = ZoneId.systemDefault().id
        val pinned = listOf(deviceZoneId, "UTC").distinct()
        ZoneId.getAvailableZoneIds()
            .sortedWith(
                compareBy<String>(
                    { val index = pinned.indexOf(it); if (index >= 0) index else Int.MAX_VALUE },
                    { it }
                )
            )
            .map { id ->
                val offsetLabel = try {
                    val offset = ZoneId.of(id).rules.getValidOffsets(referenceDate).firstOrNull()
                    offset?.takeIf { it.totalSeconds % 60 == 0 }?.let {
                        "UTC${timeZoneOffsetFormatter.format(it)}"
                    }
                } catch (_: DateTimeException) {
                    null
                }
                TimeZoneOption(id = id, offsetLabel = offsetLabel)
            }
    }
    val filteredOptions = remember(allOptions, query) {
        val normalized = query.trim().replace(' ', '_').lowercase()
        if (normalized.isEmpty()) {
            allOptions
        } else {
            val rawQuery = query.trim().lowercase()
            allOptions.filter { option ->
                option.id.lowercase().contains(normalized) ||
                    option.offsetLabel?.lowercase()?.contains(rawQuery) == true
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.SelectTimeZone)) },
        text = {
            Column {
                OutlinedTextField(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("timezone_search_input"),
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.SearchTimeZone)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Outlined.Clear, contentDescription = null)
                            }
                        }
                    }
                )
                if (filteredOptions.isEmpty()) {
                    Text(
                        modifier = Modifier.padding(top = 16.dp),
                        text = stringResource(R.string.NoTimeZonesFound),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .heightIn(max = 360.dp)
                    ) {
                        items(filteredOptions, key = { it.id }) { option ->
                            val isSelected = option.id == selectedZoneId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelect(option.id) }
                                    .padding(vertical = 12.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = option.id,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    if (option.offsetLabel != null) {
                                        Text(
                                            text = option.offsetLabel,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Outlined.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.Cancel))
            }
        },
        confirmButton = {}
    )
}
