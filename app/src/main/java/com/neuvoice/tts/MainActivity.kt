package com.neuvoice.tts

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.neuvoice.tts.audio.AudioFileDecoder
import com.neuvoice.tts.audio.AudioPreviewPlayer
import com.neuvoice.tts.audio.AudioRecorder
import com.neuvoice.tts.core.LanguageMap
import com.neuvoice.tts.core.VoiceInfo
import com.neuvoice.tts.core.VoiceShareHelper
import com.neuvoice.tts.engine.AssetExtractor
import com.neuvoice.tts.engine.CustomVoiceStore
import com.neuvoice.tts.engine.ExtractionState
import com.neuvoice.tts.engine.NeuVoiceEngine
import com.neuvoice.tts.engine.VoicePreferences
import com.neuvoice.tts.ui.CloneUiState
import com.neuvoice.tts.ui.LicensesDialog
import com.neuvoice.tts.ui.CloneVoiceScreen
import com.neuvoice.tts.ui.ImportMtvDialog
import com.neuvoice.tts.ui.NeuVoiceTheme
import com.neuvoice.tts.ui.VoicesScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val previewPlayer = AudioPreviewPlayer()
    private val audioRecorder = AudioRecorder(sampleRate = 24000, maxDurationSeconds = 20)
    private var previewJob: Job? = null
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }


    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "neuvoice_background",
                "NeuVoice background speech",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Silent notifications for NeuVoice background speech"
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }

        val notificationPrefs = getSharedPreferences("neuvoice_permissions", MODE_PRIVATE)
        val showInitialNotificationPrompt = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !notificationPrefs.getBoolean("notif_prompt_shown", false)

        setContent {
            NeuVoiceTheme(darkTheme = true) {
                val scope = rememberCoroutineScope()
                val extractionState by AssetExtractor.state.collectAsState()

                var selectedTab by remember { mutableIntStateOf(0) }
                var showLicenses by remember { mutableStateOf(false) }
                var voices by remember { mutableStateOf<List<VoiceInfo>>(emptyList()) }
                var activeVoiceId by remember { mutableStateOf(VoicePreferences.getActiveVoiceId(this)) }
                var previewText by remember { mutableStateOf(LanguageMap.sampleText("en")) }
                var previewingVoiceId by remember { mutableStateOf<String?>(null) }
                var voicesStatus by remember { mutableStateOf<String?>(null) }

                var cloneState by remember { mutableStateOf(CloneUiState()) }
                var clipSamples by remember { mutableStateOf<FloatArray?>(null) }
                var clipSampleRate by remember { mutableIntStateOf(0) }

                var pendingMtvUri by remember { mutableStateOf<Uri?>(null) }
                var pendingMtvName by remember { mutableStateOf("") }

                fun reloadVoices() {
                    voices = CustomVoiceStore.loadAllVoices(this@MainActivity)
                    activeVoiceId = VoicePreferences.getActiveVoiceId(this@MainActivity)
                }

                fun kickOffExtraction() {
                    scope.launch {
                        val res = withContext(Dispatchers.IO) {
                            AssetExtractor.ensureExtracted(this@MainActivity)
                        }
                        if (res.isSuccess) {
                            reloadVoices()
                        }
                    }
                }

                fun startMicRecording() {
                    val outWav = File(cacheDir, "clone_recording.wav")
                    cloneState = cloneState.copy(
                        isRecording = true,
                        recordingSeconds = 0.0,
                        errorMessage = null,
                        successMessage = null,
                        warnings = emptyList()
                    )
                    scope.launch {
                        val res = audioRecorder.recordToMemoryAndWav(outWav) { elapsed ->
                            runOnUiThread {
                                cloneState = cloneState.copy(recordingSeconds = elapsed)
                            }
                        }
                        res.onSuccess { rec ->
                            clipSamples = rec.samples
                            clipSampleRate = rec.sampleRate
                            cloneState = cloneState.copy(
                                isRecording = false,
                                recordingSeconds = rec.durationSeconds,
                                audioSourceLabel = "Recorded clip",
                                audioDurationSeconds = rec.durationSeconds,
                                audioSampleRate = rec.sampleRate,
                                hasAudio = true
                            )
                        }.onFailure { err ->
                            cloneState = cloneState.copy(
                                isRecording = false,
                                errorMessage = err.message ?: "Recording failed."
                            )
                        }
                    }
                }

                val micPermissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted ->
                    if (granted) {
                        startMicRecording()
                    } else {
                        cloneState = cloneState.copy(
                            errorMessage = "Microphone permission is required to record a reference clip."
                        )
                    }
                }

                val importAudioLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri == null) return@rememberLauncherForActivityResult
                    val fileName = queryDisplayName(uri) ?: "Imported audio"
                    cloneState = cloneState.copy(
                        errorMessage = null,
                        successMessage = null,
                        warnings = emptyList()
                    )
                    scope.launch {
                        val res = withContext(Dispatchers.IO) {
                            AudioFileDecoder.decode(this@MainActivity, uri)
                        }
                        res.onSuccess { decoded ->
                            clipSamples = decoded.monoSamples
                            clipSampleRate = decoded.sampleRate
                            cloneState = cloneState.copy(
                                audioSourceLabel = fileName,
                                audioDurationSeconds = decoded.durationSeconds,
                                audioSampleRate = decoded.sampleRate,
                                hasAudio = true
                            )
                        }.onFailure { err ->
                            cloneState = cloneState.copy(
                                errorMessage = "Failed to decode audio: ${err.message}"
                            )
                        }
                    }
                }

                val importMtvLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri == null) return@rememberLauncherForActivityResult
                    pendingMtvUri = uri
                    pendingMtvName = queryDisplayName(uri) ?: "voice.mtv"
                }

                // Start extraction once on first composition.
                LaunchedEffect(Unit) {
                    kickOffExtraction()
                }

                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text("NeuVoice", fontWeight = FontWeight.SemiBold) },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.surface
                            ),
                            actions = {
                                IconButton(onClick = { showLicenses = true }) {
                                    Icon(
                                        imageVector = Icons.Default.Info,
                                        contentDescription = "Licenses"
                                    )
                                }
                            }
                        )
                    }
                ) { innerPadding ->
                    var showNotificationPrompt by remember { mutableStateOf(showInitialNotificationPrompt) }
                    if (showNotificationPrompt) {
                        val dismissNotificationPrompt = {
                            notificationPrefs.edit().putBoolean("notif_prompt_shown", true).apply()
                            showNotificationPrompt = false
                        }
                        AlertDialog(
                            onDismissRequest = dismissNotificationPrompt,
                            title = { Text("Allow notifications?") },
                            text = {
                                Text(
                                    "NeuVoice asks for notification permission to help prevent Android from restricting or stopping background speech when the screen is off. " +
                                        "You can skip this now or enable it anytime from the Help Guide under Info."
                                )
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    dismissNotificationPrompt()
                                    notificationPrefs.edit().putBoolean("notification_permission_requested", true).apply()
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                }) { Text("Allow") }
                            },
                            dismissButton = {
                                TextButton(onClick = dismissNotificationPrompt) { Text("Not now") }
                            }
                        )
                    }
                    if (showLicenses) {
                        LicensesDialog(onDismiss = { showLicenses = false })
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .consumeWindowInsets(innerPadding)
                    ) {
                        when (val st = extractionState) {
                            is ExtractionState.Idle,
                            is ExtractionState.Extracting -> {
                                val prog = if (st is ExtractionState.Extracting) st.fraction else 0f
                                val label = if (st is ExtractionState.Extracting) {
                                    val copiedMb = st.copiedBytes / (1024.0 * 1024.0)
                                    val totalMb = st.totalBytes / (1024.0 * 1024.0)
                                    String.format(Locale.US, "%.1f / %.1f MB", copiedMb, totalMb)
                                } else {
                                    "Preparing…"
                                }
                                val currentFile = if (st is ExtractionState.Extracting) st.currentFile else ""
                                ExtractionView(
                                    progress = prog,
                                    detail = label,
                                    currentFile = currentFile
                                )
                            }

                            is ExtractionState.Error -> {
                                ExtractionErrorView(
                                    message = st.message,
                                    onRetry = { kickOffExtraction() }
                                )
                            }

                            is ExtractionState.Ready -> {
                                PrimaryTabRow(selectedTabIndex = selectedTab) {
                                    Tab(
                                        selected = selectedTab == 0,
                                        onClick = { selectedTab = 0 },
                                        text = { Text("Voices") }
                                    )
                                    Tab(
                                        selected = selectedTab == 1,
                                        onClick = { selectedTab = 1 },
                                        text = { Text("Clone Voice") }
                                    )
                                }

                                if (selectedTab == 0) {
                                    VoicesScreen(
                                        voices = voices,
                                        activeVoiceId = activeVoiceId,
                                        previewText = previewText,
                                        onPreviewTextChange = { previewText = it },
                                        previewingVoiceId = previewingVoiceId,
                                        statusMessage = voicesStatus,
                                        onSelectVoice = { voice ->
                                            VoicePreferences.setActiveVoiceId(this@MainActivity, voice.id)
                                            activeVoiceId = voice.id
                                            previewText = LanguageMap.sampleText(voice.language)
                                            voicesStatus = "Active TTS voice set to ${voice.name}"
                                        },
                                        onPreviewVoice = { voice ->
                                            stopPreview()
                                            previewingVoiceId = voice.id
                                            voicesStatus = "Synthesizing with ${voice.name}…"
                                            val textToSpeak = previewText.trim()
                                                .ifEmpty { LanguageMap.sampleText(voice.language) }
                                            previewJob = scope.launch {
                                                val res = withContext(Dispatchers.IO) {
                                                    previewPlayer.start()
                                                    val r = NeuVoiceEngine.synthesize(
                                                        context = this@MainActivity,
                                                        text = textToSpeak,
                                                        requestedVoiceName = voice.id,
                                                        requestedLanguage = voice.language,
                                                        onPcmChunk = { pcm -> previewPlayer.write(pcm) }
                                                    )
                                                    if (r.cancelled) previewPlayer.stop() else previewPlayer.finish()
                                                    r
                                                }
                                                previewingVoiceId = null
                                                voicesStatus = when {
                                                    res.cancelled -> "Preview stopped."
                                                    res.success && res.cutShort -> "Finished (cut short at 30 s limit)."
                                                    res.success -> "Preview finished."
                                                    else -> "Error: ${res.errorMessage}"
                                                }
                                            }
                                        },
                                        onStopPreview = {
                                            stopPreview()
                                            previewingVoiceId = null
                                            voicesStatus = "Preview stopped."
                                        },
                                        onDeleteCustomVoice = { voice ->
                                            CustomVoiceStore.deleteCustomVoice(this@MainActivity, voice.id)
                                            reloadVoices()
                                            voicesStatus = "Deleted ${voice.name}."
                                        },
                                        onShareCustomVoice = { voice ->
                                            shareVoiceFile(voice)
                                        },
                                        onImportMtvClick = {
                                            importMtvLauncher.launch(arrayOf("*/*"))
                                        },
                                        onOpenTtsSettings = {
                                            openAndroidTtsSettings()
                                        }
                                    )
                                } else {
                                    CloneVoiceScreen(
                                        state = cloneState,
                                        onStartRecording = {
                                            val granted = ContextCompat.checkSelfPermission(
                                                this@MainActivity,
                                                Manifest.permission.RECORD_AUDIO
                                            ) == PackageManager.PERMISSION_GRANTED
                                            if (granted) {
                                                startMicRecording()
                                            } else {
                                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                            }
                                        },
                                        onStopRecording = { audioRecorder.stop() },
                                        onImportAudioClick = {
                                            importAudioLauncher.launch(arrayOf("audio/*"))
                                        },
                                        onVoiceNameChange = {
                                            cloneState = cloneState.copy(voiceName = it, errorMessage = null)
                                        },
                                        onLanguageChange = {
                                            cloneState = cloneState.copy(language = it, errorMessage = null)
                                        },
                                        onTranscriptChange = {
                                            cloneState = cloneState.copy(transcript = it, errorMessage = null)
                                        },
                                        onCreateVoice = {
                                            val samples = clipSamples ?: return@CloneVoiceScreen
                                            val sr = clipSampleRate
                                            cloneState = cloneState.copy(
                                                isCreating = true,
                                                errorMessage = null,
                                                successMessage = null,
                                                warnings = emptyList()
                                            )
                                            scope.launch {
                                                val res = withContext(Dispatchers.IO) {
                                                    NeuVoiceEngine.createVoice(
                                                        context = this@MainActivity,
                                                        name = cloneState.voiceName,
                                                        language = cloneState.language,
                                                        transcript = cloneState.transcript,
                                                        monoSamples = samples,
                                                        sampleRate = sr
                                                    )
                                                }
                                                if (res.success && res.voice != null) {
                                                    reloadVoices()
                                                    cloneState = cloneState.copy(
                                                        isCreating = false,
                                                        warnings = res.warnings,
                                                        successMessage = "Created voice \"${res.voice.name}\". It is now in your Voices tab."
                                                    )
                                                } else {
                                                    cloneState = cloneState.copy(
                                                        isCreating = false,
                                                        errorMessage = res.errorMessage ?: "Voice creation failed."
                                                    )
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                pendingMtvUri?.let { uri ->
                    ImportMtvDialog(
                        fileName = pendingMtvName,
                        onDismiss = { pendingMtvUri = null },
                        onConfirm = { name, language, transcript ->
                            pendingMtvUri = null
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val input = contentResolver.openInputStream(uri)
                                            ?: throw IllegalStateException("Cannot open selected file")
                                        CustomVoiceStore.importMtvVoice(
                                            context = this@MainActivity,
                                            name = name,
                                            language = language,
                                            transcript = transcript,
                                            inputStream = input
                                        )
                                    }
                                }
                                res.onSuccess { imported ->
                                    reloadVoices()
                                    voicesStatus = "Imported voice \"${imported.name}\"."
                                }.onFailure { err ->
                                    voicesStatus = "Import failed: ${err.message}"
                                }
                            }
                        }
                    )
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        stopPreview()
        audioRecorder.stop()
    }

    override fun onDestroy() {
        stopPreview()
        audioRecorder.stop()
        super.onDestroy()
    }

    private fun stopPreview() {
        NeuVoiceEngine.requestStop()
        previewPlayer.stop()
        previewJob?.cancel()
        previewJob = null
    }

    private fun openAndroidTtsSettings() {
        val ttsIntent = Intent("com.android.settings.TTS_SETTINGS")
        if (ttsIntent.resolveActivity(packageManager) != null) {
            startActivity(ttsIntent)
        } else {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun shareVoiceFile(voice: VoiceInfo) {
        val file = File(voice.filePath)
        if (!file.exists()) return
        val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
        val transcriptFile = VoiceShareHelper.writeTranscriptFile(cacheDir, file, voice)
        val intent = if (transcriptFile != null) {
            val txtUri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", transcriptFile)
            val clipboard = getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(
                ClipData.newPlainText("${voice.name} reference transcript", voice.transcript)
            )
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(uri, txtUri))
                putExtra(Intent.EXTRA_SUBJECT, voice.name)
                putExtra(Intent.EXTRA_TEXT, VoiceShareHelper.shareText(voice))
                clipData = ClipData.newRawUri(voice.name, uri).apply {
                    addItem(ClipData.Item(txtUri))
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND).apply {
                type = "application/octet-stream"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "${voice.name}.mtv")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        startActivity(Intent.createChooser(intent, "Share ${voice.name}"))
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }
}

@Composable
private fun ExtractionView(
    progress: Float,
    detail: String,
    currentFile: String
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = "Setting up NeuVoice models",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Extracting bundled speech models and voices for offline use…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                if (currentFile.isNotBlank()) {
                    Text(
                        text = currentFile,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ExtractionErrorView(
    message: String,
    onRetry: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Setup failed",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.error
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRetry) {
            Text("Retry")
        }
    }
}
