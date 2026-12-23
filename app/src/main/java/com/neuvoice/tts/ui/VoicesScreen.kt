package com.neuvoice.tts.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neuvoice.tts.R
import com.neuvoice.tts.core.LanguageMap
import com.neuvoice.tts.core.VoiceInfo

@Composable
fun VoicesScreen(
    voices: List<VoiceInfo>,
    activeVoiceId: String,
    previewText: String,
    onPreviewTextChange: (String) -> Unit,
    previewingVoiceId: String?,
    statusMessage: String?,
    onSelectVoice: (VoiceInfo) -> Unit,
    onPreviewVoice: (VoiceInfo) -> Unit,
    onStopPreview: () -> Unit,
    onDeleteCustomVoice: (VoiceInfo) -> Unit,
    onShareCustomVoice: (VoiceInfo) -> Unit,
    onImportMtvClick: () -> Unit,
    onOpenTtsSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val customVoices = remember(voices) { voices.filter { !it.isStock } }
    val stockVoices = remember(voices) { voices.filter { it.isStock } }
    var voicePendingDelete by remember { mutableStateOf<VoiceInfo?>(null) }

    LazyColumn(
        modifier = modifier.fillMaxSize().imePadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onOpenTtsSettings,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("TTS Settings", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onImportMtvClick
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Import .mtv")
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    OutlinedTextField(
                        value = previewText,
                        onValueChange = onPreviewTextChange,
                        label = { Text("Preview text") },
                        placeholder = { Text("Enter text to preview any voice...") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 4
                    )
                    if (!statusMessage.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        if (customVoices.isNotEmpty()) {
            item {
                Text(
                    text = "Custom Voices (${customVoices.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(customVoices, key = { it.id }) { voice ->
                VoiceCard(
                    voice = voice,
                    isActive = voice.id == activeVoiceId,
                    isPreviewing = voice.id == previewingVoiceId,
                    onSelect = { onSelectVoice(voice) },
                    onPreview = { onPreviewVoice(voice) },
                    onStop = onStopPreview,
                    onShare = { onShareCustomVoice(voice) },
                    onDelete = { voicePendingDelete = voice }
                )
            }
        }

        item {
            Text(
                text = "Stock Voices (${stockVoices.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        items(stockVoices, key = { it.id }) { voice ->
            VoiceCard(
                voice = voice,
                isActive = voice.id == activeVoiceId,
                isPreviewing = voice.id == previewingVoiceId,
                onSelect = { onSelectVoice(voice) },
                onPreview = { onPreviewVoice(voice) },
                onStop = onStopPreview,
                onShare = null,
                onDelete = null
            )
        }

        item {
            Spacer(Modifier.height(16.dp))
        }
    }

    voicePendingDelete?.let { pending ->
        AlertDialog(
            onDismissRequest = { voicePendingDelete = null },
            title = { Text("Delete custom voice?") },
            text = { Text("Remove \"${pending.name}\" and its .mtv file from this device?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteCustomVoice(pending)
                        voicePendingDelete = null
                    }
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { voicePendingDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun VoiceCard(
    voice: VoiceInfo,
    isActive: Boolean,
    isPreviewing: Boolean,
    onSelect: () -> Unit,
    onPreview: () -> Unit,
    onStop: () -> Unit,
    onShare: (() -> Unit)?,
    onDelete: (() -> Unit)?
) {
    val border = if (isActive) {
        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (voice.isAvailable) 1f else 0.55f)
            .clickable(enabled = voice.isAvailable, onClick = onSelect),
        colors = CardDefaults.cardColors(
            containerColor = if (isActive) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        border = border
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = voice.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isActive) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Active",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(12.dp)
                                )
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    text = "Active",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TagChip(label = LanguageMap.displayName(voice.language))
                    TagChip(label = voice.gender.replaceFirstChar { it.uppercase() })
                    if (!voice.isStock) {
                        TagChip(label = "Custom")
                    }
                }

                if (!voice.isAvailable) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Unavailable in this build (missing Japanese dictionary)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }

            if (onShare != null) {
                IconButton(onClick = onShare) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = "Share ${voice.name}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (onDelete != null) {
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete ${voice.name}",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }

            FilledTonalIconButton(
                onClick = { if (isPreviewing) onStop() else onPreview() },
                enabled = voice.isAvailable
            ) {
                if (isPreviewing) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_stop),
                        contentDescription = "Stop preview",
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Preview ${voice.name}"
                    )
                }
            }
        }
    }
}

@Composable
private fun TagChip(label: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportMtvDialog(
    fileName: String,
    onDismiss: () -> Unit,
    onConfirm: (name: String, language: String, transcript: String) -> Unit
) {
    var name by remember(fileName) {
        mutableStateOf(fileName.substringBeforeLast('.').ifBlank { "Imported Voice" })
    }
    var selectedLanguage by remember { mutableStateOf("en") }
    var transcript by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }

    val canImport = name.isNotBlank() && transcript.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import .mtv Voice") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "File: $fileName",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Voice name *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                ExposedDropdownMenuBox(
                    expanded = expanded,
                    onExpandedChange = { expanded = !expanded }
                ) {
                    OutlinedTextField(
                        value = LanguageMap.displayName(selectedLanguage),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Language *") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                    )
                    ExposedDropdownMenu(
                        expanded = expanded,
                        onDismissRequest = { expanded = false }
                    ) {
                        LanguageMap.supportedSpecs.forEach { spec ->
                            DropdownMenuItem(
                                text = { Text(spec.displayName) },
                                onClick = {
                                    selectedLanguage = spec.neuTtsCode
                                    expanded = false
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = transcript,
                    onValueChange = { transcript = it },
                    label = { Text("Reference transcript (required) *") },
                    placeholder = { Text("Every word said in the original recording") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            FilledTonalButton(
                onClick = { onConfirm(name.trim(), selectedLanguage, transcript.trim()) },
                enabled = canImport
            ) {
                Text("Import")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
