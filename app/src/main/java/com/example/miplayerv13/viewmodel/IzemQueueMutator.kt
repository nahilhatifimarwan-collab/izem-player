package com.example.miplayerv13.viewmodel

import com.example.miplayerv13.database.TrackEntity

data class QueueMutationResult(
    val queue: List<TrackEntity>,
    val currentIndex: Int,
    val manualUpNextCount: Int,
    val removedQueueIndex: Int? = null,
    val insertedQueueIndex: Int? = null,
    val movedFromQueueIndex: Int? = null,
    val movedToQueueIndex: Int? = null
)

/**
 * Mutador puro y determinista de la cola de reproducción:
 * preserva la pista en reproducción (`currentIndex`) y separa la sección prioritaria
 * ("A continuación", `manualUpNextCount` elementos) del contexto del álbum/sesión.
 */
object IzemQueueMutator {

    fun upcomingTracks(queue: List<TrackEntity>, currentIndex: Int): List<TrackEntity> {
        if (queue.isEmpty()) return emptyList()
        if (currentIndex < 0) return queue
        val start = currentIndex + 1
        return if (start >= queue.size) emptyList() else queue.subList(start, queue.size)
    }

    fun playNext(
        queue: List<TrackEntity>,
        currentIndex: Int,
        manualUpNextCount: Int,
        track: TrackEntity
    ): QueueMutationResult {
        if (queue.isEmpty()) {
            return QueueMutationResult(
                queue = listOf(track),
                currentIndex = -1,
                manualUpNextCount = 1,
                insertedQueueIndex = 0
            )
        }
        val anchorStart = if (currentIndex >= 0) currentIndex + 1 else 0
        val mutable = queue.toMutableList()
        var manualCount = manualUpNextCount.coerceIn(0, (mutable.size - anchorStart).coerceAtLeast(0))

        // Si ya es la inmediatamente siguiente, basta asegurar que forme parte del bloque prioritario
        if (anchorStart < mutable.size && mutable[anchorStart].uri == track.uri) {
            return QueueMutationResult(
                queue = mutable,
                currentIndex = currentIndex,
                manualUpNextCount = maxOf(manualCount, 1)
            )
        }

        var removedIdx: Int? = null
        val existingIdx = (anchorStart until mutable.size).firstOrNull { mutable[it].uri == track.uri }
        if (existingIdx != null) {
            mutable.removeAt(existingIdx)
            removedIdx = existingIdx
            if (existingIdx < anchorStart + manualCount) {
                manualCount = (manualCount - 1).coerceAtLeast(0)
            }
        }

        val insertAt = anchorStart.coerceIn(0, mutable.size)
        mutable.add(insertAt, track)
        val newManualCount = manualCount + 1

        return QueueMutationResult(
            queue = mutable,
            currentIndex = currentIndex,
            manualUpNextCount = newManualCount,
            removedQueueIndex = removedIdx,
            insertedQueueIndex = insertAt
        )
    }

    fun addToQueueEnd(
        queue: List<TrackEntity>,
        currentIndex: Int,
        manualUpNextCount: Int,
        track: TrackEntity
    ): QueueMutationResult {
        if (queue.isEmpty()) {
            return QueueMutationResult(
                queue = listOf(track),
                currentIndex = -1,
                manualUpNextCount = 1,
                insertedQueueIndex = 0
            )
        }
        val anchorStart = if (currentIndex >= 0) currentIndex + 1 else 0
        val mutable = queue.toMutableList()
        val clampedManual = manualUpNextCount.coerceIn(0, (mutable.size - anchorStart).coerceAtLeast(0))
        val manualEnd = anchorStart + clampedManual

        // Si ya está dentro del bloque manual prioritario, respetar su posición actual sin duplicar
        val inManual = (anchorStart until manualEnd).any { mutable[it].uri == track.uri }
        if (inManual) {
            return QueueMutationResult(
                queue = mutable,
                currentIndex = currentIndex,
                manualUpNextCount = clampedManual
            )
        }

        // Si estaba más abajo en el contexto, promoverlo al final del bloque manual
        var removedIdx: Int? = null
        val inContextIdx = (manualEnd until mutable.size).firstOrNull { mutable[it].uri == track.uri }
        if (inContextIdx != null) {
            mutable.removeAt(inContextIdx)
            removedIdx = inContextIdx
        }

        val insertAt = (anchorStart + clampedManual).coerceIn(0, mutable.size)
        mutable.add(insertAt, track)

        return QueueMutationResult(
            queue = mutable,
            currentIndex = currentIndex,
            manualUpNextCount = clampedManual + 1,
            removedQueueIndex = removedIdx,
            insertedQueueIndex = insertAt
        )
    }

    fun moveUpcoming(
        queue: List<TrackEntity>,
        currentIndex: Int,
        manualUpNextCount: Int,
        fromUpcomingIdx: Int,
        toUpcomingIdx: Int
    ): QueueMutationResult {
        if (queue.isEmpty()) return QueueMutationResult(queue, currentIndex, 0)
        val anchorStart = if (currentIndex >= 0) currentIndex + 1 else 0
        val upcomingLen = queue.size - anchorStart
        if (upcomingLen <= 1 ||
            fromUpcomingIdx !in 0 until upcomingLen ||
            toUpcomingIdx !in 0 until upcomingLen ||
            fromUpcomingIdx == toUpcomingIdx
        ) {
            return QueueMutationResult(queue, currentIndex, manualUpNextCount.coerceIn(0, upcomingLen))
        }

        val mutable = queue.toMutableList()
        val fromQueueIdx = anchorStart + fromUpcomingIdx
        val toQueueIdx = anchorStart + toUpcomingIdx
        val item = mutable.removeAt(fromQueueIdx)
        mutable.add(toQueueIdx, item)

        var newManual = manualUpNextCount.coerceIn(0, upcomingLen)
        if (fromUpcomingIdx < newManual && toUpcomingIdx >= newManual) {
            newManual = (newManual - 1).coerceAtLeast(0)
        } else if (fromUpcomingIdx >= newManual && toUpcomingIdx < newManual) {
            newManual = (newManual + 1).coerceAtMost(upcomingLen)
        }

        return QueueMutationResult(
            queue = mutable,
            currentIndex = currentIndex,
            manualUpNextCount = newManual,
            movedFromQueueIndex = fromQueueIdx,
            movedToQueueIndex = toQueueIdx
        )
    }

    fun removeUpcoming(
        queue: List<TrackEntity>,
        currentIndex: Int,
        manualUpNextCount: Int,
        upcomingIdx: Int
    ): QueueMutationResult {
        if (queue.isEmpty()) return QueueMutationResult(queue, currentIndex, 0)
        val anchorStart = if (currentIndex >= 0) currentIndex + 1 else 0
        val targetQueueIdx = anchorStart + upcomingIdx
        if (targetQueueIdx !in anchorStart until queue.size) {
            return QueueMutationResult(queue, currentIndex, manualUpNextCount.coerceAtLeast(0))
        }
        val mutable = queue.toMutableList()
        mutable.removeAt(targetQueueIdx)
        val newManual = if (upcomingIdx < manualUpNextCount) {
            (manualUpNextCount - 1).coerceAtLeast(0)
        } else {
            manualUpNextCount.coerceIn(0, (mutable.size - anchorStart).coerceAtLeast(0))
        }
        return QueueMutationResult(
            queue = mutable,
            currentIndex = currentIndex,
            manualUpNextCount = newManual,
            removedQueueIndex = targetQueueIdx
        )
    }

    fun clearManualUpNext(
        queue: List<TrackEntity>,
        currentIndex: Int,
        manualUpNextCount: Int
    ): QueueMutationResult {
        if (queue.isEmpty() || manualUpNextCount <= 0) {
            return QueueMutationResult(queue, currentIndex, 0)
        }
        val anchorStart = if (currentIndex >= 0) currentIndex + 1 else 0
        val countToRemove = manualUpNextCount.coerceAtMost((queue.size - anchorStart).coerceAtLeast(0))
        if (countToRemove <= 0) {
            return QueueMutationResult(queue, currentIndex, 0)
        }
        val mutable = queue.toMutableList()
        repeat(countToRemove) {
            mutable.removeAt(anchorStart)
        }
        return QueueMutationResult(
            queue = mutable,
            currentIndex = currentIndex,
            manualUpNextCount = 0
        )
    }
}
