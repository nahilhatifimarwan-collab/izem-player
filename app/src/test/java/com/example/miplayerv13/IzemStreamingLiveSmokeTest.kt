package com.example.miplayerv13

import com.example.miplayerv13.streaming.IzemStreamResolver
import com.example.miplayerv13.streaming.IzemYouTubeMusicEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Opt-in live network smoke test verifying real YouTube Music search, visitorData minting,
 * stream extraction, and byte-probed audio URL resolution.
 *
 * Run explicitly with:
 * `.\gradlew.bat testDebugUnitTest --tests *IzemStreamingLiveSmokeTest -Dizem.liveStreamTest=true`
 */
class IzemStreamingLiveSmokeTest {

    @Test
    fun liveSmoke_visitorDataSearchAndStreamResolveWork() = runBlocking {
        assumeTrue(
            "Skipping live YouTube smoke test (pass -Dizem.liveStreamTest=true to run)",
            System.getProperty("izem.liveStreamTest") == "true"
        )

        val visitor = IzemStreamResolver.ensureVisitorData(forceRefresh = true)
        assertNotNull("Expected non-null visitorData from sw.js_data", visitor)
        assertTrue("Expected visitorData starting with Cg, got: $visitor", visitor!!.startsWith("Cg"))
        println("LIVE_VISITOR_OK len=${visitor.length} prefix=${visitor.take(16)}")

        val search = IzemYouTubeMusicEngine.searchMusic("Billie Jean")
        assertTrue("Expected non-empty song results from searchMusic", search.songs.isNotEmpty())
        println("LIVE_SEARCH_OK songs=${search.songs.size} first=${search.songs.first().title} (${search.songs.first().uri})")

        val stream = IzemStreamResolver.resolve("Zi_XLOBDo_Y", forceRefresh = true)
        assertTrue("Expected https audio URL", stream.url.startsWith("https://"))
        assertTrue("Expected positive bitrateKbps", stream.bitrateKbps > 0)
        assertFalse("Expected non-blank mimeType", stream.mimeType.isBlank())
        println("LIVE_STREAM_OK mime=${stream.mimeType} kbps=${stream.bitrateKbps} host=${stream.url.substringAfter("://").substringBefore("/")}")
    }
}
