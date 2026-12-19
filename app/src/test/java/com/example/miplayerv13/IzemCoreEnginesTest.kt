package com.example.miplayerv13

import androidx.compose.ui.graphics.Color
import com.example.miplayerv13.audio.DjMixCurve
import com.example.miplayerv13.audio.DjTransitionStyle
import com.example.miplayerv13.components.CharGrowth
import com.example.miplayerv13.components.EnhancedLrcParser
import com.example.miplayerv13.components.LyricLine
import com.example.miplayerv13.components.LyricWord
import com.example.miplayerv13.components.buildBitChordLineMetrics
import com.example.miplayerv13.components.computeRevealedChars
import com.example.miplayerv13.components.computeSquareStandQuad
import com.example.miplayerv13.components.computeWcagRailPalette
import com.example.miplayerv13.components.computeWordLift
import com.example.miplayerv13.components.formatCoverMetaLine
import com.example.miplayerv13.components.wcagContrastRatio
import com.example.miplayerv13.ui.theme.buildIzemThemeColors
import kotlin.math.hypot
import com.example.miplayerv13.data.AudioTechnicalInfoExtractor
import com.example.miplayerv13.data.BackupCategorySelection
import com.example.miplayerv13.data.BackupValidationResult
import com.example.miplayerv13.data.CatalogDeduplicator
import com.example.miplayerv13.data.DirectAudioTagReader
import com.example.miplayerv13.data.EmbeddedLyricsExtractor
import com.example.miplayerv13.data.IzemBackupManager
import com.example.miplayerv13.data.IzemLyricsEngine
import com.example.miplayerv13.data.IzemPlaylistMood
import com.example.miplayerv13.data.MoodPlaylistGenerator
import com.example.miplayerv13.data.PlaylistImporter
import com.example.miplayerv13.data.WrappedPeriod
import com.example.miplayerv13.data.WrappedSessionTracker
import com.example.miplayerv13.database.PlaybackHistoryEvent
import com.example.miplayerv13.database.TrackEntity
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IzemCoreEnginesTest {

    @Test
    fun deduplicator_mergesMediaStoreAndSafUriOfSamePhysicalTrack() {
        val mediaStore = TrackEntity(
            uri = "content://media/external/audio/media/42",
            title = "Midnight Vinyl",
            artist = "Izem Quartet",
            album = "Warm Oak Sessions",
            year = "2024",
            albumArtPath = "content://media/external/audio/albumart/9",
            format = "FLAC",
            playCount = 4,
            isFavorite = false,
            durationMs = 240_000L,
            fileSizeBytes = 28_000_000L
        )
        val safCopy = TrackEntity(
            uri = "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/01%20-%20Midnight%20Vinyl.flac",
            title = "Midnight Vinyl",
            artist = "Izem Quartet",
            album = "Warm Oak Sessions",
            year = "2024",
            albumArtPath = null,
            format = "FLAC",
            playCount = 1,
            isFavorite = true,
            isManuallyEdited = true,
            durationMs = 240_500L,
            fileSizeBytes = 28_001_000L
        )

        val (kept, dropped) = CatalogDeduplicator.deduplicateSafely(listOf(mediaStore, safCopy))
        assertEquals(1, kept.size)
        assertEquals(1, dropped.size)
        assertTrue(kept.first().isFavorite)
        assertEquals(4, kept.first().playCount)
        assertNotNull(kept.first().albumArtPath)
        assertTrue(kept.first().isManuallyEdited)
    }

    @Test
    fun deduplicator_preservesDistinctVersionsSharingTitleAndArtist() {
        val studio = TrackEntity(
            uri = "file:///music/midnight_studio.flac",
            title = "Midnight City",
            artist = "M83",
            album = "Hurry Up",
            year = "2011",
            albumArtPath = null,
            format = "FLAC",
            durationMs = 243_000L
        )
        val live = TrackEntity(
            uri = "file:///music/midnight_live.flac",
            title = "Midnight City (Live)",
            artist = "M83",
            album = "Hurry Up",
            year = "2011",
            albumArtPath = null,
            format = "FLAC",
            durationMs = 290_000L
        )
        val differentDurationSameName = TrackEntity(
            uri = "content://media/external/audio/media/999",
            title = "Midnight City",
            artist = "M83",
            album = "Anthology",
            year = "2016",
            albumArtPath = null,
            format = "FLAC",
            durationMs = 310_000L
        )

        val (kept, dropped) = CatalogDeduplicator.deduplicateSafely(listOf(studio, live, differentDurationSameName))
        assertEquals(3, kept.size)
        assertEquals(0, dropped.size)
    }

    @Test
    fun metadataRepair_fixesLatin1MojibakeWithoutCorruptingSpanishArabicOrJapanese() {
        assertEquals("Canción Cálida", CatalogDeduplicator.repairMojibakeSafely("CanciÃ³n CÃ¡lida"))
        assertEquals("Corazón Español · Año", CatalogDeduplicator.repairMojibakeSafely("Corazón Español · Año"))
        assertEquals("فيروز - سألوني الناس", CatalogDeduplicator.repairMojibakeSafely("فيروز - سألوني الناس"))
        assertEquals("宇多田ヒカル - First Love", CatalogDeduplicator.repairMojibakeSafely("宇多田ヒカル - First Love"))

        // Never invent year from ambiguous album/track names
        assertEquals("", CatalogDeduplicator.sanitizeVerifiedYear("Thriller"))
        assertEquals("", CatalogDeduplicator.sanitizeVerifiedYear("----"))
        assertEquals("1982", CatalogDeduplicator.sanitizeVerifiedYear("1982-11-30"))
    }

    @Test
    fun wrappedTracker_countsRealActiveTimeAndIgnoresPausesSkipsAndSeekGaps() {
        val tracker = WrappedSessionTracker()

        // Track opens & plays cleanly from 1000ms -> 2000ms -> 21000ms (20s real playing)
        tracker.onPlaybackHeartbeat("u1", "Track 1", "Artist A", "Alb 1", "2024", "", 180_000L, true, 1_000L)
        tracker.onPlaybackHeartbeat("u1", "Track 1", "Artist A", "Alb 1", "2024", "", 180_000L, true, 3_000L)
        for (step in 1..9) {
            tracker.onPlaybackHeartbeat("u1", "Track 1", "Artist A", "Alb 1", "2024", "", 180_000L, true, 3_000L + step * 2_000L)
        }

        // User pauses for 60 seconds: should NOT inflate listening time
        tracker.onPlaybackHeartbeat("u1", "Track 1", "Artist A", "Alb 1", "2024", "", 180_000L, false, 22_000L)
        tracker.onPlaybackHeartbeat("u1", "Track 1", "Artist A", "Alb 1", "2024", "", 180_000L, false, 82_000L)

        // Resumes for 15 more seconds -> crosses 30s valid play threshold cleanly
        for (step in 0..7) {
            tracker.onPlaybackHeartbeat("u1", "Track 1", "Artist A", "Alb 1", "2024", "", 180_000L, true, 83_000L + step * 2_000L)
        }

        // Quick transition to Track 2 flushes Track 1
        val completed1 = tracker.onPlaybackHeartbeat("u2", "Track 2", "Artist B", "Alb 2", "", "", 180_000L, true, 98_000L)
        assertNotNull(completed1)
        assertEquals("u1", completed1!!.trackUri)
        assertTrue(completed1.listenedMs in 33_000L..38_000L)
        assertTrue(completed1.countsAsPlay)

        // Quick skip on Track 2 (< 3s) -> ignored completely
        val skipped = tracker.onPlaybackHeartbeat("u3", "Track 3", "Artist C", "Alb 3", "", "", 200_000L, true, 99_500L)
        assertNull(skipped)

        // Partial 12s listen on Track 3 (3m song) -> time counted, countsAsPlay MUST be false
        for (step in 1..6) {
            tracker.onPlaybackHeartbeat("u3", "Track 3", "Artist C", "Alb 3", "", "", 200_000L, true, 99_500L + step * 2_000L)
        }
        val partial = tracker.flushSession(112_000L)
        assertNotNull(partial)
        assertEquals(12_000L, partial!!.listenedMs)
        assertFalse(partial.countsAsPlay)
    }

    @Test
    fun wrappedOverview_neverInventsGenresWhenTagsAbsentAndFiltersPeriods() {
        val now = 1_700_000_000_000L
        val events = listOf(
            PlaybackHistoryEvent(1, "u1", "Old Song", "Old Artist", "Old Album", "", 200_000L, 120_000L, now - 40L * 86_400_000L, genre = "", countsAsPlay = true),
            PlaybackHistoryEvent(2, "u2", "Recent Song", "Recent Artist", "Recent Album", "2024", 200_000L, 180_000L, now - 2L * 86_400_000L, genre = "", countsAsPlay = true)
        )

        val monthOverview = WrappedSessionTracker.computeOverviewFromEvents(events, WrappedPeriod.MONTH, events.first().timestampMs, now)
        assertEquals(3L, monthOverview.totalMinutes)
        assertEquals(1, monthOverview.validPlays)
        assertEquals("Recent Song", monthOverview.topTracks.first().name)
        assertTrue(monthOverview.topGenres.isEmpty())

        val allTime = WrappedSessionTracker.computeOverviewFromEvents(events, WrappedPeriod.ALL_TIME, events.first().timestampMs, now)
        assertEquals(5L, allTime.totalMinutes)
        assertEquals(2, allTime.validPlays)
    }

    @Test
    fun backupManager_roundTripPreservesDataAndRejectsCorruptSchemas() {
        val tracks = listOf(
            TrackEntity("uri://1", "Song One", "Artist X", "Album Z", "2023", null, "FLAC", playCount = 7, isFavorite = true, isManuallyEdited = true)
        )
        val history = listOf(
            PlaybackHistoryEvent(1, "uri://1", "Song One", "Artist X", "Album Z", "2023", 180_000L, 95_000L, 1_700_000_000_000L, "Jazz", true)
        )
        val json = IzemBackupManager.exportToJsonString(
            tracks = tracks,
            historyEvents = history,
            playlistNames = listOf("Favoritos Izem", "Late Night"),
            playlistSongsMap = mapOf("Favoritos Izem" to "Song One"),
            playlistCoversMap = emptyMap(),
            studioPrefs = null,
            dspPrefs = null,
            selection = BackupCategorySelection(),
            nowMs = 1_700_000_005_000L
        )

        val valid = IzemBackupManager.validateBackupJson(json)
        assertTrue(valid is BackupValidationResult.Valid)
        val summary = (valid as BackupValidationResult.Valid).summary
        assertEquals(1, summary.tracks.size)
        assertTrue(summary.tracks.first().isManuallyEdited)
        assertEquals("Jazz", summary.historyEvents.first().genre)
        assertEquals(2, summary.playlistNames.size)

        val invalid = IzemBackupManager.validateBackupJson("""{"app":"OTHER_APP","schemaVersion":99}""")
        assertTrue(invalid is BackupValidationResult.Invalid)
    }

    @Test
    fun lrcParser_distinguishesWordByWordFromLineOnlyWithoutInventingWordTimes() {
        val a2Content = "[00:10.00]<00:10.00>Hello <00:10.50>warm <00:11.20>world"
        val wordLines = EnhancedLrcParser.parse(a2Content)
        assertEquals(1, wordLines.size)
        assertEquals(3, wordLines.first().words.size)

        val standardLrc = "[00:15.00]Standard line synced only"
        val stdLines = EnhancedLrcParser.parse(standardLrc)
        assertTrue(stdLines.isEmpty() || stdLines.first().words.isEmpty())
    }

    @Test
    fun smartShuffle_isDeterministicAndAvoidsConsecutiveSameArtist() {
        val catalog = listOf(
            TrackEntity("u1", "A1", "Artist A", "Alb1", "", null, "FLAC"),
            TrackEntity("u2", "A2", "Artist A", "Alb1", "", null, "FLAC"),
            TrackEntity("u3", "B1", "Artist B", "Alb2", "", null, "FLAC"),
            TrackEntity("u4", "C1", "Artist C", "Alb3", "", null, "FLAC")
        )
        val firstRun = AudioTechnicalInfoExtractor.buildDeterministicSmartShuffleQueue(catalog, "u1")
        val secondRun = AudioTechnicalInfoExtractor.buildDeterministicSmartShuffleQueue(catalog, "u1")
        assertEquals(firstRun.map { it.uri }, secondRun.map { it.uri })
        assertEquals("u1", firstRun.first().uri)
        assertEquals(4, firstRun.distinctBy { it.uri }.size)
        // With 3 artists and only 2 tracks from Artist A, second track shouldn't be Artist A
        assertFalse(firstRun[1].artist == "Artist A")
    }

    @Test
    fun djMixCurve_equalPowerAndFilterSweep_preserveEnergyAndMonotonicity() {
        val (outStart, inStart) = DjMixCurve.computeEqualPowerGains(0f)
        val (outMid, inMid) = DjMixCurve.computeEqualPowerGains(0.5f)
        val (outEnd, inEnd) = DjMixCurve.computeEqualPowerGains(1f)
        assertEquals(1.0f, outStart, 0.01f)
        assertEquals(0.0f, inStart, 0.01f)
        assertEquals(1.0f, outMid * outMid + inMid * inMid, 0.02f)
        assertEquals(0.0f, outEnd, 0.01f)
        assertEquals(1.0f, inEnd, 0.01f)

        val (lpStart, _) = DjMixCurve.computeFilterCutoffs(DjTransitionStyle.FILTER_SWEEP, 0f)
        val (lpEnd, _) = DjMixCurve.computeFilterCutoffs(DjTransitionStyle.FILTER_SWEEP, 1f)
        assertTrue(lpStart >= 6_500f)
        assertTrue(lpEnd < 350f && lpStart > lpEnd)

        val (_, hpBassStart) = DjMixCurve.computeFilterCutoffs(DjTransitionStyle.BASS_SWAP, 0.1f)
        val (_, hpBassEnd) = DjMixCurve.computeFilterCutoffs(DjTransitionStyle.BASS_SWAP, 1.0f)
        assertTrue(hpBassStart > 250f)
        assertEquals(DjMixCurve.OFF_HIGH_PASS_HZ, hpBassEnd, 1f)
    }

    @Test
    fun catalogFilter_rejectsJpgAlbumArtAndJunkWhilePreservingValidAudio() {
        assertFalse(CatalogDeduplicator.isStrictlyAudioFile("AlbumArt_{7E21-4C9A}_Large.jpg", "image/jpeg"))
        assertFalse(CatalogDeduplicator.isStrictlyAudioFile("cover.jpg", null))
        assertFalse(CatalogDeduplicator.isStrictlyAudioFile("._01 - Billie Jean.mp3", "audio/mpeg"))
        assertFalse(CatalogDeduplicator.isStrictlyAudioFile("Billie Jean.lrc", "text/plain"))
        assertFalse(CatalogDeduplicator.isStrictlyAudioFile("clip.mp4", "video/mp4"))

        assertTrue(CatalogDeduplicator.isStrictlyAudioFile("06 - Billie Jean.mp3", "audio/mpeg"))
        assertTrue(CatalogDeduplicator.isStrictlyAudioFile("08 - P.Y.T. (Pretty Young Thing).flac", "audio/flac"))
        assertTrue(
            CatalogDeduplicator.isStrictlyAudioFile(
                nameOrUri = "08. P.Y.T.",
                mimeType = "audio/mpeg",
                secondaryPathOrUri = "/storage/emulated/0/Music/Thriller/08 - P.Y.T..mp3"
            )
        )

        val bogusJpgTrack = TrackEntity(
            uri = "file:///storage/Music/Thriller/AlbumArt_{9911}_Small.jpg",
            title = "AlbumArt_{9911}_Small",
            artist = "Desconocido",
            album = "Thriller",
            year = "",
            albumArtPath = null,
            format = "AAC"
        )
        assertFalse(CatalogDeduplicator.isValidPersistedTrack(bogusJpgTrack))

        val validMediaStoreTrack = TrackEntity(
            uri = "content://media/external/audio/media/512",
            title = "Human Nature",
            artist = "Michael Jackson",
            album = "Thriller",
            year = "1982",
            albumArtPath = null,
            format = "FLAC",
            durationMs = 246_000L
        )
        assertTrue(CatalogDeduplicator.isValidPersistedTrack(validMediaStoreTrack))
    }

    @Test
    fun enhancedLrc_unrollsMultiTimestamps_appliesOffset_andMergesSyllablesCleanly() {
        val lrc = """
            [offset:500]
            [00:10.00][00:40.00]Chorus line
            [00:05.00]<00:05.00>Bil<00:05.25>lie <00:05.60>Jean<00:06.10>
        """.trimIndent()

        val parsed = EnhancedLrcParser.parse(lrc)
        assertEquals(3, parsed.size)

        val wordLine = parsed[0]
        assertEquals(2, wordLine.words.size)
        assertEquals("Billie", wordLine.words[0].word)
        assertEquals(5500L, wordLine.words[0].startTimeMs)
        assertEquals(6100L, wordLine.words[0].endTimeMs)
        assertEquals("Jean", wordLine.words[1].word)
        assertEquals(6100L, wordLine.words[1].startTimeMs)
        assertEquals(6600L, wordLine.words[1].endTimeMs)

        assertEquals(10_500L, parsed[1].startTimeMs)
        assertEquals("Chorus line", parsed[1].rawText)
        assertTrue(parsed[1].words.isEmpty())
        assertEquals(40_500L, parsed[2].startTimeMs)
        assertEquals("Chorus line", parsed[2].rawText)
    }

    @Test
    fun ttmlParser_parsesBetterLyricsSpans_preservesSpaces_andSkipsTranslations() {
        val ttml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body>
                <div>
                  <p begin="10.0s" end="13.5s">
                    <span begin="10.0s" end="10.25s">Bil</span><span begin="10.25s" end="10.55s">lie</span> <span begin="10.60s" end="11.20s">Jean</span>
                    <span ttm:role="x-translation" begin="10.0s" end="13.5s">Traducción ignorada</span>
                  </p>
                </div>
              </body>
            </tt>
        """.trimIndent()

        val lines = IzemLyricsEngine.parseTtml(ttml, totalDurationMs = 200_000L)
        assertEquals(1, lines.size)
        val line = lines.first()
        assertEquals(2, line.words.size)
        assertEquals("Billie", line.words[0].text)
        assertEquals(10_000L, line.words[0].startMs)
        assertEquals(10_550L, line.words[0].endMs)
        assertEquals("Jean", line.words[1].text)
        assertEquals(10_600L, line.words[1].startMs)
        assertEquals(11_200L, line.words[1].endMs)
        assertFalse(line.rawText.contains("Traducción"))
    }

    @Test
    fun deduplicator_preservesDistinctAlbumTracksEvenWhenTitlesNeedCleanup() {
        val thriller = (1..9).map { num ->
            TrackEntity(
                uri = "content://media/external/audio/media/${100 + num}",
                title = "Track $num Thriller",
                artist = "Michael Jackson",
                album = "Thriller",
                year = "1982",
                albumArtPath = null,
                format = "FLAC",
                trackNumber = num,
                durationMs = 240_000L + num * 1000L
            )
        }
        val (kept, dropped) = CatalogDeduplicator.deduplicateSafely(thriller)
        assertEquals(9, kept.size)
        assertTrue(dropped.isEmpty())

        // Also ensure numeric SAF rows with 0ms/0kbps/AAC bogus metadata (e.g. old .jpg imports) are rejected
        val bogusSafJpg = TrackEntity(
            uri = "content://com.android.providers.downloads.documents/document/msf%3A991",
            title = "DSC_1024",
            artist = "Artista desconocido",
            album = "Downloads",
            year = "",
            albumArtPath = null,
            format = "AAC",
            durationMs = 0L,
            bitrateKbps = 0,
            sampleRateHz = 0
        )
        assertFalse(CatalogDeduplicator.isValidPersistedTrack(bogusSafJpg))
    }

    @Test
    fun djMixCurve_headroomBeatmatchAndFilterSweepsMatchBitChordInvariants() {
        // Headroom trim never exceeds 1.0 even with correlated dual full-scale faders
        for (incoming in 0..10) {
            for (outgoing in 0..10) {
                val gIn = incoming / 10f
                val gOut = outgoing / 10f
                val trim = DjMixCurve.crossfadeHeadroom(gIn, gOut)
                assertTrue("pair $gIn/$gOut peaked past full scale", (gIn + gOut) * trim <= 1.0001f)
            }
        }

        // Beat-match rate & half/double octave folding within ±8%
        val closeRatio = DjMixCurve.computeBeatMatchRate(110f, 117f)
        assertEquals(110f / 117f, closeRatio, 0.005f)
        assertEquals(1.0f, DjMixCurve.computeBeatMatchRate(120f, 60f), 0.005f)
        assertEquals(1.0f, DjMixCurve.computeBeatMatchRate(84f, 140f), 0.001f)

        // Compatible BPM -> AUTO resolves BASS_SWAP; divergent BPM -> FILTER_SWEEP
        val autoMatched = DjMixCurve.resolveAutoStyle(
            requested = DjTransitionStyle.AUTO,
            outgoingTitle = "Baby Be Mine",
            incomingTitle = "Billie Jean",
            trackDurationMs = 260_000L,
            outgoingBpm = 110f,
            incomingBpm = 117f
        )
        assertEquals(DjTransitionStyle.BASS_SWAP, autoMatched)

        val autoDivergent = DjMixCurve.resolveAutoStyle(
            requested = DjTransitionStyle.AUTO,
            outgoingTitle = "Slow",
            incomingTitle = "Fast",
            trackDurationMs = 240_000L,
            outgoingBpm = 84f,
            incomingBpm = 140f
        )
        assertEquals(DjTransitionStyle.FILTER_SWEEP, autoDivergent)

        // Front-loaded filter sweep enters immediately at 7kHz and lands smoothly on 300Hz floor
        val startCutoffs = DjMixCurve.computeDualFilterCutoffs(DjTransitionStyle.FILTER_SWEEP, 0f)
        val endCutoffs = DjMixCurve.computeDualFilterCutoffs(DjTransitionStyle.FILTER_SWEEP, 1f)
        assertEquals(DjMixCurve.FILTER_ENTRY_HZ.toFloat(), startCutoffs[0], 5f)
        assertEquals(DjMixCurve.FILTER_FLOOR_HZ.toFloat(), endCutoffs[0], 5f)
        assertTrue(startCutoffs[3] >= 1_150f)
        assertEquals(DjMixCurve.OFF_HIGH_PASS_HZ, endCutoffs[3], 1f)

        // Echo Out keeps outgoing LPF open while ducking dry signal after ECHO_AT
        val echoCutoffs = DjMixCurve.computeDualFilterCutoffs(DjTransitionStyle.ECHO_OUT, 0.7f)
        assertEquals(DjMixCurve.OPEN_LOW_PASS_HZ, echoCutoffs[0], 1f)
        assertTrue(DjMixCurve.echoDryLevel(0.4f) > 0.99f)
        assertTrue(DjMixCurve.echoDryLevel(0.9f) < 0.01f)
    }

    @Test
    fun embeddedLyricsExtractor_parsesId3v23UsltSyncedLrcAndFlacVorbisComment() {
        // 1. Synthetic ID3v2.3 USLT UTF-8 payload containing Enhanced/Standard LRC lines
        val lrcBody = "[00:10.00]She told me her name was Billie Jean\n[00:15.50]As she caused a scene\n"
        val usltPayload = ByteArrayOutputStream().apply {
            write(3) // UTF-8 encoding
            write("eng".toByteArray(Charsets.ISO_8859_1))
            write(0) // empty description null-terminator
            write(lrcBody.toByteArray(Charsets.UTF_8))
        }.toByteArray()

        val id3Tag = buildSyntheticId3v2(
            majorVersion = 3,
            frames = listOf("USLT" to usltPayload)
        )
        val mp3Result = EmbeddedLyricsExtractor.extractFromStream(
            rawStream = ByteArrayInputStream(id3Tag),
            extensionHint = "mp3",
            durationMs = 294_000L
        )
        assertNotNull(mp3Result)
        assertTrue(mp3Result!!.isSynced)
        assertEquals(2, mp3Result.lines.size)
        assertEquals(10_000L, mp3Result.lines[0].startMs)
        assertTrue(mp3Result.lines[0].rawText.contains("Billie Jean"))

        // 2. Synthetic FLAC stream with VORBIS_COMMENT block (blockType = 4, last = 1)
        val commentEntry = "LYRICS=Baby be mine tonight\nShare every dream".toByteArray(Charsets.UTF_8)
        val vorbisPayload = ByteArrayOutputStream().apply {
            val vendor = "IZEM".toByteArray(Charsets.UTF_8)
            writeLe32(this, vendor.size)
            write(vendor)
            writeLe32(this, 1) // 1 comment
            writeLe32(this, commentEntry.size)
            write(commentEntry)
        }.toByteArray()

        val flacBytes = ByteArrayOutputStream().apply {
            write("fLaC".toByteArray(Charsets.ISO_8859_1))
            write(0x80 or 4) // last block = true, type = VORBIS_COMMENT (4)
            write((vorbisPayload.size ushr 16) and 0xFF)
            write((vorbisPayload.size ushr 8) and 0xFF)
            write(vorbisPayload.size and 0xFF)
            write(vorbisPayload)
        }.toByteArray()

        val flacResult = EmbeddedLyricsExtractor.extractFromStream(
            rawStream = ByteArrayInputStream(flacBytes),
            extensionHint = "flac",
            durationMs = 260_000L
        )
        assertNotNull(flacResult)
        assertFalse(flacResult!!.isSynced)
        assertEquals(2, flacResult.lines.size)
        assertEquals("Baby be mine tonight", flacResult.lines[0].rawText)
    }

    @Test
    fun embeddedLyricsExtractor_parsesId3v24SyltWordLevelSync() {
        val syltPayload = ByteArrayOutputStream().apply {
            write(3) // UTF-8
            write("eng".toByteArray(Charsets.ISO_8859_1))
            write(2) // timestamp format: 2 = milliseconds
            write(1) // content type: 1 = lyrics
            write(0) // empty description null-terminator
            writeSyltChunk(this, "Billie ", 12_000)
            writeSyltChunk(this, "Jean\n", 12_450)
            writeSyltChunk(this, "Not ", 14_000)
            writeSyltChunk(this, "my lover", 14_400)
        }.toByteArray()

        val id3Tag = buildSyntheticId3v2(
            majorVersion = 4,
            frames = listOf("SYLT" to syltPayload)
        )
        val res = EmbeddedLyricsExtractor.extractFromStream(
            rawStream = ByteArrayInputStream(id3Tag),
            extensionHint = "mp3",
            durationMs = 294_000L
        )
        assertNotNull(res)
        assertTrue(res!!.isSynced)
        assertEquals(2, res.lines.size)
        assertEquals(2, res.lines[0].words.size)
        assertEquals("Billie", res.lines[0].words[0].text)
        assertEquals(12_000L, res.lines[0].words[0].startMs)
        assertEquals("Jean", res.lines[0].words[1].text)
        assertEquals(12_450L, res.lines[0].words[1].startMs)
    }

    @Test
    fun wcagRailPalette_guaranteesAaContrastInBothWarmLightAndDarkThemes() {
        val accents = listOf(
            Color(0xFFFFFFFF),
            Color(0xFFFFF044),
            Color(0xFF00FFFF),
            Color(0xFFE11D48),
            Color(0xFFD9872E),
            Color(0xFF050505)
        )
        for (accent in accents) {
            for (isDark in listOf(false, true)) {
                val palette = computeWcagRailPalette(accent, isDark)
                val primaryContrast = wcagContrastRatio(palette.primaryInk, palette.containerTint)
                val secondaryContrast = wcagContrastRatio(palette.secondaryInk, palette.containerTint)
                assertTrue(
                    "Primary ink contrast $primaryContrast < 4.5 for accent=$accent isDark=$isDark",
                    primaryContrast >= 4.5f
                )
                assertTrue(
                    "Secondary ink contrast $secondaryContrast < 4.5 for accent=$accent isDark=$isDark",
                    secondaryContrast >= 4.5f
                )
            }
        }
    }

    private fun buildSyntheticId3v2(majorVersion: Int, frames: List<Pair<String, ByteArray>>): ByteArray {
        val framesBuf = ByteArrayOutputStream()
        for ((id, payload) in frames) {
            framesBuf.write(id.toByteArray(Charsets.ISO_8859_1))
            if (majorVersion >= 4) {
                writeSynchsafe32(framesBuf, payload.size)
            } else {
                writeBe32(framesBuf, payload.size)
            }
            framesBuf.write(0)
            framesBuf.write(0)
            framesBuf.write(payload)
        }
        val body = framesBuf.toByteArray()
        return ByteArrayOutputStream().apply {
            write("ID3".toByteArray(Charsets.ISO_8859_1))
            write(majorVersion)
            write(0) // minor
            write(0) // flags
            writeSynchsafe32(this, body.size)
            write(body)
        }.toByteArray()
    }

    private fun writeSyltChunk(out: ByteArrayOutputStream, text: String, timeMs: Int) {
        out.write(text.toByteArray(Charsets.UTF_8))
        out.write(0)
        writeBe32(out, timeMs)
    }

    private fun writeSynchsafe32(out: ByteArrayOutputStream, value: Int) {
        out.write((value ushr 21) and 0x7F)
        out.write((value ushr 14) and 0x7F)
        out.write((value ushr 7) and 0x7F)
        out.write(value and 0x7F)
    }

    private fun writeBe32(out: ByteArrayOutputStream, value: Int) {
        out.write((value ushr 24) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    private fun writeLe32(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 24) and 0xFF)
    }

    @Test
    fun directAudioTagReader_readsFlacStreamInfoAndVorbisTags() {
        // STREAMINFO (34 bytes): sampleRate=44100, channels=2 (encoded 1), bps=24 (encoded 23), totalSamples=11466000 (260_000ms)
        val streamInfo = ByteArray(34)
        val sr = 44_100L
        val chMinus1 = 1L
        val bpsMinus1 = 23L
        val totalSamples = 11_466_000L
        val packed = ((sr and 0xFFFFFL) shl 44) or
            ((chMinus1 and 0x7L) shl 41) or
            ((bpsMinus1 and 0x1FL) shl 36) or
            (totalSamples and 0xFFFFFFFFFL)
        for (i in 0..7) {
            streamInfo[10 + i] = ((packed ushr ((7 - i) * 8)) and 0xFFL).toByte()
        }

        val vorbisEntries = listOf(
            "TITLE=The Girl Is Mine",
            "ARTIST=Michael Jackson & Paul McCartney",
            "ALBUMARTIST=Michael Jackson",
            "ALBUM=Thriller",
            "TRACKNUMBER=03/09",
            "DATE=1982"
        )
        val vorbisPayload = ByteArrayOutputStream().apply {
            val vendor = "libFLAC".toByteArray(Charsets.UTF_8)
            writeLe32(this, vendor.size)
            write(vendor)
            writeLe32(this, vorbisEntries.size)
            for (e in vorbisEntries) {
                val b = e.toByteArray(Charsets.UTF_8)
                writeLe32(this, b.size)
                write(b)
            }
        }.toByteArray()

        val flacBytes = ByteArrayOutputStream().apply {
            write("fLaC".toByteArray(Charsets.ISO_8859_1))
            // Block 0 (STREAMINFO), not last
            write(0)
            write((streamInfo.size ushr 16) and 0xFF)
            write((streamInfo.size ushr 8) and 0xFF)
            write(streamInfo.size and 0xFF)
            write(streamInfo)
            // Block 4 (VORBIS_COMMENT), last
            write(0x80 or 4)
            write((vorbisPayload.size ushr 16) and 0xFF)
            write((vorbisPayload.size ushr 8) and 0xFF)
            write(vorbisPayload.size and 0xFF)
            write(vorbisPayload)
        }.toByteArray()

        val tags = DirectAudioTagReader.readFromStream(
            rawStream = ByteArrayInputStream(flacBytes),
            extensionHint = "flac",
            fileSizeBytes = 32_500_000L
        )
        assertNotNull(tags)
        assertEquals("The Girl Is Mine", tags!!.title)
        assertEquals("Michael Jackson & Paul McCartney", tags.artist)
        assertEquals("Michael Jackson", tags.albumArtist)
        assertEquals("Thriller", tags.album)
        assertEquals(3, tags.trackNumber)
        assertEquals("1982", tags.year)
        assertEquals(260_000L, tags.durationMs)
        assertEquals(44_100, tags.sampleRateHz)
        assertEquals(24, tags.bitDepth)
        assertEquals("FLAC", tags.formatLabel)
    }

    @Test
    fun directAudioTagReader_readsId3v24Tpe2AlbumArtistAndTrackSlashFormat() {
        fun txtFrame(text: String): ByteArray = ByteArrayOutputStream().apply {
            write(3) // UTF-8
            write(text.toByteArray(Charsets.UTF_8))
        }.toByteArray()

        val mp3Tag = buildSyntheticId3v2(
            majorVersion = 4,
            frames = listOf(
                "TIT2" to txtFrame("Thriller"),
                "TPE1" to txtFrame("Michael Jackson & Vincent Price"),
                "TPE2" to txtFrame("Michael Jackson"),
                "TALB" to txtFrame("Thriller"),
                "TRCK" to txtFrame("04/09"),
                "TDRC" to txtFrame("1982")
            )
        )
        val tags = DirectAudioTagReader.readFromStream(ByteArrayInputStream(mp3Tag), "mp3")
        assertNotNull(tags)
        assertEquals("Thriller", tags!!.title)
        assertEquals("Michael Jackson & Vincent Price", tags.artist)
        assertEquals("Michael Jackson", tags.albumArtist)
        assertEquals(4, tags.trackNumber)
        assertEquals("1982", tags.year)
    }

    @Test
    fun catalogGrouping_groupsCollaborationsByAlbumArtistAndNormalizedAlbumInNumericOrder() {
        val thrillerRaw = listOf(
            TrackEntity("file:///t9.flac", "The Lady in My Life", "Michael Jackson", "Thriller", "1982", null, "FLAC", trackNumber = 9, albumArtist = "Michael Jackson"),
            TrackEntity("file:///t3.flac", "The Girl Is Mine", "Michael Jackson & Paul McCartney", "  thriller  ", "1982", null, "FLAC", trackNumber = 3, albumArtist = "Michael Jackson"),
            TrackEntity("file:///t1.flac", "Wanna Be Startin' Somethin'", "Michael Jackson", "Thriller", "1982", "file:///cover.jpg", "FLAC", trackNumber = 1, albumArtist = "Michael Jackson"),
            TrackEntity("file:///t4.flac", "Thriller", "Michael Jackson & Vincent Price", "THRILLER", "1982", null, "FLAC", trackNumber = 4, albumArtist = "Michael Jackson"),
            TrackEntity("file:///t5.flac", "Beat It", "Michael Jackson & Eddie Van Halen", "Thriller", "1982", null, "FLAC", trackNumber = 5, albumArtist = "Michael Jackson"),
            TrackEntity("file:///t2.flac", "Baby Be Mine", "Michael Jackson", "Thriller", "1982", null, "FLAC", trackNumber = 2, albumArtist = "Michael Jackson")
        )
        val queenHits = TrackEntity("file:///qh1.flac", "Bohemian Rhapsody", "Queen", "Greatest Hits", "1981", null, "FLAC", trackNumber = 1, albumArtist = "Queen")
        val abbaHits = TrackEntity("file:///ah1.flac", "Dancing Queen", "ABBA", "Greatest Hits", "1992", null, "FLAC", trackNumber = 1, albumArtist = "ABBA")

        val albums = CatalogDeduplicator.groupTracksIntoAlbums(thrillerRaw + queenHits + abbaHits)
        assertEquals(3, albums.size)

        val thrillerGroup = albums.first { it.name.equals("Thriller", ignoreCase = true) }
        assertEquals(6, thrillerGroup.tracks.size)
        assertEquals("Michael Jackson", thrillerGroup.artist)
        assertEquals(listOf(1, 2, 3, 4, 5, 9), thrillerGroup.tracks.map { it.trackNumber })
    }

    @Test
    fun embeddedLyricsExtractor_handlesLargeRaw32ApicBeforeUslt_andUtf16BomlessLe() {
        // Simula ID3v2.4 donde un APIC grande (>127 bytes con bit alto 0x80) usa tamaño raw32 sin synchsafe antes de USLT
        val apicPayload = ByteArray(220) { 0x55 }
        apicPayload[0] = 0
        "image/jpeg".toByteArray(Charsets.ISO_8859_1).copyInto(apicPayload, 1)
        apicPayload[11] = 0
        apicPayload[12] = 3
        apicPayload[13] = 0

        val wordLyricsText = "<00:10.00>Night <00:10.50>fever <00:11.00>burns\n"
        val usltPayload = ByteArrayOutputStream().apply {
            write(1) // UTF-16
            write("eng".toByteArray(Charsets.ISO_8859_1))
            write(0xFF) // BOM LE en descriptor
            write(0xFE)
            write(0x00) // terminator
            write(0x00)
            // cuerpo UTF-16LE SIN repetir BOM
            write(wordLyricsText.toByteArray(Charsets.UTF_16LE))
        }.toByteArray()

        val framesBuf = ByteArrayOutputStream().apply {
            write("APIC".toByteArray(Charsets.ISO_8859_1))
            writeBe32(this, apicPayload.size) // non-synchsafe raw32 inside ID3v2.4!
            write(0); write(0)
            write(apicPayload)

            write("USLT".toByteArray(Charsets.ISO_8859_1))
            writeSynchsafe32(this, usltPayload.size)
            write(0); write(0)
            write(usltPayload)
        }.toByteArray()

        val id3Tag = ByteArrayOutputStream().apply {
            write("ID3".toByteArray(Charsets.ISO_8859_1))
            write(4); write(0); write(0)
            writeSynchsafe32(this, framesBuf.size)
            write(framesBuf)
        }.toByteArray()

        val result = EmbeddedLyricsExtractor.extractFromStream(
            rawStream = ByteArrayInputStream(id3Tag),
            extensionHint = "mp3",
            durationMs = 200_000L
        )
        assertNotNull(result)
        assertTrue(result!!.isSynced)
        assertEquals(1, result.lines.size)
        assertEquals(3, result.lines[0].words.size)
        assertEquals("Night", result.lines[0].words[0].text)
        assertEquals("fever", result.lines[0].words[1].text)
        assertEquals("burns", result.lines[0].words[2].text)
        assertTrue(result.sourceLabel.contains("Palabra", ignoreCase = true))
    }

    @Test
    fun embeddedLyricsExtractor_parsesSyltPhraseByPhraseWithoutNewlines_andOggMultiPage() {
        // 1. SYLT frase por frase sin saltos de línea \n
        val syltPhrases = ByteArrayOutputStream().apply {
            write(3)
            write("eng".toByteArray(Charsets.ISO_8859_1))
            write(2) // ms
            write(1) // lyrics
            write(0)
            writeSyltChunk(this, "First phrase of the song", 5_000)
            writeSyltChunk(this, "Second phrase follows right here", 10_000)
        }.toByteArray()
        val id3 = buildSyntheticId3v2(majorVersion = 3, frames = listOf("SYLT" to syltPhrases))
        val phraseRes = EmbeddedLyricsExtractor.extractFromStream(ByteArrayInputStream(id3), "mp3", 180_000L)
        assertNotNull(phraseRes)
        assertTrue(phraseRes!!.isSynced)
        assertEquals(2, phraseRes.lines.size)
        assertTrue(phraseRes.lines[0].words.isEmpty())
        assertEquals("First phrase of the song", phraseRes.lines[0].rawText)

        // 2. OGG con paquete VorbisComment (>280B) dividido en 2 páginas OggS y letra sin sincronización
        val vendor = "IZEM".toByteArray(Charsets.UTF_8)
        val filler = " ".repeat(240)
        val entry = "UNSYNCEDLYRICS=Line one plain\nLine two plain$filler".toByteArray(Charsets.UTF_8)
        val commentPkt = ByteArrayOutputStream().apply {
            write(0x03)
            write("vorbis".toByteArray(Charsets.US_ASCII))
            writeLe32(this, vendor.size); write(vendor)
            writeLe32(this, 1)
            writeLe32(this, entry.size); write(entry)
        }.toByteArray()

        val oggBytes = ByteArrayOutputStream().apply {
            fun writeOggPage(payload: ByteArray, laceSizes: List<Int>) {
                write("OggS".toByteArray(Charsets.ISO_8859_1))
                write(0); write(0)
                for (i in 0 until 20) write(0) // 8B granule + 4B serial + 4B seq + 4B crc = 20B (total 27B OggS header)
                write(laceSizes.size)
                for (l in laceSizes) write(l)
                write(payload)
            }
            // Página 0: cabecera de identificación Vorbis (\x01vorbis)
            val idPkt = ByteArray(30).apply {
                this[0] = 0x01
                "vorbis".toByteArray(Charsets.US_ASCII).copyInto(this, 1)
            }
            writeOggPage(idPkt, listOf(idPkt.size))
            // Páginas 1 y 2: paquete de comentarios Vorbis (>280B) partido entre páginas
            val firstSlice = commentPkt.copyOfRange(0, 255)
            val restSlice = commentPkt.copyOfRange(255, commentPkt.size)
            writeOggPage(firstSlice, listOf(255))
            writeOggPage(restSlice, listOf(restSlice.size))
        }.toByteArray()

        val oggRes = EmbeddedLyricsExtractor.extractFromStream(ByteArrayInputStream(oggBytes), "ogg", 180_000L)
        assertNotNull(oggRes)
        assertFalse(oggRes!!.isSynced)
        assertEquals(2, oggRes.lines.size)
        assertEquals("Line one plain", oggRes.lines[0].rawText)
        assertTrue(oggRes.sourceLabel.contains("Sin sincron", ignoreCase = true))
    }

    @Test
    fun enhancedLrc_parsesBracketInterleavedWords_andWordOnlyLines() {
        val raw = """
            [00:10.00]I [00:10.40]feel [00:10.80]it
            <00:15.00>Pure <00:15.50>words
        """.trimIndent()
        val parsed = EnhancedLrcParser.parse(raw)
        assertEquals(2, parsed.size)
        assertEquals(3, parsed[0].words.size)
        assertEquals("feel", parsed[0].words[1].word)
        assertEquals(10_400L, parsed[0].words[1].startTimeMs)
        assertEquals(2, parsed[1].words.size)
        assertEquals("Pure", parsed[1].words[0].word)
        assertEquals("words", parsed[1].words[1].word)
    }

    @Test
    fun bitChordSweptLyrics_revealedCharsAndWordLift_progressSmoothly() {
        // Line with ordinary syllables + 1 held 4-letter word ("time", 1600ms -> earns GrowingWord)
        val line = LyricLine(
            startMs = 1_000L,
            endMs = 3_600L,
            rawText = "Take my time",
            words = listOf(
                LyricWord("Take", 1_000L, 1_400L),
                LyricWord("my", 1_500L, 1_900L),
                LyricWord("time", 2_000L, 3_600L)
            )
        )
        val metrics = buildBitChordLineMetrics(line)
        assertEquals("Take my time", metrics.text)
        assertEquals(3, metrics.wordSpans.size)
        assertEquals(1, metrics.growingWords.size)
        assertEquals(2, metrics.growingWords.first().index)

        // Sweep progress: 0 before start, half-way through "Take" (2.0f at 1200ms), full after end
        assertEquals(0f, computeRevealedChars(metrics, 900L), 0.01f)
        assertEquals(2f, computeRevealedChars(metrics, 1_200L), 0.05f)
        assertEquals(4.5f, computeRevealedChars(metrics, 1_450L), 0.05f)
        assertEquals(12f, computeRevealedChars(metrics, 4_000L), 0.01f)

        // Word lift follows smooth cubic curve 0 -> peak -> 0
        val heldSpan = metrics.wordSpans[2]
        assertEquals(0f, computeWordLift(heldSpan, 1_900L), 0.001f)
        assertTrue(computeWordLift(heldSpan, 2_700L) > 0.85f)
        assertEquals(0f, computeWordLift(heldSpan, 4_500L), 0.001f)

        // GrowingWord animates characters without per-frame allocation via reusable CharGrowth
        val growth = CharGrowth()
        metrics.growingWords.first().sampleInto(0, 2_500L, growth)
        assertTrue(growth.scale > 1.0f)
        assertTrue(growth.bloom > 0.05f)
    }

    @Test
    fun embeddedLyrics_extractsBitChordLyricsTag_fromId3TxxxAndFlacVorbis() {
        // 1. ID3v2.3 with plain USLT first AND priority TXXX BITCHORD_LYRICS (word-synced)
        val plainUslt = ByteArrayOutputStream().apply {
            write(3)
            write("eng".toByteArray(Charsets.ISO_8859_1))
            write(0)
            write("Plain unsynced fallback".toByteArray(Charsets.UTF_8))
        }.toByteArray()
        val bitchordTxxx = ByteArrayOutputStream().apply {
            write(3)
            write("BITCHORD_LYRICS".toByteArray(Charsets.UTF_8))
            write(0)
            write("[00:10.00]<00:10.00>Glow <00:10.50>now<00:11.20>".toByteArray(Charsets.UTF_8))
        }.toByteArray()

        val id3 = buildSyntheticId3v2(
            majorVersion = 3,
            frames = listOf("USLT" to plainUslt, "TXXX" to bitchordTxxx)
        )
        val id3Res = EmbeddedLyricsExtractor.extractFromStream(ByteArrayInputStream(id3), "mp3", 200_000L)
        assertNotNull(id3Res)
        assertTrue(id3Res!!.isSynced)
        assertEquals(2, id3Res.lines.first().words.size)
        assertEquals("Glow", id3Res.lines.first().words[0].text)

        // 2. FLAC Vorbis Comment prioritizing BITCHORD_LYRICS over plain UNSYNCEDLYRICS
        val c1 = "UNSYNCEDLYRICS=Fallback plain line".toByteArray(Charsets.UTF_8)
        val c2 = "BITCHORD_LYRICS=[00:05.00]<00:05.00>Night <00:05.40>beat<00:05.90>".toByteArray(Charsets.UTF_8)
        val vorbis = ByteArrayOutputStream().apply {
            val vendor = "IZEM".toByteArray(Charsets.UTF_8)
            writeLe32(this, vendor.size); write(vendor)
            writeLe32(this, 2)
            writeLe32(this, c1.size); write(c1)
            writeLe32(this, c2.size); write(c2)
        }.toByteArray()
        val flacBytes = ByteArrayOutputStream().apply {
            write("fLaC".toByteArray(Charsets.ISO_8859_1))
            write(0x80 or 4)
            write((vorbis.size ushr 16) and 0xFF)
            write((vorbis.size ushr 8) and 0xFF)
            write(vorbis.size and 0xFF)
            write(vorbis)
        }.toByteArray()

        val flacRes = EmbeddedLyricsExtractor.extractFromStream(ByteArrayInputStream(flacBytes), "flac", 200_000L)
        assertNotNull(flacRes)
        assertTrue(flacRes!!.isSynced)
        assertEquals(2, flacRes.lines.first().words.size)
        assertEquals("Night", flacRes.lines.first().words[0].text)
    }

    @Test
    fun formatCoverMetaLine_formatsOnlyArtistAlbumYearFormat_includingAtmos() {
        assertEquals(
            "Michael Jackson · Thriller · 1982 · ATMOS",
            formatCoverMetaLine("Michael Jackson", "Thriller", "1982", "atmos")
        )
        assertEquals(
            "Michael Jackson · Thriller · 1982 · FLAC",
            formatCoverMetaLine("Michael Jackson", "Thriller", "1982", "FLAC")
        )
        assertEquals(
            "Daft Punk · MP3",
            formatCoverMetaLine("Daft Punk", "Álbum local", "----", "mp3")
        )
    }

    @Test
    fun turntable3dStandQuad_preservesExactOneToOneAspectRatio() {
        val quad = computeSquareStandQuad(
            blX = 426f, blY = 296f,
            brX = 597f, brY = 216f,
            tlX = 382f, tlY = 186f
        )
        val topW = hypot(quad[2] - quad[0], quad[3] - quad[1])
        val rightH = hypot(quad[4] - quad[2], quad[5] - quad[3])
        val bottomW = hypot(quad[4] - quad[6], quad[5] - quad[7])
        val leftH = hypot(quad[0] - quad[6], quad[1] - quad[7])
        assertEquals(bottomW, leftH, 0.05f)
        assertEquals(topW, rightH, 0.05f)
        assertEquals(bottomW, topW, 0.05f)
    }

    @Test
    fun nuvioDynamicThemeColors_tintsAppSurfacesInBothDarkAndLightModes() {
        val coverAccent = Color(0xFF1E88E5)
        val coverSecondary = Color(0xFF42A5F5)
        val coverDeep = Color(0xFF0A2540)

        val darkTheme = buildIzemThemeColors(
            isDark = true,
            accentColor = coverAccent,
            secondaryTint = coverSecondary,
            deepAtmosphere = coverDeep
        )
        // Blue channel must noticeably tint dark background & surface relative to neutral obsidian
        assertTrue(darkTheme.background.blue > darkTheme.background.red + 0.03f)
        assertTrue(darkTheme.surface.blue > darkTheme.surface.red + 0.03f)
        assertTrue(wcagContrastRatio(darkTheme.textPrimary, darkTheme.background) >= 4.5f)
        assertTrue(wcagContrastRatio(darkTheme.textPrimary, darkTheme.surface) >= 4.5f)

        val lightTheme = buildIzemThemeColors(
            isDark = false,
            accentColor = coverAccent,
            secondaryTint = coverSecondary,
            deepAtmosphere = coverDeep
        )
        assertTrue(lightTheme.background.blue > lightTheme.background.red * 0.95f)
        assertTrue(wcagContrastRatio(lightTheme.textPrimary, lightTheme.background) >= 4.5f)
        assertTrue(wcagContrastRatio(lightTheme.textPrimary, lightTheme.surface) >= 4.5f)
    }

    @Test
    fun nuvioTintIntensity_scalesFromNeutralZeroToVividHigh() {
        val coverAccent = Color(0xFFE11D48)
        val coverSecondary = Color(0xFFFB7185)
        val coverDeep = Color(0xFF3A0717)

        val neutralDark = buildIzemThemeColors(
            isDark = true,
            accentColor = coverAccent,
            secondaryTint = coverSecondary,
            deepAtmosphere = coverDeep,
            tintIntensity = 0f
        )
        val softDark = buildIzemThemeColors(
            isDark = true,
            accentColor = coverAccent,
            secondaryTint = coverSecondary,
            deepAtmosphere = coverDeep,
            tintIntensity = 0.5f
        )
        val vividDark = buildIzemThemeColors(
            isDark = true,
            accentColor = coverAccent,
            secondaryTint = coverSecondary,
            deepAtmosphere = coverDeep,
            tintIntensity = 1.5f
        )
        assertTrue(vividDark.background.red > softDark.background.red)
        assertTrue(softDark.background.red > neutralDark.background.red)
        assertTrue(wcagContrastRatio(vividDark.textPrimary, vividDark.background) >= 4.5f)
        assertTrue(wcagContrastRatio(vividDark.textPrimary, vividDark.surface) >= 4.5f)

        val vividDarkAccentLight = buildIzemThemeColors(
            isDark = false,
            accentColor = Color(0xFF0A0A0A), // Extreme dark album accent on light mode
            secondaryTint = Color(0xFF141414),
            deepAtmosphere = Color(0xFF050505),
            tintIntensity = 1.6f
        )
        assertTrue(wcagContrastRatio(vividDarkAccentLight.textPrimary, vividDarkAccentLight.background) >= 4.5f)
        assertTrue(wcagContrastRatio(vividDarkAccentLight.textPrimary, vividDarkAccentLight.surface) >= 4.5f)
    }

    @Test
    fun warmLampMode_producesCozy2400kPaletteWithWcagContrast() {
        val lampTheme = buildIzemThemeColors(
            isDark = false,
            accentColor = Color(0xFF00B4D8),
            warmLampMode = true
        )
        assertTrue(lampTheme.isDark)
        // Warm 2400K candlelight accent leans red/amber rather than cold blue
        assertTrue(lampTheme.accent.red > lampTheme.accent.blue)
        assertTrue(wcagContrastRatio(lampTheme.textPrimary, lampTheme.background) >= 4.5f)
        assertTrue(wcagContrastRatio(lampTheme.textPrimary, lampTheme.surface) >= 4.5f)
    }

    @Test
    fun playlistImporter_parsesM3uAndPlsAndMatchesLocalCatalog() {
        val catalog = listOf(
            TrackEntity(
                uri = "content://media/1/01_Billie_Jean.mp3",
                title = "Billie Jean",
                artist = "Michael Jackson",
                album = "Thriller",
                year = "1982",
                albumArtPath = null,
                format = "MP3",
                durationMs = 294_000L
            ),
            TrackEntity(
                uri = "content://media/1/02_Human_Nature.flac",
                title = "Human Nature",
                artist = "Michael Jackson",
                album = "Thriller",
                year = "1982",
                albumArtPath = null,
                format = "FLAC",
                durationMs = 246_000L
            )
        )

        val m3u = """
            #EXTM3U
            #PLAYLIST:Noche de Lluvia
            #EXTINF:294,Michael Jackson - Billie Jean
            /storage/emulated/0/Music/01_Billie_Jean.mp3
            #EXTINF:246,Michael Jackson - Human Nature
            C:\Music\Human Nature.flac
        """.trimIndent()
        val parsedM3u = PlaylistImporter.parsePlaylistText(m3u)
        assertEquals("Noche de Lluvia", parsedM3u.name)
        val matchedM3u = PlaylistImporter.matchEntriesToCatalog(parsedM3u.entries, catalog)
        assertEquals(2, matchedM3u.size)

        val pls = """
            [playlist]
            File1=/music/01_Billie_Jean.mp3
            Title1=Michael Jackson - Billie Jean
            NumberOfEntries=1
        """.trimIndent()
        val parsedPls = PlaylistImporter.parsePlaylistText(pls, fallbackName = "Desde PLS")
        val matchedPls = PlaylistImporter.matchEntriesToCatalog(parsedPls.entries, catalog)
        assertEquals(1, matchedPls.size)
        assertEquals("Billie Jean", matchedPls.first().title)
    }

    @Test
    fun moodPlaylistGenerator_buildsCozyAndHiFiPlaylistsOffline() {
        val catalog = listOf(
            TrackEntity(
                uri = "u1",
                title = "Midnight Rain",
                artist = "Norah Jones",
                album = "Cozy",
                year = "2004",
                albumArtPath = null,
                format = "FLAC",
                genre = "Acoustic Jazz",
                durationMs = 230_000L
            ),
            TrackEntity(
                uri = "u2",
                title = "Dolby Atmos Master",
                artist = "Kraftwerk",
                album = "3D",
                year = "2017",
                albumArtPath = null,
                format = "ATMOS",
                genre = "Electronic",
                bitDepth = 24,
                sampleRateHz = 96_000,
                durationMs = 260_000L
            ),
            TrackEntity(
                uri = "u3",
                title = "Hard Rock Riot",
                artist = "Loud Band",
                album = "Heavy",
                year = "2012",
                albumArtPath = null,
                format = "MP3",
                genre = "Metal",
                durationMs = 150_000L
            )
        )

        val hifi = MoodPlaylistGenerator.generateLocalMoodPlaylist(
            mood = IzemPlaylistMood.HIFI_STUDIO,
            customPrompt = "",
            catalog = catalog
        )
        assertEquals("u2", hifi.first().uri)

        val cozy = MoodPlaylistGenerator.generateLocalMoodPlaylist(
            mood = IzemPlaylistMood.RAINY_COZY,
            customPrompt = "lluvia relajante",
            catalog = catalog
        )
        assertEquals("u1", cozy.first().uri)
    }
}
