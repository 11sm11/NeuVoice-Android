package com.neuvoice.tts.engine

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest

class AssetExtractorTest {
    private lateinit var root: File

    @Before
    fun setUp() {
        root = Files.createTempDirectory("asset-extractor-test").toFile()
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun put(path: String, text: String): File {
        val f = File(root, path)
        f.parentFile?.mkdirs()
        f.writeText(text)
        return f
    }

    private fun hash(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun manifest(assets: Map<String, String>): String =
        assets.entries.joinToString("") { (path, text) ->
            val bytes = text.toByteArray()
            path + "\t" + bytes.size + "\t" + hash(bytes) + "\n"
        }

    private fun extract(assets: Map<String, String>, opened: MutableList<String> = mutableListOf()): String {
        val text = manifest(assets)
        val stamp = AssetExtractor.computeStamp(text)
        val entries = AssetExtractor.parseManifest(text)
        if (!AssetExtractor.checkAlreadyExtracted(root, entries, stamp)) {
            AssetExtractor.extractAssets(root, entries, stamp) { path ->
                opened.add(path)
                ByteArrayInputStream(assets.getValue(path).toByteArray())
            }
        }
        return stamp
    }

    @Test
    fun upgradeRefreshesBundledAssetsRemovesObsoleteOnesAndPreservesCustomVoices() {
        put(".extract_stamp", "v6-oldstamp")
        put("models/model.gguf", "model")
        put("neutts-data/english/acronyms.txt", "same")
        put("neutts-data/fr/old.txt", "obsolete")
        put("neutts-data/zh_g2p.bin", "olddata!")
        put("voices/amelia.mtv", "removed")
        put("voices/jonas.mtv", "aaaa")
        put("voices/jonas.mtv.tmp", "partial")
        put("voices/voices.json", "{}")
        put("custom_voices/custom_one.mtv", "my custom voice")
        put("custom_voices/custom_voices.json", "[custom metadata]")
        put("custom_voices/nested/amelia.mtv", "another custom voice")

        val assets = linkedMapOf(
            "models/model.gguf" to "model",
            "neutts-data/english/acronyms.txt" to "same",
            "neutts-data/zh_g2p.bin" to "newdata!",
            "neutts-data/spanish/acronyms.txt" to "new",
            "voices/jonas.mtv" to "bbbb",
            "voices/arthur.mtv" to "arthur",
            "voices/voices.json" to "{\"arthur\":{}}"
        )
        val opened = mutableListOf<String>()
        val stamp = extract(assets, opened)

        for ((path, text) in assets) assertEquals(path, text, File(root, path).readText())
        assertFalse(opened.contains("models/model.gguf"))
        assertFalse(opened.contains("neutts-data/english/acronyms.txt"))
        assertTrue(opened.contains("voices/jonas.mtv"))
        assertFalse(File(root, "voices/amelia.mtv").exists())
        assertFalse(File(root, "voices/jonas.mtv.tmp").exists())
        assertFalse(File(root, "neutts-data/fr").exists())
        assertEquals("my custom voice", File(root, "custom_voices/custom_one.mtv").readText())
        assertEquals("[custom metadata]", File(root, "custom_voices/custom_voices.json").readText())
        assertEquals("another custom voice", File(root, "custom_voices/nested/amelia.mtv").readText())
        assertEquals(stamp, File(root, ".extract_stamp").readText())

        opened.clear()
        extract(assets, opened)
        assertTrue(opened.isEmpty())

        File(root, "voices/arthur.mtv").delete()
        extract(assets, opened)
        assertEquals(listOf("voices/arthur.mtv"), opened)
    }

    @Test
    fun interruptedUpgradeRetriesWithoutMarkingExtractionComplete() {
        put(".extract_stamp", "v6-oldstamp")
        put("voices/amelia.mtv", "old")
        put("custom_voices/custom_one.mtv", "custom")
        val assets = linkedMapOf("voices/arthur.mtv" to "arthur", "voices/nora.mtv" to "nora")
        val entries = AssetExtractor.parseManifest(manifest(assets))
        val stamp = AssetExtractor.computeStamp(manifest(assets))
        var failed = false
        try {
            AssetExtractor.extractAssets(root, entries, stamp) { path ->
                if (path == "voices/nora.mtv") throw IOException("interrupted")
                ByteArrayInputStream(assets.getValue(path).toByteArray())
            }
        } catch (_: IOException) {
            failed = true
        }
        assertTrue(failed)
        assertFalse(AssetExtractor.checkAlreadyExtracted(root, entries, stamp))
        assertEquals("custom", File(root, "custom_voices/custom_one.mtv").readText())

        val opened = mutableListOf<String>()
        extract(assets, opened)
        assertEquals(listOf("voices/nora.mtv"), opened)
        assertFalse(File(root, "voices/amelia.mtv").exists())
        assertTrue(AssetExtractor.checkAlreadyExtracted(root, entries, stamp))
    }

    @Test
    fun cleanupDoesNotFollowSymbolicLinks() {
        val custom = put("custom_voices/custom_one.mtv", "custom")
        val voices = File(root, "voices").apply { mkdirs() }
        Files.createSymbolicLink(File(voices, "link").toPath(), custom.parentFile!!.toPath())
        extract(mapOf("voices/arthur.mtv" to "arthur"))
        assertFalse(File(voices, "link").exists())
        assertEquals("custom", custom.readText())
    }

    @Test
    fun bundledManifestMatchesVoiceAndNormalizationAssets() {
        val assets = listOf(File("src/main/assets"), File("app/src/main/assets")).first { it.isDirectory }
        val entries = AssetExtractor.parseManifest(File(assets, "asset_manifest.txt").readText())
        val bundled = listOf("voices", "neutts-data").flatMap { dir ->
            File(assets, dir).walkTopDown().filter { it.isFile }.toList()
        }
        assertEquals(
            bundled.map { it.relativeTo(assets).invariantSeparatorsPath }.toSet(),
            entries.filter { !it.assetPath.startsWith("models/") }.map { it.assetPath }.toSet()
        )
        for (file in bundled) {
            val path = file.relativeTo(assets).invariantSeparatorsPath
            val entry = entries.first { it.assetPath == path }
            val bytes = file.readBytes()
            assertEquals(path, bytes.size.toLong(), entry.sizeBytes)
            assertEquals(path, hash(bytes), entry.sha256)
        }
        assertEquals(1, AssetExtractor.parseManifest("voices/a.mtv\t3\n").size)
    }
}
