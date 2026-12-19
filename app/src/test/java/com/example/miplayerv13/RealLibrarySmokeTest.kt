package com.example.miplayerv13

import com.example.miplayerv13.data.CatalogDeduplicator
import com.example.miplayerv13.data.DirectAudioTagReader
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream

/**
 * Smoke test sobre la biblioteca REAL del usuario (se omite si la carpeta no existe, p.ej. en CI).
 * Verifica que ningún lector de metadatos lance excepciones y que las notas de voz se filtren.
 */
class RealLibrarySmokeTest {

    private val root = File(System.getProperty("user.home") ?: "", "Downloads/musicas")

    @Test
    fun voiceNoteNames_areDetected() {
        assertTrue(CatalogDeduplicator.isVoiceNoteFileName("WhatsApp Ptt 2026-10-26 at 20.43.14.ogg"))
        assertTrue(CatalogDeduplicator.isVoiceNoteFileName("PTT-20261026-WA0001.opus"))
        assertTrue(CatalogDeduplicator.isVoiceNoteFileName("AUD-20261026-WA0002.m4a"))
        assertFalse(CatalogDeduplicator.isVoiceNoteFileName("Audio Slave - Like a Stone.flac"))
        assertFalse(CatalogDeduplicator.isVoiceNoteFileName("Recuerdos - Amalia.mp3"))
        assertFalse(CatalogDeduplicator.isVoiceNoteFileName("Baby Be Mine.mp3"))
    }

    @Test
    fun realFiles_neverCrashReader_andReportCoverage() {
        assumeTrue(root.isDirectory)
        val files = root.walkTopDown().filter { it.isFile }.toList()
        var audio = 0
        var parsed = 0
        var withTitle = 0
        var withArtist = 0
        var withDuration = 0
        var voice = 0
        val failures = mutableListOf<String>()
        val byExt = sortedMapOf<String, IntArray>()
        for (f in files) {
            if (!CatalogDeduplicator.isStrictlyAudioFile(f.name, null, f.absolutePath)) continue
            if (CatalogDeduplicator.isVoiceNoteFileName(f.name)) { voice++; continue }
            audio++
            val ext = f.extension.lowercase()
            val stat = byExt.getOrPut(ext) { IntArray(2) }
            stat[0]++
            try {
                val tags = BufferedInputStream(FileInputStream(f), 32 * 1024).use {
                    DirectAudioTagReader.readFromStream(it, ext, f.length())
                }
                if (tags != null) {
                    parsed++; stat[1]++
                    if (!tags.title.isNullOrBlank()) withTitle++
                    if (!tags.artist.isNullOrBlank()) withArtist++
                    if (tags.durationMs > 0) withDuration++
                }
            } catch (t: Throwable) {
                failures += "${f.name}: ${t.javaClass.simpleName} ${t.message}"
            }
        }
        println("REAL_LIBRARY audio=$audio voiceSkipped=$voice parsed=$parsed title=$withTitle artist=$withArtist duration=$withDuration")
        byExt.forEach { (e, s) -> println("REAL_LIBRARY ext=$e total=${s[0]} parsed=${s[1]}") }
        failures.take(20).forEach { println("REAL_LIBRARY FAIL $it") }
        assertTrue("Reader threw on ${failures.size} real files: ${failures.take(5)}", failures.isEmpty())
    }

    @Test
    fun realFiles_ebmlM4aParsesCleanly_andAllZeroFilesAreRejectedByHeaderCheck() {
        assumeTrue(root.isDirectory)
        val files = root.walkTopDown().filter { it.isFile }.toList()
        var ebmlM4aParsed = 0
        var corruptRejected = 0
        for (f in files) {
            if (!CatalogDeduplicator.isStrictlyAudioFile(f.name, null, f.absolutePath)) continue
            if (CatalogDeduplicator.isVoiceNoteFileName(f.name)) continue
            val hdr = ByteArray(4096)
            val n = FileInputStream(f).use { it.read(hdr) }
            val isAllZeroHead = n > 0 && (0 until n).all { hdr[it] == 0.toByte() }
            if (isAllZeroHead) {
                // Only assert rejection if the entire file is truly all-zero
                val hasAnyNonZeroLater = FileInputStream(f).use { fs ->
                    val chunk = ByteArray(262_144)
                    var any = false
                    var r: Int
                    while (fs.read(chunk).also { r = it } > 0) {
                        if ((0 until r).any { chunk[it] != 0.toByte() }) { any = true; break }
                    }
                    any
                }
                if (!hasAnyNonZeroLater) {
                    assertFalse("All-zero corrupt file ${f.name} must be rejected", DirectAudioTagReader.hasVerifiableAudioHeaderBytes(hdr, n))
                    corruptRejected++
                }
            }
            if (f.extension.equals("m4a", ignoreCase = true) && n >= 4 &&
                (hdr[0].toInt() and 0xFF) == 0x1A && (hdr[1].toInt() and 0xFF) == 0x45 &&
                (hdr[2].toInt() and 0xFF) == 0xDF && (hdr[3].toInt() and 0xFF) == 0xA3
            ) {
                val tags = BufferedInputStream(FileInputStream(f), 32 * 1024).use {
                    DirectAudioTagReader.readFromStream(it, "m4a", f.length())
                }
                assertTrue("Valid EBML M4A ${f.name} must parse", tags != null && (tags.durationMs > 0L || tags.sampleRateHz > 0))
                ebmlM4aParsed++
            }
        }
        println("REAL_LIBRARY ebmlM4aParsed=$ebmlM4aParsed corruptRejected=$corruptRejected")
        assertTrue("Expected EBML M4A files in real folder to parse", ebmlM4aParsed > 0)
    }
}
