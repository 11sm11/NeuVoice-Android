package com.neuvoice.tts.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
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

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    fun openAppInfo(): Boolean = try {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:com.neuvoice.tts"))
        )
        true
    } catch (_: Exception) {
        false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Licenses & Attribution") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Help Guide",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Default TTS Engine",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "1. Open Android Settings → System/Accessibility → Text-to-speech output.\n" +
                        "2. Tap Preferred engine.\n" +
                        "3. Select NeuVoice.\n" +
                        "On Samsung devices, look under General management → Language → Text-to-speech, " +
                        "or search Settings for \"Text-to-speech\".",
                    style = MaterialTheme.typography.bodySmall
                )
                TextButton(onClick = {
                    try {
                        context.startActivity(Intent("com.android.settings.TTS_SETTINGS"))
                    } catch (_: Exception) {
                    }
                }) {
                    Text("Open Text-to-Speech Settings")
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Battery & Background Use",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "To help prevent Android from stopping speech when the screen is off:\n" +
                        "1. Open Android Settings → Apps → NeuVoice → Battery (App battery usage).\n" +
                        "2. Select Unrestricted.\n" +
                        "3. On some devices, open Battery optimization instead, choose All apps → NeuVoice, " +
                        "and select Don't optimize.\n" +
                        "4. On Samsung and other devices that put apps to sleep, exclude NeuVoice from " +
                        "sleeping apps or background restrictions.",
                    style = MaterialTheme.typography.bodySmall
                )
                TextButton(onClick = {
                    try {
                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    } catch (_: Exception) {
                        openAppInfo()
                    }
                }) {
                    Text("Open Battery Optimization Settings")
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Notifications",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "If needed for background speech, allow NeuVoice notifications. They are silent " +
                        "and won't vibrate. A notification can show that speech is running in the background; " +
                        "the battery settings above still help prevent the system from restricting NeuVoice. " +
                        "You can change this anytime in Android Settings → Apps → NeuVoice → Notifications.",
                    style = MaterialTheme.typography.bodySmall
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    TextButton(onClick = {
                        try {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                                PackageManager.PERMISSION_GRANTED
                            ) {
                                val activity = context as? Activity
                                val prefs = context.getSharedPreferences("neuvoice_permissions", Context.MODE_PRIVATE)
                                val asked = prefs.getBoolean("notification_permission_requested", false)
                                if (asked && activity != null &&
                                    !ActivityCompat.shouldShowRequestPermissionRationale(
                                        activity, Manifest.permission.POST_NOTIFICATIONS
                                    )
                                ) {
                                    try {
                                        context.startActivity(
                                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                        )
                                    } catch (_: Exception) {
                                        openAppInfo()
                                    }
                                } else {
                                    prefs.edit().putBoolean("notification_permission_requested", true).apply()
                                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }
                        } catch (_: Exception) {
                        }
                    }) {
                        Text("Allow Notifications")
                    }
                }
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))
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
                        "the VCTK Corpus 0.92 (CC BY 4.0, Yamagishi, Veaux and MacDonald, University of Edinburgh). " +
                        "FLEURS transcripts are from FLoRes, Meta (CC BY-SA 4.0).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "KleidiAI (Copyright 2024-2026 Arm Limited and/or its affiliates, and 2026 Fujitsu Limited) " +
                        "is licensed under the Apache License 2.0.",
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
