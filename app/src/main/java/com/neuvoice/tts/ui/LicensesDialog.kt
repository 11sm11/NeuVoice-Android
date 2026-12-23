package com.neuvoice.tts.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.neuvoice.tts.R

/**
 * Shows the attributions for the bundled NeuTTS components and the full text of the
 * NeuTTS Open License v1.1 (res/raw/license_neutts.txt), so every recipient of the
 * app receives a readable copy of the license.
 */
@Composable
fun LicensesDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val licenseText = remember {
        runCatching {
            context.resources.openRawResource(R.raw.license_neutts)
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
        }.getOrElse { "The NeuTTS Open License v1.1 text could not be loaded." }
    }
    val apacheText = remember {
        runCatching {
            context.resources.openRawResource(R.raw.license_apache_2_0)
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
        }.getOrElse { "The Apache License 2.0 text could not be loaded." }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Licenses & Attribution") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "NeuTTS Mini 1 & NeuTTS runtime (libneutts.so, stock .mtv voices, G2P data)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Copyright Neuphonic Limited. Licensed under the NeuTTS Open License v1.1 " +
                        "(free for non-commercial and research use, and for commercial use under " +
                        "US$1M annual revenue).",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "NeuTTS Voice Encoder (neutts-voice-encoder-q8_0.gguf)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Copyright Neuphonic Limited. Licensed under the Apache License 2.0.",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Stock voices are made from recordings in Google FLEURS (CC BY 4.0) and " +
                        "Mozilla Common Voice (CC0 1.0).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "NeuTTS Open License v1.1 (full text)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = licenseText.trim(),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace
                )
                Spacer(Modifier.height(16.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Apache License 2.0 (full text)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = apacheText.trim(),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}
