package com.neuvoice.tts.engine

import android.content.Context
import android.util.Log
import com.neuvoice.tts.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

sealed class ExtractionState {
    data object Idle : ExtractionState()
    data class Extracting(
        val copiedBytes: Long,
        val totalBytes: Long,
        val currentFile: String
    ) : ExtractionState() {
        val fraction: Float
            get() = if (totalBytes > 0) (copiedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data object Ready : ExtractionState()
    data class Error(val message: String) : ExtractionState()
}

data class AssetEntry(val assetPath: String, val sizeBytes: Long)

object AssetExtractor {
    private const val TAG = "AssetExtractor"
    private const val MANIFEST_ASSET = "asset_manifest.txt"
    private const val STAMP_FILE = ".extract_stamp"
    private const val BUFFER_SIZE = 64 * 1024

    private val lock = Any()
    private val _state = MutableStateFlow<ExtractionState>(ExtractionState.Idle)
    val state: StateFlow<ExtractionState> = _state.asStateFlow()

    fun rootDir(context: Context): File = File(context.filesDir, "neutts")
    fun modelsDir(context: Context): File = File(rootDir(context), "models")
    fun dataDir(context: Context): File = File(rootDir(context), "neutts-data")
    fun stockVoicesDir(context: Context): File = File(rootDir(context), "voices")
    fun customVoicesDir(context: Context): File = File(rootDir(context), "custom_voices")

    fun backboneFile(context: Context): File = File(modelsDir(context), "neutts-backbone-q8_0.gguf")
    fun decoderFile(context: Context): File = File(modelsDir(context), "neutts-decoder-q8_0.gguf")
    fun encoderFile(context: Context): File = File(modelsDir(context), "neutts-voice-encoder-q8_0.gguf")
    fun stockVoicesJsonFile(context: Context): File = File(stockVoicesDir(context), "voices.json")

    fun isExtracted(context: Context): Boolean {
        return try {
            val manifestText = readManifestText(context)
            val entries = parseManifest(manifestText)
            val stamp = computeStamp(manifestText)
            checkAlreadyExtracted(rootDir(context), entries, stamp)
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Thread-safe, idempotent extraction. Safe when called concurrently from MainActivity and
     * NeuVoiceTtsService.
     */
    fun ensureExtracted(context: Context): Result<File> {
        val appContext = context.applicationContext
        synchronized(lock) {
            val baseDir = rootDir(appContext)
            if (!baseDir.exists() && !baseDir.mkdirs()) {
                val msg = "Failed to create directory: ${baseDir.absolutePath}"
                _state.value = ExtractionState.Error(msg)
                return Result.failure(IllegalStateException(msg))
            }
            customVoicesDir(appContext).mkdirs()

            return try {
                val manifestText = readManifestText(appContext)
                val entries = parseManifest(manifestText)
                val stamp = computeStamp(manifestText)

                if (checkAlreadyExtracted(baseDir, entries, stamp)) {
                    _state.value = ExtractionState.Ready
                    return Result.success(baseDir)
                }

                val totalBytes = entries.sumOf { it.sizeBytes }
                var copiedBytes = 0L
                val buf = ByteArray(BUFFER_SIZE)

                _state.value = ExtractionState.Extracting(0L, totalBytes, "")
                Log.i(TAG, "Extracting ${entries.size} assets ($totalBytes bytes)")

                for (entry in entries) {
                    val dest = File(baseDir, entry.assetPath)
                    if (dest.exists() && dest.length() == entry.sizeBytes) {
                        copiedBytes += entry.sizeBytes
                        _state.value = ExtractionState.Extracting(copiedBytes, totalBytes, entry.assetPath)
                        continue
                    }

                    val parent = dest.parentFile
                    if (parent != null && !parent.exists() && !parent.mkdirs()) {
                        throw IllegalStateException("Cannot create dir ${parent.absolutePath}")
                    }

                    val tmp = File(dest.parentFile, "${dest.name}.tmp")
                    if (tmp.exists()) tmp.delete()

                    appContext.assets.open(entry.assetPath).use { input ->
                        FileOutputStream(tmp).use { output ->
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                output.write(buf, 0, read)
                                copiedBytes += read
                                _state.value = ExtractionState.Extracting(
                                    copiedBytes.coerceAtMost(totalBytes),
                                    totalBytes,
                                    entry.assetPath
                                )
                            }
                            output.flush()
                            output.fd.sync()
                        }
                    }

                    if (dest.exists()) dest.delete()
                    if (!tmp.renameTo(dest)) {
                        tmp.copyTo(dest, overwrite = true)
                        tmp.delete()
                    }
                }

                val stampFile = File(baseDir, STAMP_FILE)
                val stampTmp = File(baseDir, "$STAMP_FILE.tmp")
                stampTmp.writeText(stamp, Charsets.UTF_8)
                if (stampFile.exists()) stampFile.delete()
                stampTmp.renameTo(stampFile)

                _state.value = ExtractionState.Ready
                Log.i(TAG, "Asset extraction complete")
                Result.success(baseDir)
            } catch (e: Exception) {
                val msg = e.message ?: "Asset extraction failed"
                Log.e(TAG, msg, e)
                _state.value = ExtractionState.Error(msg)
                Result.failure(e)
            }
        }
    }

    private fun readManifestText(context: Context): String {
        return context.assets.open(MANIFEST_ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun parseManifest(manifestText: String): List<AssetEntry> {
        return manifestText.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line ->
                val tab = line.indexOf('\t')
                if (tab <= 0) return@mapNotNull null
                val path = line.substring(0, tab).trim()
                val size = line.substring(tab + 1).trim().toLongOrNull() ?: return@mapNotNull null
                AssetEntry(path, size)
            }
            .toList()
    }

    private fun computeStamp(manifestText: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("${BuildConfig.VERSION_CODE}:$manifestText".toByteArray(Charsets.UTF_8))
        val hex = digest.take(8).joinToString("") { "%02x".format(it) }
        return "v${BuildConfig.VERSION_CODE}-$hex"
    }

    private fun checkAlreadyExtracted(baseDir: File, entries: List<AssetEntry>, expectedStamp: String): Boolean {
        val stampFile = File(baseDir, STAMP_FILE)
        if (!stampFile.exists()) return false
        val actualStamp = stampFile.readText(Charsets.UTF_8).trim()
        if (actualStamp != expectedStamp) return false
        return entries.all { entry ->
            val f = File(baseDir, entry.assetPath)
            f.exists() && f.length() == entry.sizeBytes
        }
    }
}
