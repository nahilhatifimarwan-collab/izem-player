package com.example.miplayerv13

import android.content.SharedPreferences
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import com.example.miplayerv13.audio.AudioOutputRoute
import com.example.miplayerv13.audio.CozySynthState
import com.example.miplayerv13.audio.DjTrackAnalysis
import com.example.miplayerv13.audio.DjTransitionStyle
import com.example.miplayerv13.audio.EbuR128Analyzer
import com.example.miplayerv13.audio.IzemAiBeatTracker
import com.example.miplayerv13.audio.IzemAutoMixPlanner
import com.example.miplayerv13.audio.IzemMelSpectrogram
import com.example.miplayerv13.audio.IzemSmartShuffleEngine
import com.example.miplayerv13.audio.PcmCaptureBuffer
import com.example.miplayerv13.data.IzemDiagnostics
import com.example.miplayerv13.audio.IzemSoundProfile
import com.example.miplayerv13.audio.ReplayGainCalculator
import com.example.miplayerv13.audio.ReplayGainMetadata
import com.example.miplayerv13.audio.ReplayGainMode
import com.example.miplayerv13.audio.classifyOutputDeviceTypes
import com.example.miplayerv13.audio.computeAnalogFadeGain
import com.example.miplayerv13.audio.computeCandleFlickerFactor
import com.example.miplayerv13.audio.computeTonearmAngleDeg
import com.example.miplayerv13.audio.computeWarmLampDimFactor
import com.example.miplayerv13.audio.countRemainingTracksInAlbum
import com.example.miplayerv13.audio.deserializeCustomProfiles
import com.example.miplayerv13.audio.isLastTrackOfCurrentAlbum
import com.example.miplayerv13.audio.serializeCustomProfiles
import com.example.miplayerv13.audio.synthesizeCozyFramePcm16
import com.example.miplayerv13.components.ANALOG_CANDLE_FLAME_X
import com.example.miplayerv13.components.ANALOG_CANDLE_FLAME_Y
import com.example.miplayerv13.components.ANALOG_TONEARM_PIVOT_X
import com.example.miplayerv13.components.ANALOG_TONEARM_PIVOT_Y
import com.example.miplayerv13.components.AnimatedCoverStyle
import com.example.miplayerv13.components.IzemLyricClock
import com.example.miplayerv13.components.IzemLyricClockReading
import com.example.miplayerv13.components.LyricLine
import com.example.miplayerv13.components.LyricWord
import com.example.miplayerv13.components.argbToHsv
import com.example.miplayerv13.components.splitBackingVocals
import com.example.miplayerv13.components.computeAnalogPlatterProjection
import com.example.miplayerv13.components.computeAnimatedCoverTransform
import com.example.miplayerv13.components.computeEaselDestinationQuad
import com.example.miplayerv13.components.computeLandscapeRoomSubjectRect
import com.example.miplayerv13.components.computeRoomCropRect
import com.example.miplayerv13.components.computeSmokedAcrylicPixel
import com.example.miplayerv13.components.extractCleanQuoteLines
import com.example.miplayerv13.components.formatHexColor
import com.example.miplayerv13.components.hsvToRgbArgb
import com.example.miplayerv13.components.isDolbyAtmosFormat
import com.example.miplayerv13.components.isPointInsideQuad
import com.example.miplayerv13.components.parseHexColorArgb
import com.example.miplayerv13.components.resolveVinylSideLabel
import com.example.miplayerv13.components.toggleLyricLineSelection
import com.example.miplayerv13.data.AiPlaylistConstraints
import com.example.miplayerv13.data.AlbumLinerNotesRepository
import com.example.miplayerv13.data.BackupCategorySelection
import com.example.miplayerv13.data.BackupValidationResult
import com.example.miplayerv13.data.CatalogDeduplicator
import com.example.miplayerv13.data.DirectAudioTagReader
import com.example.miplayerv13.data.IzemBackupManager
import com.example.miplayerv13.data.IzemLyricsSourcePreference
import com.example.miplayerv13.data.IzemPlaylistMood
import com.example.miplayerv13.data.IzemUserProfile
import com.example.miplayerv13.data.LinerNotesSource
import com.example.miplayerv13.data.MoodPlaylistGenerator
import com.example.miplayerv13.data.OnlineMetadataEnricher
import com.example.miplayerv13.data.RediscoverEngine
import com.example.miplayerv13.data.lyricsSourcePrefKeyForTrack
import com.example.miplayerv13.data.parseLyricsSourcePreference
import com.example.miplayerv13.service.resolveLockScreenLyricPair
import com.example.miplayerv13.service.shouldShowLockScreenOverlay
import com.example.miplayerv13.utils.resolveEffectiveLanguageTag
import com.example.miplayerv13.data.PlaylistEnergyArc
import com.example.miplayerv13.data.WrappedPeriod
import com.example.miplayerv13.data.WrappedSessionTracker
import com.example.miplayerv13.data.computeListeningStreaks
import com.example.miplayerv13.data.normalizeUserHandle
import com.example.miplayerv13.database.PlaybackHistoryEvent
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.screens.buildAlbumShelfRows
import com.example.miplayerv13.screens.rankSearchTracks
import com.example.miplayerv13.service.SanitizingPlayerListener
import com.example.miplayerv13.viewmodel.IzemQueueMutator
import com.example.miplayerv13.viewmodel.OPTIMISTIC_PLAY_GRACE_MS
import com.example.miplayerv13.viewmodel.inferArtistAndTitleFromStem
import com.example.miplayerv13.viewmodel.lyricsOffsetPrefKeyForTrack
import com.example.miplayerv13.viewmodel.resolveEffectivePlayingState
import com.example.miplayerv13.viewmodel.sanitizePlaylistEntryTitle
import com.example.miplayerv13.viewmodel.shouldPollPlaybackProgress
import com.example.miplayerv13.viewmodel.shouldTriggerLaunchLibraryScan
import com.example.miplayerv13.widgets.IzemWidgetHelper
import java.lang.reflect.Proxy
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.lang.reflect.Modifier

class IzemAuditRegressionTest {

    @Test
    fun backupExport_excludesGroqApiKeyAndSecrets_keepsAudioSettings() {
        val fakeStudioPrefs = InMemorySharedPreferences(
            mapOf(
                "groq_api_key" to "gsk_super_secret_test_key_123",
                "user_auth_token" to "tok_secret_456",
                "custom_secret" to "hidden_val",
                "crossfade_sec" to 0,
                "warm_lamp_mode" to true,
                "theme_mode" to "NUVIO_DYNAMIC"
            )
        )
        val fakeDspPrefs = InMemorySharedPreferences(
            mapOf(
                "eq_enabled" to true,
                "dsp_speed" to 1.0f
            )
        )

        val json = IzemBackupManager.exportToJsonString(
            tracks = emptyList(),
            historyEvents = emptyList(),
            playlistNames = emptyList(),
            playlistSongsMap = emptyMap(),
            playlistCoversMap = emptyMap(),
            studioPrefs = fakeStudioPrefs,
            dspPrefs = fakeDspPrefs,
            selection = BackupCategorySelection(
                includeTracksMetadata = false,
                includePlaybackHistory = false,
                includePlaylistsAndFavorites = false,
                includeSettingsAndDsp = true
            )
        )

        assertFalse("groq_api_key key must not be exported", json.contains("groq_api_key"))
        assertFalse("groq_api_key value must not be exported", json.contains("gsk_super_secret_test_key_123"))
        assertFalse("token key must not be exported", json.contains("user_auth_token"))
        assertFalse("secret key must not be exported", json.contains("custom_secret"))
        assertTrue("Safe setting warm_lamp_mode must remain", json.contains("warm_lamp_mode"))
        assertTrue("Safe DSP setting eq_enabled must remain", json.contains("eq_enabled"))
    }

    @Test
    fun albumShelfRows_preservesFirstAlbumAndDoesNotDuplicateLeadAlbum() {
        val alpha = "Alpha Album"
        val beta = "Beta Album"
        val thriller = "Thriller" // Lead album not at index 0
        val zulu = "Zulu Album"
        val albums = listOf(alpha, beta, thriller, zulu)

        val shelfRows = buildAlbumShelfRows(albums, leadAlbum = thriller)
        val flattened = shelfRows.flatten()

        assertTrue("First album in catalog must stay visible in shelf", flattened.contains(alpha))
        assertTrue("Second album must stay visible in shelf", flattened.contains(beta))
        assertTrue("Last album must stay visible in shelf", flattened.contains(zulu))
        assertFalse("Featured lead album must not be duplicated in shelf", flattened.contains(thriller))
        assertEquals(3, flattened.size)
    }

    @Test
    fun playlistEntrySanitization_removesPipeAndMatchesConsistently() {
        val rawTitle = "  Thriller | Live 1988  "
        val sanitized = sanitizePlaylistEntryTitle(rawTitle)
        assertEquals("Thriller  Live 1988", sanitized)
        assertFalse(sanitized.contains("|"))

        val stored = listOf(sanitized).joinToString("|")
        val split = stored.split("|").filter { it.isNotBlank() }
        assertTrue(split.contains(sanitizePlaylistEntryTitle(rawTitle)))
        val remaining = split.toMutableList().apply { remove(sanitizePlaylistEntryTitle(rawTitle)) }
        assertTrue(remaining.isEmpty())
    }

    @Test
    fun deduplicator_preservesFavoriteAndPlayCountOnWinningEntity() {
        val duplicateWithFav = TrackEntity(
            uri = "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/01.mp3",
            title = "Billie Jean",
            artist = "Michael Jackson",
            album = "Thriller",
            year = "1982",
            albumArtPath = null,
            format = "MP3",
            playCount = 9,
            isFavorite = true,
            durationMs = 294_000L,
            fileSizeBytes = 7_500_000L
        )
        val canonical = TrackEntity(
            uri = "content://media/external/audio/media/101",
            title = "Billie Jean",
            artist = "Michael Jackson",
            album = "Thriller",
            year = "1982",
            albumArtPath = "file:///cache/art.jpg",
            format = "MP3",
            playCount = 2,
            isFavorite = false,
            durationMs = 294_100L,
            fileSizeBytes = 7_500_100L
        )

        val (deduped, dropped) = CatalogDeduplicator.deduplicateSafely(listOf(canonical, duplicateWithFav))
        assertEquals(1, deduped.size)
        assertEquals(1, dropped.size)
        assertTrue("Merged survivor must preserve favorite flag", deduped.first().isFavorite)
        assertEquals("Merged survivor must preserve max play count", 9, deduped.first().playCount)
    }

    @Test
    fun turntableClockWidgetLayout_doesNotContainForbiddenRemoteViewsViewTag() {
        val candidatePaths = listOf(
            File("src/main/res/layout/widget_turntable_clock_layout.xml"),
            File("app/src/main/res/layout/widget_turntable_clock_layout.xml")
        )
        val xmlFile = candidatePaths.firstOrNull { it.exists() }
            ?: error("Could not locate widget_turntable_clock_layout.xml from ${File(".").absolutePath}")

        val xml = xmlFile.readText(Charsets.UTF_8)
        assertFalse("RemoteViews layout must not contain raw <View> tag", Regex("<View\\b").containsMatchIn(xml))
        assertTrue("Header must contain TextClock", xml.contains("<TextClock"))
    }

    @Test
    fun strictAudioFilter_rejectsNonAudioExtensionsEvenWithAudioMime() {
        assertFalse(CatalogDeduplicator.isStrictlyAudioFile("portada.avif", "audio/mpeg"))
        assertFalse(CatalogDeduplicator.isStrictlyAudioFile("pagina.html", "audio/mp4"))
        assertFalse(CatalogDeduplicator.isStrictlyAudioFile("cache.bin", "audio/ogg"))
        assertFalse(CatalogDeduplicator.isStrictlyAudioFile("descarga.part", "audio/flac"))
        assertFalse(CatalogDeduplicator.isStrictlyAudioFile("video.mpeg", "audio/mpeg"))
        assertFalse(CatalogDeduplicator.isStrictlyAudioFile("datos.dat", "audio/wav"))

        assertTrue(
            CatalogDeduplicator.isStrictlyAudioFile(
                nameOrUri = "08. P.Y.T.",
                mimeType = "audio/mpeg",
                secondaryPathOrUri = "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/08.%20P.Y.T..mp3"
            )
        )
        assertTrue(CatalogDeduplicator.isStrictlyAudioFile("06 - Billie Jean.mp3", "audio/mpeg"))
        assertTrue(CatalogDeduplicator.isStrictlyAudioFile("02 - Thriller.flac", "application/flac"))
        assertTrue(CatalogDeduplicator.isStrictlyAudioFile("03 - Mix.opus", "audio/opus"))
        assertTrue(CatalogDeduplicator.isStrictlyAudioFile("04 - Live.m4a", "audio/mp4"))
        assertTrue(CatalogDeduplicator.isStrictlyAudioFile("05 - Lossless.alac", "audio/alac"))
        assertTrue(
            CatalogDeduplicator.isStrictlyAudioFile(
                nameOrUri = "01 - Billie Jean.flac",
                mimeType = "audio/flac",
                secondaryPathOrUri = "/storage/emulated/0/Telegram/Telegram Audio/01 - Billie Jean.flac"
            )
        )
    }

    @Test
    fun directTagReader_parsesHiResAlacWithMoovAfterLargeMdat_andFreeformTags() {
        fun atom(type: String, payload: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            val dos = DataOutputStream(out)
            dos.writeInt(8 + payload.size)
            dos.write(type.toByteArray(Charsets.ISO_8859_1))
            dos.write(payload)
            return out.toByteArray()
        }
        fun textAtom(type: String, text: String): ByteArray {
            val utf8 = text.toByteArray(Charsets.UTF_8)
            val dataOut = ByteArrayOutputStream()
            val dos = DataOutputStream(dataOut)
            dos.writeInt(16 + utf8.size)
            dos.write("data".toByteArray(Charsets.ISO_8859_1))
            dos.writeInt(1) // UTF-8 indicator
            dos.writeInt(0)
            dos.write(utf8)
            return atom(type, dataOut.toByteArray())
        }

        // ALAC AudioSampleEntry (28 bytes body) + nested 'alac' Magic Cookie (4 + 24 bytes: 24-bit, 96000 Hz)
        val cookiePayload = ByteArray(28).apply {
            // version/flags = 0 (0..3)
            // ALACSpecificConfig starts at 4: bitDepth at +5 => index 9; sampleRate BE at +20 => index 24..27
            this[9] = 24
            this[24] = ((96_000 ushr 24) and 0xFF).toByte()
            this[25] = ((96_000 ushr 16) and 0xFF).toByte()
            this[26] = ((96_000 ushr 8) and 0xFF).toByte()
            this[27] = (96_000 and 0xFF).toByte()
        }
        val alacCookieAtom = atom("alac", cookiePayload)
        val sampleEntryBody = ByteArrayOutputStream().apply {
            val hdr28 = ByteArray(28)
            hdr28[16] = 0; hdr28[17] = 24 // sampleSize = 24
            write(hdr28)
            write(alacCookieAtom)
        }.toByteArray()
        val alacSampleEntry = atom("alac", sampleEntryBody)
        val stsdPayload = ByteArrayOutputStream().apply {
            val dos = DataOutputStream(this)
            dos.writeInt(0) // version/flags
            dos.writeInt(1) // entry_count
            dos.write(alacSampleEntry)
        }.toByteArray()
        val trak = atom("trak", atom("mdia", atom("minf", atom("stbl", atom("stsd", stsdPayload)))))

        // Freeform ---- atom for ALBUMARTIST
        val meanAtom = atom("mean", ByteArray(4) + "com.apple.iTunes".toByteArray(Charsets.UTF_8))
        val nameAtom = atom("name", ByteArray(4) + "ALBUMARTIST".toByteArray(Charsets.UTF_8))
        val dataFree = ByteArrayOutputStream().apply {
            val v = "Daft Punk".toByteArray(Charsets.UTF_8)
            val dos = DataOutputStream(this)
            dos.writeInt(16 + v.size)
            dos.write("data".toByteArray(Charsets.ISO_8859_1))
            dos.writeInt(1)
            dos.writeInt(0)
            dos.write(v)
        }.toByteArray()
        val freeform = atom("----", meanAtom + nameAtom + dataFree)

        // Numeric gnre atom: 14 => ID3V1_GENRES[13] == "Pop"
        val gnreData = ByteArrayOutputStream().apply {
            val dos = DataOutputStream(this)
            dos.writeInt(18)
            dos.write("data".toByteArray(Charsets.ISO_8859_1))
            dos.writeInt(0)
            dos.writeInt(0)
            dos.writeShort(14)
        }.toByteArray()
        val gnreAtom = atom("gnre", gnreData)

        val ilst = atom(
            "ilst",
            textAtom("\u00A9nam", "Give Life Back to Music") +
                textAtom("\u00A9ART", "Daft Punk feat. Nile Rodgers") +
                textAtom("\u00A9alb", "Random Access Memories") +
                textAtom("\u00A9day", "2013-05-17") +
                gnreAtom +
                freeform
        )
        val meta = atom("meta", ByteArray(4) + ilst)
        val udta = atom("udta", meta)
        val mvhdBody = ByteArray(100).apply {
            // version 0: timescale at 12..15 (1000), duration at 16..19 (275000 ms)
            this[14] = (1000 ushr 8).toByte(); this[15] = (1000 and 0xFF).toByte()
            this[16] = ((275_000 ushr 24) and 0xFF).toByte()
            this[17] = ((275_000 ushr 16) and 0xFF).toByte()
            this[18] = ((275_000 ushr 8) and 0xFF).toByte()
            this[19] = (275_000 and 0xFF).toByte()
        }
        val moov = atom("moov", atom("mvhd", mvhdBody) + trak + udta)
        val ftyp = atom("ftyp", "M4A \u0000\u0000\u0000\u0000M4A mp42".toByteArray(Charsets.ISO_8859_1))
        // Place a >11 MB mdat BEFORE moov (previously broke at 10 MB limit!)
        val largeMdatSize = 11 * 1024 * 1024
        val mdatHdr = ByteArrayOutputStream().apply {
            val dos = DataOutputStream(this)
            dos.writeInt(8 + largeMdatSize)
            dos.write("mdat".toByteArray(Charsets.ISO_8859_1))
        }.toByteArray()

        val fullStream = java.io.SequenceInputStream(
            java.util.Collections.enumeration(
                listOf(
                    ByteArrayInputStream(ftyp),
                    ByteArrayInputStream(mdatHdr),
                    ByteArrayInputStream(ByteArray(largeMdatSize)),
                    ByteArrayInputStream(moov)
                )
            )
        )

        val parsed = DirectAudioTagReader.readFromStream(fullStream, "m4a", (ftyp.size + 8 + largeMdatSize + moov.size).toLong())
        assertNotNull("ALAC moov after >10MB mdat must be parsed", parsed)
        assertEquals("ALAC", parsed!!.formatLabel)
        assertEquals(24, parsed.bitDepth)
        assertEquals(96_000, parsed.sampleRateHz)
        assertEquals("Give Life Back to Music", parsed.title)
        assertEquals("Daft Punk feat. Nile Rodgers", parsed.artist)
        assertEquals("Daft Punk", parsed.albumArtist)
        assertEquals("Random Access Memories", parsed.album)
        assertEquals("2013", parsed.year)
        assertEquals("Pop", parsed.genre)
        assertEquals(275_000L, parsed.durationMs)
    }

    @Test
    fun id3v24_handlesDataLengthIndicatorFlag_multiArtists_andNumericGenre() {
        fun id3v24FrameWithDli(id: String, payloadWithEnc: ByteArray): ByteArray {
            val dli = ByteArray(4) // 4-byte synchsafe data length indicator before encoding byte
            val totalSize = dli.size + payloadWithEnc.size
            val out = ByteArrayOutputStream()
            out.write(id.toByteArray(Charsets.ISO_8859_1))
            // synchsafe frame size
            out.write((totalSize ushr 21) and 0x7F)
            out.write((totalSize ushr 14) and 0x7F)
            out.write((totalSize ushr 7) and 0x7F)
            out.write(totalSize and 0x7F)
            // frame flags: 0x0001 (Data Length Indicator)
            out.write(0x00)
            out.write(0x01)
            out.write(dli)
            out.write(payloadWithEnc)
            return out.toByteArray()
        }

        val tit2 = id3v24FrameWithDli("TIT2", byteArrayOf(3) + "The Girl Is Mine".toByteArray(Charsets.UTF_8))
        val tpe1 = id3v24FrameWithDli("TPE1", byteArrayOf(3) + "Michael Jackson\u0000Paul McCartney".toByteArray(Charsets.UTF_8))
        val tcon = id3v24FrameWithDli("TCON", byteArrayOf(3) + "(17)".toByteArray(Charsets.UTF_8))
        val frames = tit2 + tpe1 + tcon

        val tagOut = ByteArrayOutputStream()
        tagOut.write("ID3".toByteArray(Charsets.ISO_8859_1))
        tagOut.write(4) // v2.4
        tagOut.write(0)
        tagOut.write(0) // flags
        val sz = frames.size
        tagOut.write((sz ushr 21) and 0x7F)
        tagOut.write((sz ushr 14) and 0x7F)
        tagOut.write((sz ushr 7) and 0x7F)
        tagOut.write(sz and 0x7F)
        tagOut.write(frames)

        val tags = DirectAudioTagReader.readFromStream(ByteArrayInputStream(tagOut.toByteArray()), "mp3", tagOut.size().toLong())
        assertNotNull(tags)
        assertEquals("The Girl Is Mine", tags!!.title)
        assertEquals("Michael Jackson, Paul McCartney", tags.artist)
        assertEquals("Rock", tags.genre)
    }

    @Test
    fun mergeAndStemInference_upgradesStaleTelegramAndM4aRecordsToRealAlacMetadata() {
        val (infArtist, infTitle) = inferArtistAndTitleFromStem("Daft Punk - Something About Us")
        assertEquals("Daft Punk", infArtist)
        assertEquals("Something About Us", infTitle)

        val staleExisting = TrackEntity(
            uri = "content://media/external/audio/media/777",
            title = "BOT_991_track01",
            artist = "Artista desconocido",
            album = "Telegram Audio",
            year = "",
            albumArtPath = null,
            format = "M4A",
            playCount = 5,
            isFavorite = true,
            durationMs = 231_000L
        )
        val freshlyReadAlac = TrackEntity(
            uri = "content://media/external/audio/media/777",
            title = "Something About Us",
            artist = "Daft Punk",
            album = "Discovery",
            albumArtist = "Daft Punk",
            year = "2001",
            albumArtPath = "file:///cache/art_777.jpg",
            format = "ALAC",
            trackNumber = 9,
            sampleRateHz = 44_100,
            bitDepth = 16,
            bitrateKbps = 890,
            durationMs = 231_200L
        )

        val merged = CatalogDeduplicator.mergePreservingUserData(staleExisting, freshlyReadAlac)
        assertEquals("Something About Us", merged.title)
        assertEquals("Daft Punk", merged.artist)
        assertEquals("Discovery", merged.album)
        assertEquals("ALAC", merged.format)
        assertEquals(9, merged.trackNumber)
        assertEquals(5, merged.playCount)
        assertTrue(merged.isFavorite)
    }

    @Test
    fun audioHeaderValidator_rejectsCorruptAndGarbage_acceptsValidContainersAndRawMp3() {
        val allZeros = ByteArray(1024)
        assertFalse(DirectAudioTagReader.hasVerifiableAudioHeaderBytes(allZeros, allZeros.size))

        val x86Garbage = byteArrayOf(0x5B, 0xC3.toByte(), 0xCC.toByte(), 0xCC.toByte(), 0x53, 0x48, 0x89.toByte(), 0xFB.toByte())
        assertFalse(DirectAudioTagReader.hasVerifiableAudioHeaderBytes(x86Garbage, x86Garbage.size))

        val zipMagic = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x00, 0x00)
        assertFalse(DirectAudioTagReader.hasVerifiableAudioHeaderBytes(zipMagic, zipMagic.size))

        assertTrue(DirectAudioTagReader.hasVerifiableAudioHeaderBytes("fLaC\u0000\u0000\u0000\u0022".toByteArray(Charsets.ISO_8859_1), 8))
        assertTrue(DirectAudioTagReader.hasVerifiableAudioHeaderBytes("ID3\u0004\u0000\u0000\u0000\u0000".toByteArray(Charsets.ISO_8859_1), 8))
        assertTrue(DirectAudioTagReader.hasVerifiableAudioHeaderBytes("OggS\u0000\u0002\u0000\u0000".toByteArray(Charsets.ISO_8859_1), 8))
        assertTrue(DirectAudioTagReader.hasVerifiableAudioHeaderBytes(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 0x9F.toByte(), 0x42, 0x86.toByte(), 0x81.toByte()), 8))
        assertTrue(DirectAudioTagReader.hasVerifiableAudioHeaderBytes("\u0000\u0000\u0000 ftypM4A ".toByteArray(Charsets.ISO_8859_1), 12))
        assertTrue(DirectAudioTagReader.hasVerifiableAudioHeaderBytes("RIFF\u0024\u0000\u0000\u0000WAVE".toByteArray(Charsets.ISO_8859_1), 12))

        // Consecutive MPEG-1 Layer III 128 kbps 44100 Hz frames (frame length = 417 bytes)
        val rawMp3 = ByteArray(1024)
        for (off in listOf(0, 417)) {
            rawMp3[off] = 0xFF.toByte()
            rawMp3[off + 1] = 0xFB.toByte() // MPEG1, Layer III, no CRC
            rawMp3[off + 2] = 0x90.toByte() // 128 kbps, 44100 Hz, padding 0
            rawMp3[off + 3] = 0x00
        }
        assertTrue(DirectAudioTagReader.hasVerifiableAudioHeaderBytes(rawMp3, rawMp3.size))
    }

    @Test
    fun ebmlParser_extractsOpusMetadataAndDuration_andRawMp3Parser_handlesId3LessMp3() {
        fun ebmlElem(idBytes: ByteArray, content: ByteArray): ByteArray {
            val len = content.size
            val sizeOut = when {
                len < 0x7F -> byteArrayOf((0x80 or len).toByte())
                len < 0x3FFF -> byteArrayOf((0x40 or (len shr 8)).toByte(), (len and 0xFF).toByte())
                else -> error("test helper too big")
            }
            return idBytes + sizeOut + content
        }
        fun float64Bytes(v: Double): ByteArray {
            val bits = java.lang.Double.doubleToLongBits(v)
            val b = ByteArray(8)
            for (i in 0..7) b[7 - i] = ((bits ushr (i * 8)) and 0xFFL).toByte()
            return b
        }

        val ebmlHeader = ebmlElem(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()), byteArrayOf(0x42, 0x86.toByte(), 0x81.toByte(), 0x01))
        val infoBody = ebmlElem(byteArrayOf(0x2A, 0xD7.toByte(), 0xB1.toByte()), byteArrayOf(0x0F, 0x42, 0x40)) +
            ebmlElem(byteArrayOf(0x44, 0x89.toByte()), float64Bytes(125_400.0))
        val infoEl = ebmlElem(byteArrayOf(0x15, 0x49, 0xA9.toByte(), 0x66), infoBody)

        val audioEl = ebmlElem(byteArrayOf(0xE1.toByte()), ebmlElem(byteArrayOf(0xB5.toByte()), float64Bytes(48_000.0)))
        val trackEntry = ebmlElem(byteArrayOf(0xAE.toByte()), ebmlElem(byteArrayOf(0x86.toByte()), "A_OPUS".toByteArray(Charsets.UTF_8)) + audioEl)
        val tracksEl = ebmlElem(byteArrayOf(0x16, 0x54, 0xAE.toByte(), 0x6B), trackEntry)

        fun simpleTag(k: String, v: String) = ebmlElem(
            byteArrayOf(0x67, 0xC8.toByte()),
            ebmlElem(byteArrayOf(0x45, 0xA3.toByte()), k.toByteArray(Charsets.UTF_8)) +
                ebmlElem(byteArrayOf(0x44, 0x87.toByte()), v.toByteArray(Charsets.UTF_8))
        )
        val tagEl = ebmlElem(byteArrayOf(0x73, 0x73), simpleTag("TITLE", "A Un Paso De La Luna") + simpleTag("ARTIST", "Ana Mena & Rocco Hunt"))
        val tagsEl = ebmlElem(byteArrayOf(0x12, 0x54, 0xC3.toByte(), 0x67), tagEl)
        val segmentBody = infoEl + tracksEl + tagsEl
        val segHdr = byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67, (0x40 or (segmentBody.size shr 8)).toByte(), (segmentBody.size and 0xFF).toByte())

        val fullWebm = ebmlHeader + segHdr + segmentBody
        val webmTags = DirectAudioTagReader.readFromStream(ByteArrayInputStream(fullWebm), "m4a", fullWebm.size.toLong())
        assertNotNull(webmTags)
        assertEquals("OPUS", webmTags!!.formatLabel)
        assertEquals(48_000, webmTags.sampleRateHz)
        assertEquals(125_400L, webmTags.durationMs)
        assertEquals("A Un Paso De La Luna", webmTags.title)
        assertEquals("Ana Mena & Rocco Hunt", webmTags.artist)

        val rawMp3 = ByteArray(1024)
        for (off in listOf(0, 417)) {
            rawMp3[off] = 0xFF.toByte()
            rawMp3[off + 1] = 0xFB.toByte()
            rawMp3[off + 2] = 0x90.toByte()
            rawMp3[off + 3] = 0x00
        }
        val mp3Tags = DirectAudioTagReader.readFromStream(ByteArrayInputStream(rawMp3), "mp3", 3_200_000L)
        assertNotNull(mp3Tags)
        assertEquals("MP3", mp3Tags!!.formatLabel)
        assertEquals(44_100, mp3Tags.sampleRateHz)
        assertTrue(mp3Tags.bitrateKbps >= 128)
    }

    @Test
    fun stemInference_cleansDownloadSuffixesSafely() {
        val (a1, t1) = inferArtistAndTitleFromStem("Daft Punk - Instant Crush (Official Video)")
        assertEquals("Daft Punk", a1)
        assertEquals("Instant Crush", t1)

        val (a2, t2) = inferArtistAndTitleFromStem("A Cabritinha_spotdown.org")
        assertEquals("", a2)
        assertEquals("A Cabritinha", t2)

        val (a3, t3) = inferArtistAndTitleFromStem("Anuel AA - El Manual (Audio Oficial)")
        assertEquals("Anuel AA", a3)
        assertEquals("El Manual", t3)
    }

    @Test
    fun accessibilitySafeComposeHost_declaresPublicTraversalGuardMatchingViewGroupSignature() {
        val m = AccessibilitySafeComposeHost::class.java.getDeclaredMethod(
            "findViewByAccessibilityIdTraversal",
            Int::class.javaPrimitiveType
        )
        assertTrue(Modifier.isPublic(m.modifiers))
        assertEquals(android.view.View::class.java, m.returnType)
    }

    @Test
    fun analogRoomStageGeometry_easelAndPlatterAreBoundedAndValid() {
        val scenarios = listOf(1080f to 2400f, 2400f to 1080f, 360f to 220f)
        for ((w, h) in scenarios) {
            val room = computeRoomCropRect(w, h)
            assertTrue(room.width >= w - 0.5f)
            assertTrue(room.height >= h - 0.5f)

            val quad = computeEaselDestinationQuad(room)
            assertEquals(8, quad.size)
            assertTrue(quad.all { it.isFinite() })
            // TL.y < BL.y and TR.y < BR.y; TL.x < TR.x and BL.x < BR.x
            assertTrue(quad[1] < quad[7])
            assertTrue(quad[3] < quad[5])
            assertTrue(quad[0] < quad[2])
            assertTrue(quad[6] < quad[4])

            val platter = computeAnalogPlatterProjection(room)
            assertTrue(platter.diameterPx > 0f)
            assertTrue(platter.scaleY in 0.30f..0.48f)
            assertTrue(platter.spindleX in (platter.centerX - platter.diameterPx * 0.2f)..(platter.centerX + platter.diameterPx * 0.2f))
        }
    }

    @Test
    fun analogRoomSmokedAcrylic_makesBrightStudioGrayTranslucent_preservesDarkRim() {
        val brightGray = 0xFFD0D0D0.toInt()
        val smoked = computeSmokedAcrylicPixel(brightGray)
        val smokedAlpha = (smoked ushr 24) and 0xFF
        assertTrue("Expected translucent smoked acrylic alpha, got $smokedAlpha", smokedAlpha in 28..92)

        val darkRim = 0xFF1A1B1E.toInt()
        assertEquals(darkRim, computeSmokedAcrylicPixel(darkRim))

        val transparent = 0x00FFFFFF
        assertEquals(transparent, computeSmokedAcrylicPixel(transparent))

        // Halo azulado dentado del borde de la tapa: debe bajarse alfa y neutralizarse
        val bluishFringe = 0xFFA0B4D0.toInt()
        val cleaned = computeSmokedAcrylicPixel(bluishFringe)
        val cleanedAlpha = (cleaned ushr 24) and 0xFF
        val cleanedR = (cleaned ushr 16) and 0xFF
        val cleanedB = cleaned and 0xFF
        assertTrue("Expected lowered fringe alpha, got $cleanedAlpha", cleanedAlpha <= 72)
        assertTrue("Expected bluish cast removed (r=$cleanedR, b=$cleanedB)", cleanedB <= cleanedR)
    }

    @Test
    fun widget3dLayoutAndManifest_exposeFavoriteActionAndStayUnderBinderLimit() {
        val estimatedBytes = IzemWidgetHelper.estimateRgb565Bytes(
            IzemWidgetHelper.WIDGET_3D_MAX_WIDTH_PX,
            IzemWidgetHelper.WIDGET_3D_MAX_HEIGHT_PX
        )
        assertTrue("Widget scene bitmap ($estimatedBytes B) must stay below 250 KB", estimatedBytes < 250 * 1024)
        assertEquals("com.example.miplayerv13.ACTION_TOGGLE_FAVORITE", IzemWidgetHelper.ACTION_TOGGLE_FAVORITE)

        val manifestFile = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml")
        ).firstOrNull { it.exists() }
        assertNotNull("AndroidManifest.xml should be readable from unit test cwd", manifestFile)
        val manifestText = manifestFile!!.readText()
        assertTrue(manifestText.contains(IzemWidgetHelper.ACTION_TOGGLE_FAVORITE))

        val layoutFile = listOf(
            File("src/main/res/layout/widget_turntable_3d_layout.xml"),
            File("app/src/main/res/layout/widget_turntable_3d_layout.xml")
        ).firstOrNull { it.exists() }
        assertNotNull("widget_turntable_3d_layout.xml should exist", layoutFile)
        val layoutText = layoutFile!!.readText()
        assertTrue(layoutText.contains("widget_3d_status"))
        assertTrue(layoutText.contains("widget_3d_meta"))
        assertTrue(layoutText.contains("widget_3d_scene"))
        assertTrue(layoutText.contains("widget_3d_fav"))
        assertFalse("RemoteViews layout must not contain generic <View tags", layoutText.contains("<View"))
    }

    @Test
    fun mediaSessionSafePlayer_sanitizingListenerOverridesAllPlayerListenerMethodsAndForwardsPlayState() {
        val interfaceMethods = Player.Listener::class.java.declaredMethods
        val wrapperMethods = SanitizingPlayerListener::class.java.declaredMethods
        val missing = interfaceMethods.filter { ifaceMethod ->
            wrapperMethods.none { w ->
                w.name == ifaceMethod.name && w.parameterTypes.contentEquals(ifaceMethod.parameterTypes)
            }
        }
        assertTrue(
            "SanitizingPlayerListener must declare every Player.Listener callback: missing=${missing.map { it.name }}",
            missing.isEmpty()
        )

        val dummyPlayer = Proxy.newProxyInstance(
            Player::class.java.classLoader,
            arrayOf(Player::class.java)
        ) { _, _, _ -> null } as Player

        val recorded = mutableListOf<String>()
        var forwardedMeta: MediaMetadata? = null
        val delegate = Proxy.newProxyInstance(
            Player.Listener::class.java.classLoader,
            arrayOf(Player.Listener::class.java)
        ) { _, method, args ->
            recorded.add(method.name + ":" + (args?.joinToString(",") ?: ""))
            if (method.name == "onMediaMetadataChanged" && args != null && args.isNotEmpty()) {
                forwardedMeta = args[0] as? MediaMetadata
            }
            null
        } as Player.Listener

        val wrapper = SanitizingPlayerListener(
            playerRef = dummyPlayer,
            delegate = delegate,
            stripArtworkBytes = { meta ->
                if (meta.artworkData != null) meta.buildUpon().setArtworkData(null, null).build() else meta
            }
        )

        wrapper.onIsPlayingChanged(true)
        wrapper.onPlayWhenReadyChanged(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        wrapper.onPlaybackStateChanged(Player.STATE_READY)
        wrapper.onMediaMetadataChanged(
            MediaMetadata.Builder()
                .setTitle("Billie Jean")
                .setArtist("Michael Jackson")
                .setArtworkData(byteArrayOf(1, 2, 3), MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                .build()
        )

        assertTrue(recorded.any { it.startsWith("onIsPlayingChanged:true") })
        assertTrue(recorded.any { it.startsWith("onPlayWhenReadyChanged:true") })
        assertTrue(recorded.any { it.startsWith("onPlaybackStateChanged:${Player.STATE_READY}") })
        assertNotNull(forwardedMeta)
        assertEquals("Billie Jean", forwardedMeta?.title?.toString())
        assertEquals("Michael Jackson", forwardedMeta?.artist?.toString())
        assertEquals(null, forwardedMeta?.artworkData)
    }

    @Test
    fun playbackStateResolution_asyncPlayAndBufferingKeepUiPlayingUntilConfirmedOrExpired() {
        // 1) Right after player.play(), player.isPlaying may still be false synchronously -> grace window keeps Play active
        assertTrue(
            resolveEffectivePlayingState(
                playerIsPlaying = false,
                playWhenReady = false,
                playbackState = Player.STATE_IDLE,
                optimisticPlayRequestedAtMs = 10_000L,
                nowMs = 10_250L
            )
        )

        // 2) While preparing/buffering with playWhenReady=true, UI remains Playing even past grace window
        assertTrue(
            resolveEffectivePlayingState(
                playerIsPlaying = false,
                playWhenReady = true,
                playbackState = Player.STATE_BUFFERING,
                optimisticPlayRequestedAtMs = 10_000L,
                nowMs = 15_000L
            )
        )

        // 3) Confirmed playerIsPlaying=true always resolves to true
        assertTrue(
            resolveEffectivePlayingState(
                playerIsPlaying = true,
                playWhenReady = true,
                playbackState = Player.STATE_READY,
                optimisticPlayRequestedAtMs = 0L,
                nowMs = 20_000L
            )
        )

        // 4) Once grace expires and player is neither playing nor playWhenReady, UI settles cleanly to Paused
        assertFalse(
            resolveEffectivePlayingState(
                playerIsPlaying = false,
                playWhenReady = false,
                playbackState = Player.STATE_READY,
                optimisticPlayRequestedAtMs = 10_000L,
                nowMs = 10_000L + OPTIMISTIC_PLAY_GRACE_MS + 10L
            )
        )

        // 5) STATE_ENDED always returns false even during an old grace window
        assertFalse(
            resolveEffectivePlayingState(
                playerIsPlaying = false,
                playWhenReady = true,
                playbackState = Player.STATE_ENDED,
                optimisticPlayRequestedAtMs = 10_000L,
                nowMs = 10_100L
            )
        )
    }

    @Test
    fun progressPollingCondition_wakesOnOptimisticPlayAndSleepsWhenPausedOrBackgrounded() {
        assertTrue(
            shouldPollPlaybackProgress(
                uiIsPlaying = true,
                playerIsPlaying = false,
                playWhenReady = true,
                playbackState = Player.STATE_BUFFERING,
                isAppInForeground = true,
                djArmed = false,
                optimisticPlayPending = true
            )
        )
        assertFalse(
            shouldPollPlaybackProgress(
                uiIsPlaying = false,
                playerIsPlaying = false,
                playWhenReady = false,
                playbackState = Player.STATE_READY,
                isAppInForeground = true,
                djArmed = false,
                optimisticPlayPending = false
            )
        )
        assertFalse(
            shouldPollPlaybackProgress(
                uiIsPlaying = true,
                playerIsPlaying = true,
                playWhenReady = true,
                playbackState = Player.STATE_READY,
                isAppInForeground = false,
                djArmed = false,
                optimisticPlayPending = false
            )
        )
        assertTrue(
            shouldPollPlaybackProgress(
                uiIsPlaying = false,
                playerIsPlaying = true,
                playWhenReady = true,
                playbackState = Player.STATE_READY,
                isAppInForeground = false,
                djArmed = true,
                optimisticPlayPending = false
            )
        )
    }

    @Test
    fun replayGainParserAndCalculator_normalizesQuietAndLoudTracks_withPeakSafeAntiClipping() {
        assertEquals(-6.42f, ReplayGainCalculator.parseGainDbString("-6.42 dB")!!, 0.01f)
        assertEquals(3.15f, ReplayGainCalculator.parseGainDbString("+3,15 DB")!!, 0.01f)
        assertEquals(0.985f, ReplayGainCalculator.parsePeakLinear("0.985000")!!, 0.001f)
        // RFC 7845 Q7.8: -512 (-2.0 dB vs -23 LUFS) -> +3.0 dB relative to -18 LUFS
        assertEquals(3.0f, ReplayGainCalculator.parseR128Q78ToGainDb("-512")!!, 0.01f)
        // SoundCheck: 1000 hex reference (0x3E8) -> 0 dB; 0x7D0 (2000) -> ~ -3.01 dB
        assertEquals(-3.01f, ReplayGainCalculator.parseAppleSoundCheckToGainDb("000007D0 000007D0 000007D0")!!, 0.1f)

        val meta = ReplayGainMetadata(
            trackGainDb = 5.5f,
            trackPeak = 0.75f,
            albumGainDb = -3.2f,
            albumPeak = 0.96f
        )
        assertEquals(0f, ReplayGainCalculator.computeEffectiveGainDb(meta, ReplayGainMode.OFF, isSequentialAlbumContext = false), 0.001f)
        assertEquals(-3.2f, ReplayGainCalculator.computeEffectiveGainDb(meta, ReplayGainMode.AUTO, isSequentialAlbumContext = true), 0.01f)
        // Track mode wants +5.5 dB, but peak=0.75 restricts safe ceiling to ~2.4 dB (-0.1 dBFS)
        val peakLimited = ReplayGainCalculator.computeEffectiveGainDb(meta, ReplayGainMode.TRACK, isSequentialAlbumContext = false)
        assertTrue("Expected anti-clipping peak cap <= 2.45 dB, got $peakLimited", peakLimited <= 2.45f && peakLimited > 2.0f)
    }

    @Test
    fun ebuR128Analyzer_distinguishesQuietVintageVsLoudModernPcmSignals() {
        val sr = 44_100
        val ch = 2
        val frames = sr * 2 // 2 seconds -> multiple 400 ms R128 gated blocks
        fun synthSine(amplitudeDb: Double): FloatArray {
            val amp = 10.0.pow(amplitudeDb / 20.0).toFloat()
            val pcm = FloatArray(frames * ch)
            for (f in 0 until frames) {
                val sample = (amp * sin(2.0 * PI * 997.0 * f / sr.toDouble())).toFloat()
                pcm[f * 2] = sample
                pcm[f * 2 + 1] = sample
            }
            return pcm
        }

        val (vintageLufs, vintagePeak) = EbuR128Analyzer.measurePcmLoudnessLufs(synthSine(-22.0), sr, ch)
        val (loudLufs, loudPeak) = EbuR128Analyzer.measurePcmLoudnessLufs(synthSine(-6.0), sr, ch)

        assertEquals(16.0f, loudLufs - vintageLufs, 0.5f)
        assertEquals(0.501f, loudPeak, 0.015f)
        assertEquals(0.079f, vintagePeak, 0.01f)
    }

    @Test
    fun directAudioTagReader_extractsReplayGainFromFlacVorbisAndId3Txxx() {
        // 1) FLAC Vorbis Comment con REPLAYGAIN_TRACK_GAIN / PEAK / ALBUM
        val vorbisBaos = ByteArrayOutputStream()
        val vendor = "Izem".toByteArray(Charsets.UTF_8)
        fun writeLe32(out: ByteArrayOutputStream, v: Int) {
            out.write(v and 0xFF)
            out.write((v ushr 8) and 0xFF)
            out.write((v ushr 16) and 0xFF)
            out.write((v ushr 24) and 0xFF)
        }
        writeLe32(vorbisBaos, vendor.size)
        vorbisBaos.write(vendor)
        val commentsList = listOf(
            "TITLE=Thriller",
            "ARTIST=Michael Jackson",
            "REPLAYGAIN_TRACK_GAIN=+2.45 dB",
            "REPLAYGAIN_TRACK_PEAK=0.612500",
            "REPLAYGAIN_ALBUM_GAIN=+1.10 dB",
            "REPLAYGAIN_ALBUM_PEAK=0.891000"
        )
        writeLe32(vorbisBaos, commentsList.size)
        commentsList.forEach { entry ->
            val b = entry.toByteArray(Charsets.UTF_8)
            writeLe32(vorbisBaos, b.size)
            vorbisBaos.write(b)
        }
        val vorbisPayload = vorbisBaos.toByteArray()

        val flacBaos = ByteArrayOutputStream()
        flacBaos.write("fLaC".toByteArray(Charsets.ISO_8859_1))
        // Header block type=4, isLast=true (0x84)
        flacBaos.write(0x84)
        flacBaos.write((vorbisPayload.size ushr 16) and 0xFF)
        flacBaos.write((vorbisPayload.size ushr 8) and 0xFF)
        flacBaos.write(vorbisPayload.size and 0xFF)
        flacBaos.write(vorbisPayload)

        val flacTags = DirectAudioTagReader.readFromStream(ByteArrayInputStream(flacBaos.toByteArray()), "flac", 1024L)
        assertNotNull(flacTags)
        assertEquals(2.45f, flacTags!!.replayGainTrackDb!!, 0.01f)
        assertEquals(0.6125f, flacTags.replayGainTrackPeak!!, 0.001f)
        assertEquals(1.10f, flacTags.replayGainAlbumDb!!, 0.01f)
        assertEquals(0.891f, flacTags.replayGainAlbumPeak!!, 0.001f)

        // 2) MP3 ID3v2.3 TXXX REPLAYGAIN_TRACK_GAIN
        fun buildId3TextFrame(id: String, body: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(id.toByteArray(Charsets.ISO_8859_1))
            val sz = body.size
            out.write((sz ushr 24) and 0xFF)
            out.write((sz ushr 16) and 0xFF)
            out.write((sz ushr 8) and 0xFF)
            out.write(sz and 0xFF)
            out.write(0); out.write(0)
            out.write(body)
            return out.toByteArray()
        }
        val txxxPayload = ByteArrayOutputStream().apply {
            write(0) // ISO-8859-1
            write("REPLAYGAIN_TRACK_GAIN".toByteArray(Charsets.ISO_8859_1))
            write(0)
            write("-7.85 dB".toByteArray(Charsets.ISO_8859_1))
        }.toByteArray()
        val f1 = buildId3TextFrame("TXXX", txxxPayload)
        val mp3Baos = ByteArrayOutputStream().apply {
            write("ID3".toByteArray(Charsets.ISO_8859_1))
            write(3); write(0); write(0) // v2.3.0
            val sz = f1.size
            write((sz ushr 21) and 0x7F)
            write((sz ushr 14) and 0x7F)
            write((sz ushr 7) and 0x7F)
            write(sz and 0x7F)
            write(f1)
        }.toByteArray()

        val mp3Tags = DirectAudioTagReader.readFromStream(ByteArrayInputStream(mp3Baos), "mp3", 4096L)
        assertNotNull(mp3Tags)
        assertEquals(-7.85f, mp3Tags!!.replayGainTrackDb!!, 0.01f)
    }

    @Test
    fun sleepTimerAnalogFadeAndAlbumEnd_taperSmoothlyAndDetectAlbumBoundary() {
        assertEquals(1.0f, computeAnalogFadeGain(0f), 0.001f)
        val midGain = computeAnalogFadeGain(0.5f)
        assertEquals(0.25f, midGain, 0.01f)
        assertEquals(0.0f, computeAnalogFadeGain(1.0f), 0.001f)
        assertTrue(computeAnalogFadeGain(0.25f) > midGain && midGain > computeAnalogFadeGain(0.75f))

        val queue = listOf(
            sampleTrack("u1", "Wanna Be Startin'", "Thriller"),
            sampleTrack("u2", "Baby Be Mine", "Thriller"),
            sampleTrack("u3", "The Girl Is Mine", "Thriller"),
            sampleTrack("u4", "Leave Me Alone", "Bad")
        )
        assertEquals(2, countRemainingTracksInAlbum(queue, 0))
        assertFalse(isLastTrackOfCurrentAlbum(queue, 0))
        assertEquals(0, countRemainingTracksInAlbum(queue, 2))
        assertTrue(isLastTrackOfCurrentAlbum(queue, 2))
    }

    @Test
    fun queueMutator_playNextAddMoveRemovePreserveCurrentTrackAndManualPriority() {
        val t0 = sampleTrack("u0", "Now Playing", "Thriller")
        val t1 = sampleTrack("u1", "Context 1", "Thriller")
        val t2 = sampleTrack("u2", "Context 2", "Thriller")
        val t3 = sampleTrack("u3", "Injected Next", "Bad")
        val t4 = sampleTrack("u4", "Injected Later", "Bad")

        // Base queue: [t0 (active=0), t1, t2]
        val r1 = IzemQueueMutator.playNext(listOf(t0, t1, t2), currentIndex = 0, manualUpNextCount = 0, track = t3)
        assertEquals(listOf("u0", "u3", "u1", "u2"), r1.queue.map { it.uri })
        assertEquals(0, r1.currentIndex)
        assertEquals(1, r1.manualUpNextCount)

        // Add to manual queue end (plays after t3, before Context t1/t2)
        val r2 = IzemQueueMutator.addToQueueEnd(r1.queue, r1.currentIndex, r1.manualUpNextCount, track = t4)
        assertEquals(listOf("u0", "u3", "u4", "u1", "u2"), r2.queue.map { it.uri })
        assertEquals(2, r2.manualUpNextCount)

        // Move upcoming idx 2 ("u1") to idx 0 (top of manual priority)
        val r3 = IzemQueueMutator.moveUpcoming(r2.queue, r2.currentIndex, r2.manualUpNextCount, fromUpcomingIdx = 2, toUpcomingIdx = 0)
        assertEquals(listOf("u0", "u1", "u3", "u4", "u2"), r3.queue.map { it.uri })
        assertEquals(3, r3.manualUpNextCount)

        // Remove upcoming idx 1 ("u3")
        val r4 = IzemQueueMutator.removeUpcoming(r3.queue, r3.currentIndex, r3.manualUpNextCount, upcomingIdx = 1)
        assertEquals(listOf("u0", "u1", "u4", "u2"), r4.queue.map { it.uri })
        assertEquals(2, r4.manualUpNextCount)

        // Clear manual block leaves only context ("u2") after "u0"
        val r5 = IzemQueueMutator.clearManualUpNext(r4.queue, r4.currentIndex, r4.manualUpNextCount)
        assertEquals(listOf("u0", "u2"), r5.queue.map { it.uri })
        assertEquals(0, r5.manualUpNextCount)
    }

    @Test
    fun cozyLightingMath_flickerLampDimAndTonearmStayBoundedAndSmooth() {
        val samples = (0..100).map { step -> computeCandleFlickerFactor(step * 0.1f) }
        assertTrue(samples.all { it in 0.84f..1.14f })
        assertTrue((samples.maxOrNull()!! - samples.minOrNull()!!) > 0.05f)
        assertTrue(computeCandleFlickerFactor(Float.NaN) in 0.84f..1.14f)

        assertEquals(0f, computeWarmLampDimFactor(false, 0.8f, 0.5f), 1e-4f)
        assertEquals(0.25f, computeWarmLampDimFactor(true, 0.1f, 0f), 1e-4f)
        assertEquals(1.0f, computeWarmLampDimFactor(true, 1.5f, 0f), 1e-4f)
        assertEquals(0.15f, computeWarmLampDimFactor(true, 1.0f, 1.0f), 1e-4f)

        assertEquals(-5.5f, computeTonearmAngleDeg(isPlaying = false, trackProgress = 0.5f), 1e-4f)
        assertEquals(0.0f, computeTonearmAngleDeg(isPlaying = true, trackProgress = -0.2f), 1e-4f)
        assertEquals(2.25f, computeTonearmAngleDeg(isPlaying = true, trackProgress = 0.5f), 1e-4f)
        assertEquals(4.5f, computeTonearmAngleDeg(isPlaying = true, trackProgress = 1.4f), 1e-4f)
    }

    @Test
    fun cozyAmbienceSynth_generatesSilenceWhenOff_andBoundedNonClippingPcmWhenOn() {
        val state = CozySynthState()
        val buf = ShortArray(1024)

        synthesizeCozyFramePcm16(buf, rainGain = 0f, crackleGain = 0f, state = state)
        assertTrue(buf.all { it.toInt() == 0 })

        synthesizeCozyFramePcm16(buf, rainGain = 0.7f, crackleGain = 0f, state = state)
        val rainMaxAbs = buf.maxOf { kotlin.math.abs(it.toInt()) }
        assertTrue("Expected audible rain PCM, got maxAbs=$rainMaxAbs", rainMaxAbs in 10..32767)

        var combinedMaxAbs = 0
        repeat(8) {
            synthesizeCozyFramePcm16(buf, rainGain = 0.85f, crackleGain = 0.85f, state = state)
            val frameMax = buf.maxOf { kotlin.math.abs(it.toInt()) }
            if (frameMax > combinedMaxAbs) combinedMaxAbs = frameMax
        }
        assertTrue("Expected non-clipping rain+crackle PCM, got $combinedMaxAbs", combinedMaxAbs in 10..32767)
    }

    @Test
    fun analogRoomConstants_candleAndTonearmPivotLieInsideBaseFrame() {
        assertTrue(ANALOG_CANDLE_FLAME_X in 0.15f..0.30f)
        assertTrue(ANALOG_CANDLE_FLAME_Y in 0.45f..0.60f)
        assertEquals(1.0f, ANALOG_TONEARM_PIVOT_X, 1e-4f)
        assertTrue(ANALOG_TONEARM_PIVOT_Y in 0.55f..0.70f)
    }

    @Test
    fun animatedCoverMath_respectsReduceMotion_andQuadHitTestAndVinylSidesWork() {
        val staticOff = computeAnimatedCoverTransform(1.0f, 1.0f, AnimatedCoverStyle.OFF, reduceMotion = false)
        assertEquals(1f, staticOff.scale, 1e-4f)
        assertEquals(0f, staticOff.rotationXDeg, 1e-4f)
        assertEquals(-1f, staticOff.sheenProgress, 1e-4f)

        val staticReduced = computeAnimatedCoverTransform(1.0f, 1.0f, AnimatedCoverStyle.HOLOGRAPHIC_FOIL, reduceMotion = true)
        assertEquals(1f, staticReduced.scale, 1e-4f)
        assertEquals(0f, staticReduced.auraAlpha, 1e-4f)

        val breath = computeAnimatedCoverTransform(2.0f, 1.0f, AnimatedCoverStyle.LIVING_BREATH, reduceMotion = false)
        assertTrue(breath.scale in 1.01f..1.06f)
        assertEquals(0f, breath.rotationYDeg, 1e-4f)
        assertEquals(-1f, breath.sheenProgress, 1e-4f)

        val foil = computeAnimatedCoverTransform(0.9f, 1.0f, AnimatedCoverStyle.HOLOGRAPHIC_FOIL, reduceMotion = false)
        assertTrue(foil.sheenProgress in 0f..1f)
        assertTrue(foil.auraAlpha > 0.1f)

        val quad = floatArrayOf(100f, 100f, 300f, 105f, 310f, 300f, 95f, 295f)
        assertTrue(isPointInsideQuad(200f, 200f, quad))
        assertFalse(isPointInsideQuad(20f, 20f, quad))
        assertFalse(isPointInsideQuad(200f, 200f, floatArrayOf(0f, 0f)))

        assertEquals("Cara A · Surco 01", resolveVinylSideLabel(0, 9, discNumber = 1))
        assertEquals("Cara A · Surco 05", resolveVinylSideLabel(4, 9, discNumber = 1))
        assertEquals("Cara B · Surco 06", resolveVinylSideLabel(5, 9, discNumber = 1))
        assertEquals("Disco 2 · Cara B · Surco 08", resolveVinylSideLabel(7, 8, discNumber = 2))
    }

    @Test
    fun audioProfilesEngine_classifiesOutputRoutes_andRoundTripsCustomProfiles() {
        // Altavoz integrado solo
        assertEquals(AudioOutputRoute.SPEAKER, classifyOutputDeviceTypes(intArrayOf(2)))
        // BT A2DP coexistiendo con altavoz interno
        assertEquals(AudioOutputRoute.BLUETOOTH, classifyOutputDeviceTypes(intArrayOf(2, 8)))
        // Auriculares cable o USB-DAC tienen prioridad sobre BT y altavoz
        assertEquals(AudioOutputRoute.WIRED_HEADSET, classifyOutputDeviceTypes(intArrayOf(2, 8, 22)))

        val custom = listOf(
            IzemSoundProfile(
                id = "custom_1",
                name = "Sony | Studio",
                subtitle = "Ajuste personal",
                eqEnabled = true,
                eqPresetName = "Sony",
                eqBandsDb = listOf(15f, 2.5f, -0.5f, 1.0f, -18f),
                vinylWarmth = true,
                replayGainMode = ReplayGainMode.ALBUM,
                crossfadeSec = 3,
                recommendsWarmLamp = true,
                isCustom = true
            )
        )
        val encoded = serializeCustomProfiles(custom)
        val decoded = deserializeCustomProfiles(encoded)
        assertEquals(1, decoded.size)
        val p = decoded.first()
        assertEquals("custom_1", p.id)
        assertEquals("Sony | Studio", p.name)
        assertEquals(12f, p.eqBandsDb[0], 1e-4f)
        assertEquals(-12f, p.eqBandsDb[4], 1e-4f)
        assertEquals(ReplayGainMode.ALBUM, p.replayGainMode)
        assertEquals(3, p.crossfadeSec)
        assertTrue(p.recommendsWarmLamp)
        assertTrue(p.isCustom)
    }

    @Test
    fun wrappedAnalytics2_computesStreaksDaypartsDecadeLosslessAndPersona() {
        val (longest, latest) = computeListeningStreaks(listOf(10L, 11L, 12L, 15L, 16L))
        assertEquals(3, longest)
        assertEquals(2, latest)

        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getDefault())
        cal.set(2026, java.util.Calendar.DECEMBER, 10, 23, 30, 0)
        val nightTs1 = cal.timeInMillis
        cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
        val nightTs2 = cal.timeInMillis

        val catalog = listOf(
            sampleTrack("u1", "Billie Jean", "Thriller"),
            sampleTrack("u2", "Baby Be Mine", "Thriller").copy(format = "MP3")
        )
        val events = listOf(
            PlaybackHistoryEvent(
                trackUri = "u1", title = "Billie Jean", artist = "Michael Jackson",
                album = "Thriller", year = "1982", durationMs = 294_000L,
                listenedMs = 60 * 60_000L, timestampMs = nightTs1, countsAsPlay = true
            ),
            PlaybackHistoryEvent(
                trackUri = "u2", title = "Baby Be Mine", artist = "Michael Jackson",
                album = "Thriller", year = "1982", durationMs = 260_000L,
                listenedMs = 20 * 60_000L, timestampMs = nightTs2, countsAsPlay = true
            )
        )
        val ov = WrappedSessionTracker.computeOverviewFromEvents(
            events = events,
            period = WrappedPeriod.ALL_TIME,
            earliestRecordedMs = nightTs1,
            nowMs = nightTs2 + 1000L,
            catalog = catalog
        )
        assertEquals(80L, ov.totalMinutes)
        assertEquals(3, ov.equivalentVinylSides)
        assertEquals(2, ov.longestStreakDays)
        assertEquals(100, ov.topArtistSharePercent)
        assertEquals("1980s", ov.dominantDecade)
        assertEquals(75, ov.losslessSharePercent)
        assertEquals("FLAC", ov.dominantFormat)
        assertEquals("Madrugada", ov.daypartBreakdown.dominantPhaseLabel)
        assertEquals("NOCTURNE", ov.audioPersona.code)
    }

    @Test
    fun userProfileAndBackupV2_roundTripsProfileAndPlaylistDescriptionsWithoutLeakingSecrets() {
        assertEquals("@nahil", normalizeUserHandle("nahil"))
        assertEquals("@miestudio", normalizeUserHandle("@@mi estudio!"))
        assertEquals("", normalizeUserHandle("   "))

        val fakeStudioPrefs = InMemorySharedPreferences(
            mapOf("groq_api_key" to "gsk_secret_999", "warm_lamp_mode" to true)
        )
        val profile = IzemUserProfile(
            displayName = "Nahil Hi-Fi",
            handle = "nahil",
            bio = "Vinilos y lluvia",
            avatarPath = "/data/avatar.jpg",
            signatureQuote = "Sonido real",
            createdAtMs = 1_700_000_000_000L
        )
        val json = IzemBackupManager.exportToJsonString(
            tracks = emptyList(),
            historyEvents = emptyList(),
            playlistNames = listOf("Noche de Vinilo"),
            playlistSongsMap = mapOf("Noche de Vinilo" to "Billie Jean|Baby Be Mine"),
            playlistCoversMap = mapOf("Noche de Vinilo" to "/data/pl.jpg"),
            studioPrefs = fakeStudioPrefs,
            dspPrefs = null,
            selection = BackupCategorySelection(
                includeTracksMetadata = false,
                includePlaybackHistory = false,
                includePlaylistsAndFavorites = true,
                includeSettingsAndDsp = true,
                includeUserProfile = true
            ),
            playlistDescriptionsMap = mapOf("Noche de Vinilo" to "Sesión cálida con lámpara encendida"),
            playlistTagsMap = mapOf("Noche de Vinilo" to "Noche, Vinilo, FLAC"),
            userProfile = profile
        )
        assertFalse(json.contains("groq_api_key"))
        assertFalse(json.contains("gsk_secret_999"))

        val parsed = IzemBackupManager.validateBackupJson(json)
        assertTrue(parsed is BackupValidationResult.Valid)
        val s = (parsed as BackupValidationResult.Valid).summary
        assertEquals("Sesión cálida con lámpara encendida", s.playlistDescriptionsMap["Noche de Vinilo"])
        assertEquals("Noche, Vinilo, FLAC", s.playlistTagsMap["Noche de Vinilo"])
        assertNotNull(s.userProfile)
        assertEquals("@nahil", s.userProfile?.handle)
        assertEquals("Nahil Hi-Fi", s.userProfile?.displayName)
        assertEquals("Sonido real", s.userProfile?.signatureQuote)
    }

    @Test
    fun aiPlaylistDirector_respectsLosslessDecadeConstraintsAndEnergyArcs() {
        val catalog = listOf(
            sampleTrack("u1", "Rain Night Slow", "Quiet").copy(artist = "Artist A", genre = "Ambient", year = "1984", format = "FLAC"),
            sampleTrack("u2", "Dance Party Fire", "Upbeat").copy(artist = "Artist B", genre = "Dance", year = "1986", format = "FLAC"),
            sampleTrack("u3", "Modern Compressed", "Now").copy(artist = "Artist C", genre = "Pop", year = "2024", format = "MP3", isFavorite = true),
            sampleTrack("u4", "Velvet Ballad", "Soft").copy(artist = "Artist D", genre = "Jazz", year = "1982", format = "ALAC")
        )
        val draft = MoodPlaylistGenerator.buildLocalCuratedDraft(
            mood = IzemPlaylistMood.NIGHT_CHILL,
            customPrompt = "lluvia en los 80",
            constraints = AiPlaylistConstraints(
                targetTrackCount = 10,
                onlyLossless = true,
                decadeFilter = "1980s",
                energyArc = PlaylistEnergyArc.IN_CRESCENDO
            ),
            catalog = catalog
        )
        assertEquals(3, draft.items.size)
        assertTrue(draft.items.none { it.track.format == "MP3" })
        assertTrue(draft.suggestedTags.contains("Hi-Fi"))
        assertTrue(draft.suggestedTags.contains("1980s"))

        val ascending = MoodPlaylistGenerator.applyEnergyArcOrdering(
            draft.items.map { it.track }, PlaylistEnergyArc.IN_CRESCENDO, IzemPlaylistMood.NIGHT_CHILL
        )
        val descending = MoodPlaylistGenerator.applyEnergyArcOrdering(
            draft.items.map { it.track }, PlaylistEnergyArc.NIGHT_LANDING, IzemPlaylistMood.NIGHT_CHILL
        )
        assertEquals("Dance Party Fire", ascending.last().title)
        assertEquals("Dance Party Fire", descending.first().title)
    }

    @Test
    fun screenshotStudioHelpers_togglesBoundedLyricLinesAndExtractsCleanQuotes() {
        var sel = emptyList<Int>()
        sel = toggleLyricLineSelection(sel, 5, maxLines = 4)
        sel = toggleLyricLineSelection(sel, 1, maxLines = 4)
        sel = toggleLyricLineSelection(sel, 3, maxLines = 4)
        sel = toggleLyricLineSelection(sel, 2, maxLines = 4)
        assertEquals(listOf(1, 2, 3, 5), sel)

        // Al añadir un 5º verso con maxLines = 4, descarta el primero (índice 1) y mantiene orden
        sel = toggleLyricLineSelection(sel, 6, maxLines = 4)
        assertEquals(listOf(2, 3, 5, 6), sel)

        // Deselecciona correctamente
        sel = toggleLyricLineSelection(sel, 3, maxLines = 4)
        assertEquals(listOf(2, 5, 6), sel)

        val lines = listOf("L0", "L1", "L2", "L3", "L4", "L5", "L6")
        assertEquals(listOf("L2", "L5", "L6"), extractCleanQuoteLines(lines, sel, ""))
        assertEquals(listOf("Cita propia 1", "Cita propia 2"), extractCleanQuoteLines(lines, sel, "  Cita propia 1\nCita propia 2  "))
    }

    @Test
    fun customHexColorParserAndHsvRoundTrip() {
        assertEquals(0xFFFFFFFFL, parseHexColorArgb("#FFFFFF"))
        assertEquals(0xFF38BDF8L, parseHexColorArgb("38bdf8"))
        assertEquals(0xFFFF3B30L, parseHexColorArgb("#80FF3B30"))
        assertEquals(0xFFFF0000L, parseHexColorArgb("#F00"))
        assertNull(parseHexColorArgb("#ZZZZZZ"))
        assertNull(parseHexColorArgb("12345"))
        assertEquals("#FFFFFF", formatHexColor(0xFFFFFFFFL))

        val orig = 0xFF38BDF8L
        val (h, s, v) = argbToHsv(orig)
        val roundTrip = hsvToRgbArgb(h, s, v)
        assertEquals(formatHexColor(orig), formatHexColor(roundTrip))
    }

    @Test
    fun onlineMetadataEnricherParsesItunesJson() {
        val sampleJson = """
            {
              "resultCount": 1,
              "results": [
                {
                  "trackName": "Billie Jean",
                  "artistName": "Michael Jackson",
                  "collectionName": "Thriller",
                  "releaseDate": "1982-11-30T08:00:00Z",
                  "trackNumber": 6,
                  "discNumber": 1,
                  "primaryGenreName": "Pop",
                  "artworkUrl100": "https://is1-ssl.mzstatic.com/image/thumb/100x100bb.jpg"
                }
              ]
            }
        """.trimIndent()
        val parsed = OnlineMetadataEnricher.parseItunesSearchResponse(sampleJson)
        assertEquals(1, parsed.size)
        val c = parsed.first()
        assertEquals("Billie Jean", c.title)
        assertEquals("Michael Jackson", c.artist)
        assertEquals("Thriller", c.album)
        assertEquals("1982", c.year)
        assertEquals(6, c.trackNumber)
        assertEquals(1, c.discNumber)
        assertEquals("Pop", c.genre)
        assertEquals("https://is1-ssl.mzstatic.com/image/thumb/600x600bb.jpg", c.artworkUrl600)
    }

    @Test
    fun albumLinerNotesAlwaysPrefersEmbeddedOverOnline() {
        val embeddedWins = AlbumLinerNotesRepository.resolveLinerNotesPriority(
            embeddedNotes = "Grabado en Westlake Recording Studios en 1982 por Bruce Swedien.",
            onlineSummary = "Resumen de Wikipedia que no debe sobreescribir las notas incrustadas.",
            onlineCopyright = "℗ 1982 MJJ Productions Inc."
        )
        assertEquals(LinerNotesSource.EMBEDDED, embeddedWins.source)
        assertTrue(embeddedWins.text.contains("Westlake"))

        val wikiFallback = AlbumLinerNotesRepository.resolveLinerNotesPriority(
            embeddedNotes = "",
            onlineSummary = "Thriller es el sexto álbum de estudio del cantante estadounidense Michael Jackson.",
            onlineCopyright = "℗ 1982 MJJ Productions Inc."
        )
        assertEquals(LinerNotesSource.ONLINE_WIKIPEDIA, wikiFallback.source)
        assertTrue(wikiFallback.text.contains("Michael Jackson"))

        val extract = AlbumLinerNotesRepository.parseWikipediaExtract(
            """{"type":"standard","extract":"Thriller es un álbum histórico lanzado en 1982."}"""
        )
        assertEquals("Thriller es un álbum histórico lanzado en 1982.", extract)
        assertNull(AlbumLinerNotesRepository.parseWikipediaExtract("""{"type":"disambiguation","extract":"Thriller puede referirse a..."}"""))
    }

    @Test
    fun publicAiPlaylistResponseParserExtractsValidIndices() {
        val wrapped = """
            ```json
            {"name":"Noche de Vinilo","description":"Suave","tags":"chill","indices":[2, 0, 2, 99, -1, 4]}
            ```
        """.trimIndent()
        assertEquals(listOf(2, 0, 4), MoodPlaylistGenerator.extractTrackIndicesFromAiJson(wrapped, 10))
        assertEquals(emptyList<Int>(), MoodPlaylistGenerator.extractTrackIndicesFromAiJson("sin numeros", 10))
    }

    @Test
    fun localeResolver_defaultsToEnglish_andRespectsAll15LanguagesAndSystem() {
        assertEquals("en", resolveEffectiveLanguageTag("en", "es-ES"))
        assertEquals("es", resolveEffectiveLanguageTag("es", "en-US"))
        assertEquals("es", resolveEffectiveLanguageTag("system", "es-MX"))
        assertEquals("fr", resolveEffectiveLanguageTag("system", "fr-FR"))
        assertEquals("de", resolveEffectiveLanguageTag("system", "de-DE"))
        assertEquals("pt", resolveEffectiveLanguageTag("system", "pt-BR"))
        assertEquals("it", resolveEffectiveLanguageTag("system", "it-IT"))
        assertEquals("nl", resolveEffectiveLanguageTag("nl", "en-US"))
        assertEquals("pl", resolveEffectiveLanguageTag("pl", "en-US"))
        assertEquals("ja", resolveEffectiveLanguageTag("system", "ja-JP"))
        assertEquals("ko", resolveEffectiveLanguageTag("system", "ko-KR"))
        assertEquals("zh-CN", resolveEffectiveLanguageTag("system", "zh-Hans-CN"))
        assertEquals("ar", resolveEffectiveLanguageTag("system", "ar-SA"))
        assertEquals("ru", resolveEffectiveLanguageTag("system", "ru-RU"))
        assertEquals("tr", resolveEffectiveLanguageTag("system", "tr-TR"))
        assertEquals("id", resolveEffectiveLanguageTag("system", "in-ID"))
        assertEquals("en", resolveEffectiveLanguageTag("system", "xx-ZZ"))
        assertEquals("en", resolveEffectiveLanguageTag(null, null))
    }

    @Test
    fun rediscoverEngine_picksForgottenGems_andResolvesSwipeGestures() {
        val now = 100L * 86_400_000L
        val tRecent = sampleTrack("file:///recent.flac", "Recent Hit", "Thriller")
        val tOld = sampleTrack("file:///old.flac", "Old Gem", "Thriller")
        val tNever = sampleTrack("file:///never.flac", "Never Played", "Off The Wall")
        val events = listOf(
            PlaybackHistoryEvent(trackUri = tRecent.uri, title = tRecent.title, artist = tRecent.artist, album = tRecent.album, year = "1982", durationMs = 240_000L, timestampMs = now - 86_400_000L, listenedMs = 180_000L, countsAsPlay = true),
            PlaybackHistoryEvent(trackUri = tOld.uri, title = tOld.title, artist = tOld.artist, album = tOld.album, year = "1982", durationMs = 240_000L, timestampMs = now - 25L * 86_400_000L, listenedMs = 180_000L, countsAsPlay = true)
        )
        val picks = RediscoverEngine.buildRediscoverPicks(listOf(tRecent, tOld, tNever), events, now, minAgeDays = 7, limit = 10)
        assertEquals(listOf(tNever.uri, tOld.uri), picks.map { it.uri })

        val timeline = RediscoverEngine.buildRecentHistoryTimeline(listOf(tRecent, tOld, tNever), events, limit = 10)
        assertEquals(tRecent.uri, timeline.first().track.uri)
        assertEquals("Yesterday", RediscoverEngine.formatRelativeDayLabel(now - 86_400_000L, now, isSpanish = false))
        assertEquals("Ayer", RediscoverEngine.formatRelativeDayLabel(now - 86_400_000L, now, isSpanish = true))

        assertEquals(1, RediscoverEngine.resolveCoverSwipeAction(-140f, 90f))
        assertEquals(-1, RediscoverEngine.resolveCoverSwipeAction(140f, 90f))
        assertEquals(0, RediscoverEngine.resolveCoverSwipeAction(30f, 90f))
    }

    @Test
    fun djSymmetricBeatMatch_rampsBothDecksWithin12PercentAndRecoversToOne() {
        val (outStart, inStart) = com.example.miplayerv13.audio.DjMixCurve.computeSymmetricBeatMatchRates(120f, 110f, 0f)
        assertEquals(1.0f, outStart, 0.01f)
        assertEquals(120f / 110f, inStart, 0.01f)

        val (outMid, inMid) = com.example.miplayerv13.audio.DjMixCurve.computeSymmetricBeatMatchRates(120f, 110f, 0.55f)
        assertEquals(outMid * 120f, inMid * 110f, 1.0f)

        val (_, inEnd) = com.example.miplayerv13.audio.DjMixCurve.computeSymmetricBeatMatchRates(120f, 110f, 1.0f)
        assertEquals(1.0f, inEnd, 0.01f)

        val (outFar, inFar) = com.example.miplayerv13.audio.DjMixCurve.computeSymmetricBeatMatchRates(120f, 80f, 0.5f)
        assertEquals(1.0f, outFar, 0.001f)
        assertEquals(1.0f, inFar, 0.001f)
    }

    @Test
    fun deduplicator_neverDeletesFlacVsMp3AcrossSchemes() {
        val flac = sampleTrack("content://com.android.providers.downloads/billie", "Billie Jean", "Thriller").copy(
            format = "FLAC",
            durationMs = 294_000L,
            fileSizeBytes = 38_000_000L
        )
        val mp3 = sampleTrack("content://media/external/audio/media/42", "Billie Jean", "Thriller").copy(
            format = "MP3",
            durationMs = 294_000L,
            fileSizeBytes = 7_000_000L
        )
        assertFalse(CatalogDeduplicator.isLikelySameFileDuplicate(flac, mp3))
    }

    @Test
    fun lockScreenOverlayGuard_requiresAllConditions() {
        assertTrue(shouldShowLockScreenOverlay(enabled = true, hasOverlayPermission = true, isKeyguardLocked = true, isPlaying = true))
        assertFalse(shouldShowLockScreenOverlay(enabled = false, hasOverlayPermission = true, isKeyguardLocked = true, isPlaying = true))
        assertFalse(shouldShowLockScreenOverlay(enabled = true, hasOverlayPermission = false, isKeyguardLocked = true, isPlaying = true))
        assertFalse(shouldShowLockScreenOverlay(enabled = true, hasOverlayPermission = true, isKeyguardLocked = false, isPlaying = true))
        assertFalse(shouldShowLockScreenOverlay(enabled = true, hasOverlayPermission = true, isKeyguardLocked = true, isPlaying = false))
    }

    @Test
    fun bitChordBackupImportMapsPlaylistsFavoritesHistoryAndStripsSecrets() {
        val bitChordJson = """
            {
              "app": "BitChord",
              "schemaVersion": 1,
              "exportedAtMs": 1735000000000,
              "tracks": [
                {
                  "path": "content://media/external/audio/media/10",
                  "title": "Billie Jean",
                  "artistName": "Michael Jackson",
                  "albumName": "Thriller",
                  "releaseYear": "1982",
                  "duration": 294000,
                  "plays": 12,
                  "codec": "FLAC"
                },
                {
                  "path": "content://media/external/audio/media/11",
                  "title": "Beat It",
                  "artistName": "Michael Jackson",
                  "albumName": "Thriller",
                  "duration": 258000,
                  "liked": true
                }
              ],
              "favorites": ["Billie Jean"],
              "playlists": [
                {
                  "name": "Noche Hi-Fi",
                  "description": "Favoritas para escuchar con cascos",
                  "tracks": [
                    "Billie Jean",
                    { "title": "Beat It", "path": "content://media/external/audio/media/11" }
                  ]
                }
              ],
              "listeningHistory": [
                {
                  "path": "content://media/external/audio/media/10",
                  "trackTitle": "Billie Jean",
                  "artistName": "Michael Jackson",
                  "albumName": "Thriller",
                  "duration": 294000,
                  "playTimeMs": 280000,
                  "playedAt": 1734999900000,
                  "completed": true
                }
              ],
              "settings": {
                "automix": true,
                "crossfadeSeconds": 6,
                "gapless": true,
                "replayGain": true,
                "eqEnabled": true,
                "lockScreenOverlay": true,
                "groq_api_key": "gsk_must_be_stripped",
                "auth_token": "tok_must_be_stripped"
              }
            }
        """.trimIndent()

        val res = IzemBackupManager.validateBackupJson(bitChordJson)
        assertTrue("Expected Valid BitChord backup, got $res", res is BackupValidationResult.Valid)
        val summary = (res as BackupValidationResult.Valid).summary

        assertEquals("BitChord", summary.sourceApp)
        assertEquals(2, summary.tracks.size)
        assertTrue("Billie Jean should be marked favorite from favorites list", summary.tracks[0].isFavorite)
        assertTrue("Beat It should be marked favorite from liked flag", summary.tracks[1].isFavorite)
        assertEquals("FLAC", summary.tracks[0].format)
        assertEquals(12, summary.tracks[0].playCount)

        assertTrue(summary.playlistNames.contains("Noche Hi-Fi"))
        assertTrue(summary.playlistNames.contains("Favoritos Izem"))
        assertEquals("Billie Jean|Beat It", summary.playlistSongsMap["Noche Hi-Fi"])
        assertEquals("Favoritas para escuchar con cascos", summary.playlistDescriptionsMap["Noche Hi-Fi"])
        assertTrue(summary.playlistSongsMap["Favoritos Izem"].orEmpty().contains("Billie Jean"))

        assertEquals(1, summary.historyEvents.size)
        assertEquals(280_000L, summary.historyEvents[0].listenedMs)
        assertEquals(1734999900000L, summary.historyEvents[0].timestampMs)

        assertEquals(true, summary.dspSettings["dj_automix_enabled"])
        assertEquals(6, summary.dspSettings["crossfade_sec"])
        assertEquals(true, summary.dspSettings["gapless_enabled"])
        assertEquals(true, summary.dspSettings["replaygain_enabled"])
        assertEquals(true, summary.dspSettings["eq_enabled"])
        assertEquals(true, summary.studioSettings["lockscreen_overlay_enabled"])

        assertFalse(summary.studioSettings.containsKey("groq_api_key"))
        assertFalse(summary.studioSettings.containsKey("auth_token"))
        assertFalse(summary.dspSettings.containsKey("groq_api_key"))
        assertFalse(summary.dspSettings.containsKey("auth_token"))
    }

    @Test
    fun bitChordCompatibleExportRoundTripsCleanly() {
        val tracks = listOf(
            sampleTrack("content://media/external/audio/media/99", "Human Nature", "Thriller").copy(
                playCount = 7,
                isFavorite = true,
                durationMs = 246_000L
            )
        )
        val history = listOf(
            PlaybackHistoryEvent(
                trackUri = "content://media/external/audio/media/99",
                title = "Human Nature",
                artist = "Michael Jackson",
                album = "Thriller",
                year = "1982",
                durationMs = 246_000L,
                listenedMs = 240_000L,
                timestampMs = 1735001234000L,
                genre = "Pop",
                countsAsPlay = true
            )
        )
        val studioPrefs = InMemorySharedPreferences(
            mapOf("lockscreen_overlay_enabled" to true, "groq_api_key" to "secret_never_export")
        )
        val dspPrefs = InMemorySharedPreferences(
            mapOf("dj_automix_enabled" to true, "crossfade_sec" to 5, "gapless_enabled" to true)
        )

        val exported = IzemBackupManager.exportToBitChordJsonString(
            tracks = tracks,
            historyEvents = history,
            playlistNames = listOf("Tardes de Vinilo"),
            playlistSongsMap = mapOf("Tardes de Vinilo" to "Human Nature"),
            playlistCoversMap = emptyMap(),
            studioPrefs = studioPrefs,
            dspPrefs = dspPrefs,
            selection = BackupCategorySelection(),
            nowMs = 1735002000000L
        )
        assertFalse(exported.contains("secret_never_export"))
        assertFalse(exported.contains("groq_api_key"))

        val parsed = IzemBackupManager.validateBackupJson(exported)
        assertTrue(parsed is BackupValidationResult.Valid)
        val summary = (parsed as BackupValidationResult.Valid).summary
        assertEquals("BitChord", summary.sourceApp)
        assertEquals(1, summary.tracks.size)
        assertEquals("Human Nature", summary.tracks[0].title)
        assertTrue(summary.tracks[0].isFavorite)
        assertEquals(1, summary.historyEvents.size)
        assertTrue(summary.playlistNames.contains("Tardes de Vinilo"))
        assertTrue(summary.playlistNames.contains("Favoritos Izem"))
        assertEquals(5, summary.dspSettings["crossfade_sec"])
        assertEquals(true, summary.dspSettings["dj_automix_enabled"])
    }

    @Test
    fun landscapeRoomCropCentersEaselAndPlatterInsideViewport() {
        val landscapeCases = listOf(520f to 380f, 640f to 360f)
        for ((w, h) in landscapeCases) {
            val room = computeLandscapeRoomSubjectRect(w, h)
            val easel = computeEaselDestinationQuad(room)
            val platter = computeAnalogPlatterProjection(room)
            val easelTop = minOf(easel[1], easel[3])
            val platterBottom = platter.centerY + platter.diameterPx * platter.scaleY * 0.5f

            assertTrue("Easel top ($easelTop) must stay inside [0..$h]", easelTop >= -1f)
            assertTrue("Platter bottom ($platterBottom) must stay inside [0..$h]", platterBottom <= h + 1f)
            assertTrue("Platter center (${platter.centerX}) should be centered in [0..$w]", platter.centerX in (w * 0.25f)..(w * 0.80f))
        }

        val portrait = computeLandscapeRoomSubjectRect(412f, 915f)
        assertTrue(portrait.width >= 412f - 0.5f)
        assertTrue(portrait.height >= 915f - 0.5f)
    }

    @Test
    fun launchLibraryScanPolicy_skipsRescanWhenRoomHasCachedTracks_rescansWhenEmptyOrForced() {
        assertTrue(shouldTriggerLaunchLibraryScan(cachedTrackCount = 0, forceRescanRequested = false))
        assertFalse(shouldTriggerLaunchLibraryScan(cachedTrackCount = 12, forceRescanRequested = false))
        assertTrue(shouldTriggerLaunchLibraryScan(cachedTrackCount = 12, forceRescanRequested = true))
    }

    @Test
    fun globalSearchRanking_prioritizesExactAndPrefixTitleMatchesOverAlbumOrArtist() {
        val tracks = listOf(
            sampleTrack("u1", "Thriller", "Billie Tribute"),
            sampleTrack("u2", "Song For Billie", "Pop Hits"),
            sampleTrack("u3", "Billie Jean (Live)", "Live"),
            sampleTrack("u4", "Billie", "Single")
        )
        val ranked = rankSearchTracks("billie", tracks, limit = 3)
        assertEquals(3, ranked.size)
        assertEquals(listOf("u4", "u3", "u2"), ranked.map { it.uri })
    }

    @Test
    fun releaseBuildConfigAndProguardRules_enableR8AndKeepCriticalClasses() {
        val gradleFile = listOf(
            File("build.gradle.kts"),
            File("app/build.gradle.kts")
        ).firstOrNull { it.exists() }
        assertNotNull("app/build.gradle.kts should exist", gradleFile)
        val gradleText = gradleFile!!.readText()
        assertTrue(gradleText.contains("isMinifyEnabled = true"))
        assertTrue(gradleText.contains("isShrinkResources = true"))
        assertTrue(gradleText.contains("proguard-rules.pro"))

        val proguardFile = listOf(
            File("proguard-rules.pro"),
            File("app/proguard-rules.pro")
        ).firstOrNull { it.exists() }
        assertNotNull("app/proguard-rules.pro should exist", proguardFile)
        val proguardText = proguardFile!!.readText()
        assertTrue(proguardText.contains("com.example.miplayerv13.database."))
        assertTrue(proguardText.contains("androidx.media3."))
        assertTrue(proguardText.contains("com.example.miplayerv13.widgets."))
        assertTrue(proguardText.contains("AccessibilitySafeComposeHost"))
    }

    @Test
    fun izemLyricClock_zeroDriftOver60SecondsAt60Fps_andLearnsPlaybackRate() {
        val clock = IzemLyricClock(startMs = 0L)
        val dt = 1000.0 / 60.0 // 60 fps
        var now = 0.0
        var lastPoll = -500.0
        var reportedMs = 0L
        var sampledAt = 0.0
        var displayed = 0L

        // 60 seconds at 1.0x with 500ms polls
        for (frame in 0 until 3600) {
            now = frame * dt
            if (now - lastPoll >= 500.0) {
                lastPoll = now
                reportedMs = now.toLong()
                sampledAt = now
            }
            displayed = clock.frame(now, reportedMs, sampledAt, discontinuity = 1L)
        }
        val drift1x = kotlin.math.abs(displayed - now.toLong())
        assertTrue("Expected < 25ms drift over 60s at 60fps, got ${drift1x}ms", drift1x < 25L)

        // Learn 1.25x playback rate smoothly over 5 seconds
        val fastClock = IzemLyricClock(startMs = 0L)
        var fastNow = 0.0
        var fastPoll = -500.0
        var fastRep = 0L
        var fastSample = 0.0
        for (frame in 0 until 300) {
            fastNow = frame * dt
            if (fastNow - fastPoll >= 500.0) {
                fastPoll = fastNow
                fastRep = (fastNow * 1.25).toLong()
                fastSample = fastNow
            }
            fastClock.frame(fastNow, fastRep, fastSample, discontinuity = 1L)
        }
        assertEquals(1.25, fastClock.learnedRate, 0.08)

        // Single unannounced outlier must be ignored; announced discontinuity jumps cleanly
        val beforeOutlier = fastClock.displayedMs.toLong()
        val afterOutlier = fastClock.frame(fastNow + 16.0, 99_999L, fastNow + 16.0, discontinuity = 1L)
        assertTrue("Single unannounced outlier should be held back", kotlin.math.abs(afterOutlier - beforeOutlier) < 120L)

        val afterSeek = fastClock.frame(fastNow + 32.0, 12_000L, fastNow + 32.0, discontinuity = 2L)
        assertEquals(12_000L, afterSeek)
    }

    @Test
    fun lyricsOffsetPrefKeyForTrack_isolatesOffsetsPerTrack() {
        val k1 = lyricsOffsetPrefKeyForTrack("content://media/external/audio/media/1")
        val k2 = lyricsOffsetPrefKeyForTrack("content://media/external/audio/media/2")
        assertTrue(k1 != k2)
        assertTrue(k1.startsWith("lyrics_offset_track_"))
        assertEquals("lyrics_offset_ms", lyricsOffsetPrefKeyForTrack(null))
        assertEquals("lyrics_offset_ms", lyricsOffsetPrefKeyForTrack("   "))
    }

    @Test
    fun bitChord112RealBackupFile_importsLowercasePrefTypesAndListeningBuckets() {
        val json = """
            {
              "app": "bitchord",
              "version": 1,
              "versionName": "1.12",
              "exportedAt": "2026-12-27T17:00:00Z",
              "settings": {
                "automix": { "type": "bool", "value": "true" },
                "crossfadeSeconds": { "type": "int", "value": "7" },
                "api_key": { "type": "string", "value": "never_import" }
              },
              "listening": [
                {
                  "month": "2026-12",
                  "tracks": [
                    {
                      "id": "yt_abc123",
                      "title": "Billie Jean",
                      "artist": "Michael Jackson",
                      "album": "Thriller",
                      "ms": 588000,
                      "plays": 2
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val res = IzemBackupManager.validateBackupJson(json)
        assertTrue("Expected Valid BitChord-1.12 BackupFile, got $res", res is BackupValidationResult.Valid)
        val summary = (res as BackupValidationResult.Valid).summary
        assertEquals("BitChord", summary.sourceApp)
        assertEquals(true, summary.dspSettings["dj_automix_enabled"])
        assertEquals(7, summary.dspSettings["crossfade_sec"])
        assertFalse(summary.studioSettings.containsKey("api_key"))
        assertFalse(summary.dspSettings.containsKey("api_key"))
        assertEquals(1, summary.historyEvents.size)
        assertEquals("Billie Jean", summary.historyEvents[0].title)
        assertEquals(588_000L, summary.historyEvents[0].listenedMs)
        assertTrue(summary.historyEvents[0].timestampMs > 0L)
    }

    @Test
    fun backingVocalsParser_splitsTrailingParenthesesAndPreservesWordTimings() {
        val wordLine = LyricLine(
            startMs = 1000L,
            endMs = 4000L,
            rawText = "I'm foolishly patient (Foolishly patient)",
            words = listOf(
                LyricWord("I'm", 1000L, 1400L),
                LyricWord("foolishly", 1400L, 2000L),
                LyricWord("patient", 2000L, 2600L),
                LyricWord("(Foolishly", 2700L, 3300L),
                LyricWord("patient)", 3300L, 4000L)
            )
        )
        val midWord = LyricLine(
            startMs = 5000L,
            endMs = 6000L,
            rawText = "Still wait(ing)",
            words = emptyList()
        )
        val preTagged = LyricLine(
            startMs = 7000L,
            endMs = 9000L,
            rawText = "Lead line",
            words = emptyList(),
            backgroundText = "(Chorus echo)"
        )

        val split = splitBackingVocals(listOf(wordLine, midWord, preTagged))
        assertEquals("I'm foolishly patient", split[0].rawText)
        assertEquals("(Foolishly patient)", split[0].backgroundText)
        assertEquals(3, split[0].words.size)

        assertEquals("Still wait(ing)", split[1].rawText)
        assertNull(split[1].backgroundText)

        assertEquals("Lead line", split[2].rawText)
        assertEquals("(Chorus echo)", split[2].backgroundText)
    }

    @Test
    fun lyricsSourcePreference_persistsKeyPerTrackAndParsesSafely() {
        val k1 = lyricsSourcePrefKeyForTrack("content://media/external/audio/media/1")
        val k2 = lyricsSourcePrefKeyForTrack("content://media/external/audio/media/2")
        assertTrue(k1 != k2)
        assertEquals("lyrics_source_default", lyricsSourcePrefKeyForTrack(null))

        assertEquals(IzemLyricsSourcePreference.EMBEDDED, parseLyricsSourcePreference("embedded"))
        assertEquals(IzemLyricsSourcePreference.TTML, parseLyricsSourcePreference("TTML"))
        assertEquals(IzemLyricsSourcePreference.LYRICS_PLUS, parseLyricsSourcePreference("lyricsplus"))
        assertEquals(IzemLyricsSourcePreference.LRCLIB, parseLyricsSourcePreference("lrclib"))
        assertEquals(IzemLyricsSourcePreference.AUTO, parseLyricsSourcePreference("unknown_provider"))
        assertEquals(IzemLyricsSourcePreference.AUTO, parseLyricsSourcePreference(null))
    }

    @Test
    fun lockScreenLyricPair_returnsActiveAndNextSyncedLines() {
        val lines = listOf(
            LyricLine(1000L, 3000L, "First line", emptyList()),
            LyricLine(3000L, 6000L, "Second line", emptyList()),
            LyricLine(6000L, 9000L, "Third line", emptyList())
        )
        val pair = resolveLockScreenLyricPair(lines, positionMs = 3500L, offsetMs = 0L)
        assertEquals("Second line" to "Third line", pair)

        val shifted = resolveLockScreenLyricPair(lines, positionMs = 2800L, offsetMs = 400L)
        assertEquals("Second line" to "Third line", shifted)

        val unsynced = listOf(LyricLine(-1L, -1L, "Plain line", emptyList()))
        assertNull(resolveLockScreenLyricPair(unsynced, positionMs = 1500L))
    }

    @Test
    fun all15LocalizationFiles_containAllNewKeysWithZeroMissing() {
        val resRoot = listOf(
            File("src/main/res"),
            File("app/src/main/res")
        ).firstOrNull { it.exists() }
        assertNotNull("res directory must exist", resRoot)

        val defaultXml = File(resRoot, "values/strings.xml")
        assertTrue(defaultXml.exists())
        val keyRegex = Regex("""<string\s+name="([^"]+)"""")
        val baseKeys = keyRegex.findAll(defaultXml.readText()).map { it.groupValues[1] }.toSet()
        assertTrue("Expected >= 200 keys in default strings.xml", baseKeys.size >= 200)
        assertTrue(baseKeys.contains("profile_edit"))
        assertTrue(baseKeys.contains("lyrics_source_picker_title"))

        val localeDirs = resRoot!!.listFiles { f -> f.isDirectory && f.name.startsWith("values-") }?.toList().orEmpty()
        assertEquals("Expected 14 localized values-* directories", 14, localeDirs.size)
        for (dir in localeDirs) {
            val file = File(dir, "strings.xml")
            assertTrue("Missing strings.xml in ${dir.name}", file.exists())
            val keys = keyRegex.findAll(file.readText()).map { it.groupValues[1] }.toSet()
            val missing = baseKeys - keys
            assertTrue("Missing keys in ${dir.name}: $missing", missing.isEmpty())
        }
    }

    @Test
    fun all15Locales_haveIdenticalStringKeysAndValidXml() {
        val candidates = listOf(File("src/main/res"), File("app/src/main/res"))
        val resDir = candidates.firstOrNull { it.isDirectory }
            ?: throw AssertionError("Could not locate main res directory from ${File(".").absolutePath}")

        val localeFiles = resDir.listFiles()
            ?.filter { it.isDirectory && (it.name == "values" || it.name.startsWith("values-")) }
            ?.mapNotNull { dir -> File(dir, "strings.xml").takeIf { it.isFile }?.let { dir.name to it } }
            ?.sortedBy { it.first }
            .orEmpty()

        assertEquals("Expected exactly 15 locale strings.xml files", 15, localeFiles.size)

        val dbf = javax.xml.parsers.DocumentBuilderFactory.newInstance()
        val parsed = localeFiles.associate { (locale, file) ->
            val doc = dbf.newDocumentBuilder().parse(file)
            val nodes = doc.getElementsByTagName("string")
            val entries = linkedMapOf<String, String>()
            for (i in 0 until nodes.length) {
                val el = nodes.item(i) as org.w3c.dom.Element
                val name = el.getAttribute("name")
                val value = el.textContent.orEmpty()
                assertTrue("Empty string value for '$name' in $locale", value.isNotEmpty())
                entries[name] = value
            }
            locale to entries
        }

        val baseKeys = parsed.getValue("values").keys
        assertTrue("Expected at least 350 keys in base strings.xml", baseKeys.size >= 350)
        parsed.forEach { (locale, map) ->
            val missing = baseKeys - map.keys
            val extra = map.keys - baseKeys
            assertTrue("$locale is missing keys: $missing", missing.isEmpty())
            assertTrue("$locale has extra keys: $extra", extra.isEmpty())
        }
    }

    @Test
    fun smartShuffle_avoidsImmediateArtistRepeatsAndPreservesCatalog() {
        val tracks = listOf(
            sampleTrack("u1", "Billie Jean", "Thriller").copy(artist = "Michael Jackson"),
            sampleTrack("u2", "Beat It", "Thriller").copy(artist = "Michael Jackson"),
            sampleTrack("u3", "Thriller", "Thriller").copy(artist = "Michael Jackson"),
            sampleTrack("u4", "Get Lucky", "RAM").copy(artist = "Daft Punk"),
            sampleTrack("u5", "Instant Crush", "RAM").copy(artist = "Daft Punk"),
            sampleTrack("u6", "Purple Rain", "Purple Rain").copy(artist = "Prince"),
            sampleTrack("u7", "Starboy", "Starboy").copy(artist = "The Weeknd")
        )
        val shuffled = IzemSmartShuffleEngine.buildSmartShuffleQueue(
            tracks = tracks,
            currentTrack = tracks.first(),
            recentUris = setOf("u2"),
            random = kotlin.random.Random(42)
        )
        assertEquals(tracks.size, shuffled.size)
        assertEquals("u1", shuffled.first().uri)
        assertEquals("u2", shuffled.last().uri) // recently played deferred
        assertTrue("Second track must not repeat anchor artist", shuffled[1].artist != shuffled[0].artist)
        assertEquals(tracks.map { it.uri }.toSet(), shuffled.map { it.uri }.toSet())
    }

    @Test
    fun autoMixPlanner_matchesBitChordTempoFoldingAndStyleSelection() {
        // Half/double time fold: 64 BPM vs 128 BPM -> folded rate = 1.0 (BASS_SWAP)
        val folded = IzemAutoMixPlanner.foldTempoRate(64f, 128f)
        assertEquals(1.0, folded, 0.001)
        assertTrue(IzemAutoMixPlanner.stretchAllowed(1.20))
        assertFalse(IzemAutoMixPlanner.stretchAllowed(1.30))
        assertTrue(IzemAutoMixPlanner.stretchAllowed(0.92))
        assertFalse(IzemAutoMixPlanner.stretchAllowed(0.85))

        val outClose = DjTrackAnalysis("a", 200_000L, bpm = 120f, cueInMs = 0L, fadeOutEndMs = 198_000L, energyDb = -10f)
        val inClose = DjTrackAnalysis("b", 180_000L, bpm = 122f, cueInMs = 1_200L, fadeOutEndMs = 178_000L, energyDb = -11f)
        val closePlan = IzemAutoMixPlanner.planMix(outClose, inClose, DjTransitionStyle.AUTO, 200_000L, 8_000L)
        assertEquals(DjTransitionStyle.BASS_SWAP, closePlan.style)
        assertTrue(closePlan.beatMatched)
        assertEquals(1_200L, closePlan.cueInMs)
        assertTrue(closePlan.mixOutTriggerMs >= 150_000L)

        // Larger stretchable gap (100 vs 118 -> ~0.85? no 118 vs 100 -> 1.18 within +25%) -> FILTER_SWEEP
        val outStretch = outClose.copy(bpm = 118f)
        val inStretch = inClose.copy(bpm = 100f)
        val sweepPlan = IzemAutoMixPlanner.planMix(outStretch, inStretch, DjTransitionStyle.AUTO, 200_000L, 8_000L)
        assertEquals(DjTransitionStyle.FILTER_SWEEP, sweepPlan.style)
        assertTrue(sweepPlan.beatMatched)

        // Big energy drop -> ECHO_OUT
        val inDrop = inClose.copy(energyDb = -22f)
        val echoPlan = IzemAutoMixPlanner.planMix(outClose, inDrop, DjTransitionStyle.AUTO, 200_000L, 8_000L)
        assertEquals(DjTransitionStyle.ECHO_OUT, echoPlan.style)
    }

    @Test
    fun dolbyAtmosBadge_detectsSpatialFormatsOnly() {
        assertTrue(isDolbyAtmosFormat("DOLBY ATMOS"))
        assertTrue(isDolbyAtmosFormat("ATMOS"))
        assertTrue(isDolbyAtmosFormat("E-AC-3 JOC"))
        assertTrue(isDolbyAtmosFormat("AC-4"))
        assertFalse(isDolbyAtmosFormat("FLAC"))
        assertFalse(isDolbyAtmosFormat("ALAC"))
        assertFalse(isDolbyAtmosFormat("MP3"))
    }

    @Test
    fun linerNotesPriority_prefersEmbeddedThenGroqThenWikipediaThenItunes() {
        val emb = AlbumLinerNotesRepository.resolveLinerNotesPriority(
            embeddedNotes = "Embedded official sleeve notes from the 1982 master tape.",
            onlineSummary = "Wikipedia summary text long enough to qualify.",
            onlineCopyright = "Epic Records",
            groqNotes = "Groq AI notes long enough to qualify here."
        )
        assertEquals(LinerNotesSource.EMBEDDED, emb.source)

        val groq = AlbumLinerNotesRepository.resolveLinerNotesPriority(
            embeddedNotes = null,
            onlineSummary = "Wikipedia summary text long enough to qualify.",
            onlineCopyright = "Epic Records",
            groqNotes = "Groq AI notes long enough to qualify here."
        )
        assertEquals(LinerNotesSource.ONLINE_GROQ, groq.source)

        val wiki = AlbumLinerNotesRepository.resolveLinerNotesPriority(
            embeddedNotes = null,
            onlineSummary = "Wikipedia summary text long enough to qualify.",
            onlineCopyright = "Epic Records",
            groqNotes = null
        )
        assertEquals(LinerNotesSource.ONLINE_WIKIPEDIA, wiki.source)
    }

    @Test
    fun melSpectrogram_computes128SlaneyBandsAndResamplesTo22k() {
        val sr = 44_100
        val oneSec44k = FloatArray(sr) { i -> sin(2.0 * PI * 440.0 * i / sr).toFloat() * 0.5f }
        val pcm22k = IzemMelSpectrogram.resampleTo22050(oneSec44k, sr)
        assertTrue("Resampled length should be ~22050, got ${pcm22k.size}", pcm22k.size in 21_900..22_200)

        val spec = IzemMelSpectrogram.compute(pcm22k)
        assertNotNull(spec)
        assertEquals(128, spec!!.mels)
        assertTrue("Expected ~50 frames for 1s audio, got ${spec.frames}", spec.frames in 48..52)
        assertEquals(spec.frames * 128, spec.values.size)
        assertTrue("All mel values must be finite and non-negative", spec.values.all { it.isFinite() && it >= 0f })
    }

    @Test
    fun aiBeatTracker_picksParabolicPeaksAndEstimates120Bpm() {
        // Synthetic 50 FPS logits with peaks every 25 frames (= 0.5s = 120 BPM)
        val logits = FloatArray(300) { -1f }
        for (k in 0 until 10) {
            val peak = 20 + k * 25
            logits[peak - 1] = 1.0f
            logits[peak] = 3.0f
            logits[peak + 1] = 1.5f
        }
        val frames = IzemAiBeatTracker.pickPeaks(logits)
        assertEquals(10, frames.size)
        assertTrue("Parabolic refinement should shift slightly right", frames.first() > 20.0 && frames.first() < 20.25)

        val beatsSec = frames.map { it / IzemMelSpectrogram.FRAME_RATE }
        val bpm = IzemAiBeatTracker.tempoFromBeats(beatsSec)
        assertEquals(120.0, bpm, 0.5)

        val conf = IzemAiBeatTracker.gridConfidence(beatsSec, List(beatsSec.size) { 3.0 })
        assertTrue("Confidence should be in (0.7, 0.95], got $conf", conf > 0.7 && conf <= 0.95)
    }

    @Test
    fun diagnosticsRingBuffer_capsAtMaxEntriesAndBuildsReport() {
        IzemDiagnostics.clear()
        for (i in 1..250) {
            IzemDiagnostics.record("Test", "event-$i")
        }
        val snap = IzemDiagnostics.snapshot()
        assertEquals(IzemDiagnostics.MAX_ENTRIES, snap.size)
        assertTrue(snap.first().contains("event-51"))
        assertTrue(snap.last().contains("event-250"))

        val report = IzemDiagnostics.buildDiagnosticReport(
            headerInfo = "TestDevice",
            crashTrace = "java.lang.IllegalStateException: boom"
        )
        assertTrue(report.contains("IZEM Diagnostic Report"))
        assertTrue(report.contains("TestDevice"))
        assertTrue(report.contains("IllegalStateException: boom"))
        assertTrue(report.contains("event-250"))
        IzemDiagnostics.clear()
    }

    @Test
    fun pcmCaptureBuffer_respectsCapacity_preservesSamples_andTracksDecodedSampleRate() {
        val buf = PcmCaptureBuffer(capacity = 3, initialSampleRate = 44_100)
        assertEquals(44_100, buf.sampleRate)
        buf.append(0.25f)
        buf.append(-0.5f)
        buf.sampleRate = 48_000
        buf.append(0.75f)
        buf.append(1.0f) // exceeds capacity; must be ignored

        assertEquals(3, buf.count)
        assertEquals(48_000, buf.sampleRate)
        val trimmed = buf.toTrimmedArray()
        assertEquals(3, trimmed.size)
        assertEquals(0.25f, trimmed[0], 1e-6f)
        assertEquals(-0.5f, trimmed[1], 1e-6f)
        assertEquals(0.75f, trimmed[2], 1e-6f)
    }

    @Test
    fun lyricClock_snapsImmediatelyOnDiscontinuityIncrement_likeLockScreenSeek() {
        val clock = IzemLyricClock(startMs = 0L)
        // Advance during normal playback to ~12_000ms
        clock.frame(
            nowMs = 1_000.0,
            reading = IzemLyricClockReading(positionMs = 12_000L, sampledAtMs = 1_000.0, discontinuity = 0L, isPlaying = true)
        )
        val beforeSeek = clock.frame(
            nowMs = 1_016.0,
            reading = IzemLyricClockReading(positionMs = 12_016L, sampledAtMs = 1_016.0, discontinuity = 0L, isPlaying = true)
        )
        assertTrue("Expected clock near 12s before seek, got $beforeSeek", beforeSeek in 11_900L..12_200L)

        // Increment discontinuity (backward seek to 3_000ms): must snap immediately instead of holding 12s
        val afterSeek = clock.frame(
            nowMs = 1_032.0,
            reading = IzemLyricClockReading(positionMs = 3_000L, sampledAtMs = 1_032.0, discontinuity = 1L, isPlaying = true)
        )
        assertTrue("Expected immediate snap near 3s on discontinuity, got $afterSeek", afterSeek in 2_900L..3_150L)
    }

    private fun sampleTrack(uri: String, title: String, album: String): TrackEntity = TrackEntity(
        uri = uri,
        title = title,
        artist = "Michael Jackson",
        album = album,
        year = "1982",
        albumArtPath = null,
        format = "FLAC"
    )

    private class InMemorySharedPreferences(
        initial: Map<String, Any?>
    ) : SharedPreferences {
        private val data = initial.toMutableMap()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            @Suppress("UNCHECKED_CAST") (data[key] as? MutableSet<String> ?: defValues)
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply { if (key != null) data[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply { if (key != null) data[key] = values }
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply { if (key != null) data[key] = value }
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply { if (key != null) data[key] = value }
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply { if (key != null) data[key] = value }
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply { if (key != null) data[key] = value }
            override fun remove(key: String?): SharedPreferences.Editor = apply { data.remove(key) }
            override fun clear(): SharedPreferences.Editor = apply { data.clear() }
            override fun commit(): Boolean = true
            override fun apply() {}
        }
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    }
}
