package com.example.miplayerv13.audio

import com.example.miplayerv13.database.TrackEntity
import kotlin.random.Random

/**
 * Pure Kotlin Smart Shuffle engine (100% JVM-testable).
 * - Keeps the active track anchored first when provided.
 * - Avoids repeating recently played URIs until the rest of the catalog has played.
 * - Spaces out tracks from the same artist and same album so consecutive tracks feel varied.
 * - Gently boosts favorites without starving non-favorites.
 */
object IzemSmartShuffleEngine {

    fun buildSmartShuffleQueue(
        tracks: List<TrackEntity>,
        currentTrack: TrackEntity? = null,
        recentUris: Set<String> = emptySet(),
        random: Random = Random.Default
    ): List<TrackEntity> {
        if (tracks.size <= 1) return tracks

        val unique = tracks.distinctBy { it.uri }
        val anchor = currentTrack?.let { ct -> unique.firstOrNull { it.uri == ct.uri } ?: ct }
        val pool = unique.filter { it.uri != anchor?.uri }.toMutableList()
        if (pool.isEmpty()) return listOfNotNull(anchor)

        // Split into fresh (not recently played) and recently played buckets
        val fresh = pool.filter { it.uri !in recentUris }.toMutableList()
        val recent = pool.filter { it.uri in recentUris }.toMutableList()

        val ordered = mutableListOf<TrackEntity>()
        if (anchor != null) ordered.add(anchor)

        fun drainBucket(bucket: MutableList<TrackEntity>) {
            while (bucket.isNotEmpty()) {
                val lastArtist = ordered.lastOrNull()?.artist?.trim()?.lowercase().orEmpty()
                val lastAlbum = ordered.lastOrNull()?.album?.trim()?.lowercase().orEmpty()
                val prevArtist = ordered.getOrNull(ordered.size - 2)?.artist?.trim()?.lowercase().orEmpty()

                // Score candidates: lower is better (random base + penalty for repeats + mild fav boost)
                var bestIdx = 0
                var bestScore = Double.POSITIVE_INFINITY
                val sampleSize = bucket.size.coerceAtMost(24)
                val indices = if (bucket.size <= sampleSize) {
                    bucket.indices.toList()
                } else {
                    bucket.indices.shuffled(random).take(sampleSize)
                }

                for (i in indices) {
                    val t = bucket[i]
                    val a = t.artist.trim().lowercase()
                    val alb = t.album.trim().lowercase()
                    var score = random.nextDouble(0.0, 1.0)
                    if (t.isFavorite) score -= 0.18
                    if (a.isNotEmpty() && a == lastArtist) score += 10.0
                    else if (a.isNotEmpty() && a == prevArtist) score += 3.0
                    if (alb.isNotEmpty() && alb == lastAlbum) score += 4.5
                    if (score < bestScore) {
                        bestScore = score
                        bestIdx = i
                    }
                }
                ordered.add(bucket.removeAt(bestIdx))
            }
        }

        drainBucket(fresh)
        drainBucket(recent)
        return ordered
    }
}
