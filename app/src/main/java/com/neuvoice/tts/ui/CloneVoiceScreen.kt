package com.neuvoice.tts.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.neuvoice.tts.R
import com.neuvoice.tts.core.LanguageMap
import java.util.Locale

data class CloneUiState(
    val isRecording: Boolean = false,
    val recordingSeconds: Double = 0.0,
    val audioSourceLabel: String? = null,
    val audioDurationSeconds: Double = 0.0,
    val audioSampleRate: Int = 0,
    val hasAudio: Boolean = false,
    val voiceName: String = "",
    val language: String = "en",
    val transcript: String = "",
    val isCreating: Boolean = false,
    val warnings: List<String> = emptyList(),
    val errorMessage: String? = null,
    val successMessage: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloneVoiceScreen(
    state: CloneUiState,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onImportAudioClick: () -> Unit,
    onVoiceNameChange: (String) -> Unit,
    onLanguageChange: (String) -> Unit,
    onTranscriptChange: (String) -> Unit,
    onCreateVoice: () -> Unit,
    modifier: Modifier = Modifier
) {
    var langExpanded by remember { mutableStateOf(false) }

    val canCreate = state.hasAudio &&
        state.voiceName.isNotBlank() &&
        state.transcript.isNotBlank() &&
        !state.isRecording &&
        !state.isCreating

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "1. Reference Audio",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "3–15 s recommended (5–8 s best, max 20 s). One speaker, little background noise.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (state.isRecording) {
                        Button(
                            onClick = onStopRecording,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_stop),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Stop (${formatSec(state.recordingSeconds)})")
                        }
                    } else {
                        Button(
                            onClick = onStartRecording,
                            enabled = !state.isCreating,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_mic),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Record")
                        }
                    }

                    OutlinedButton(
                        onClick = onImportAudioClick,
                        enabled = !state.isRecording && !state.isCreating,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_upload),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Import Audio")
                    }
                }

                if (state.isRecording) {
                    Text(
                        text = "Recording… ${formatSec(state.recordingSeconds)} / 20.0 s",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                } else if (state.hasAudio) {
                    val durationColor = when {
                        state.audioDurationSeconds < 3.0 || state.audioDurationSeconds > 15.0 ->
                            MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.secondary
                    }
                    Text(
                        text = "${state.audioSourceLabel ?: "Clip"}: ${formatSec(state.audioDurationSeconds)} @ ${state.audioSampleRate} Hz",
                        style = MaterialTheme.typography.bodyMedium,
                        color = durationColor
                    )
                }
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "2. Voice Details",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )

                OutlinedTextField(
                    value = state.voiceName,
                    onValueChange = onVoiceNameChange,
                    label = { Text("Voice name *") },
                    placeholder = { Text("e.g. Narrator") },
                    singleLine = true,
                    enabled = !state.isCreating,
                    modifier = Modifier.fillMaxWidth()
                )

                ExposedDropdownMenuBox(
                    expanded = langExpanded,
                    onExpandedChange = { if (!state.isCreating) langExpanded = !langExpanded }
                ) {
                    OutlinedTextField(
                        value = LanguageMap.displayName(state.language),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Language *") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = langExpanded) },
                        enabled = !state.isCreating,
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                    )
                    ExposedDropdownMenu(
                        expanded = langExpanded,
                        onDismissRequest = { langExpanded = false }
                    ) {
                        LanguageMap.supportedSpecs.forEach { spec ->
                            DropdownMenuItem(
                                text = { Text(spec.displayName) },
                                onClick = {
                                    onLanguageChange(spec.neuTtsCode)
                                    langExpanded = false
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = state.transcript,
                    onValueChange = onTranscriptChange,
                    label = { Text("Reference transcript — every word said (required) *") },
                    placeholder = { Text("Type every word spoken in the recording...") },
                    minLines = 3,
                    maxLines = 5,
                    enabled = !state.isCreating,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Only clone a voice you have the right to use.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Button(
                    onClick = onCreateVoice,
                    enabled = canCreate,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (state.isCreating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("Creating voice…")
                    } else {
                        Text("Create Voice")
                    }
                }
            }
        }

        if (state.warnings.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f)
                )
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Voice quality warnings",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    state.warnings.forEach { warning ->
                        Text(
                            text = "• $warning",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }

        if (!state.errorMessage.isNullOrBlank()) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.16f)
                )
            ) {
                Text(
                    text = state.errorMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        if (!state.successMessage.isNullOrBlank()) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)
                )
            ) {
                Text(
                    text = state.successMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

private fun formatSec(seconds: Double): String =
    String.format(Locale.US, "%.1f s", seconds)
