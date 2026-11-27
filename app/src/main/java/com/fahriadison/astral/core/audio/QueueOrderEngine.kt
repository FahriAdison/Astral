package com.fahriadison.astral.core.audio

import com.fahriadison.astral.core.model.QueueEntry
import com.fahriadison.astral.core.model.RepeatMode
import com.fahriadison.astral.core.model.Track
import java.util.UUID
import kotlin.random.Random

data class QueueSnapshot(
    val originalOrder: List<QueueEntry> = emptyList(),
    val activeQueue: List<QueueEntry> = emptyList(),
    val currentIndex: Int = -1,
    val isShuffled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val sourceLabel: String = "LIBRARY",
) {
    val currentEntry: QueueEntry?
        get() = activeQueue.getOrNull(currentIndex)
}

data class QueueRemoveResult(
    val snapshot: QueueSnapshot,
    val removedActiveTrack: Boolean,
)

/**
 * Pure deterministic queue state machine managing independent shuffle order,
 * linear drag-and-drop reorder, Play Next insertion, and repeat modes.
 */
class QueueOrderEngine(
    private val random: Random = Random.Default,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {
    private var state = QueueSnapshot()

    fun currentSnapshot(): QueueSnapshot = state

    fun setQueue(
        tracks: List<Track>,
        startIndex: Int,
        sourceLabel: String = state.sourceLabel,
        shuffle: Boolean? = null,
    ): QueueSnapshot {
        val targetShuffle = shuffle ?: state.isShuffled
        if (tracks.isEmpty()) {
            state = state.copy(
                originalOrder = emptyList(),
                activeQueue = emptyList(),
                currentIndex = -1,
                isShuffled = targetShuffle,
                sourceLabel = sourceLabel,
            )
            return state
        }

        val entries = tracks.map { QueueEntry(entryId = idGenerator(), track = it) }
        val safeStart = startIndex.coerceIn(0, entries.lastIndex)

        state = if (targetShuffle) {
            val anchor = entries[safeStart]
            val remaining = entries.filterIndexed { idx, _ -> idx != safeStart }.shuffled(random)
            state.copy(
                originalOrder = entries,
                activeQueue = listOf(anchor) + remaining,
                currentIndex = 0,
                isShuffled = true,
                sourceLabel = sourceLabel,
            )
        } else {
            state.copy(
                originalOrder = entries,
                activeQueue = entries,
                currentIndex = safeStart,
                isShuffled = false,
                sourceLabel = sourceLabel,
            )
        }
        return state
    }

    fun playNext(tracks: List<Track>): QueueSnapshot {
        if (tracks.isEmpty()) return state
        if (state.activeQueue.isEmpty() || state.currentIndex !in state.activeQueue.indices) {
            return setQueue(tracks, 0, state.sourceLabel)
        }

        val newEntries = tracks.map { QueueEntry(entryId = idGenerator(), track = it) }
        val insertIndex = (state.currentIndex + 1).coerceIn(0, state.activeQueue.size)
        val updatedActive = state.activeQueue.toMutableList().apply {
            addAll(insertIndex, newEntries)
        }

        val activeId = state.activeQueue[state.currentIndex].entryId
        val origIndex = state.originalOrder.indexOfFirst { it.entryId == activeId }
        val updatedOriginal = state.originalOrder.toMutableList().apply {
            val target = if (origIndex >= 0) origIndex + 1 else size
            addAll(target, newEntries)
        }

        state = state.copy(
            originalOrder = updatedOriginal,
            activeQueue = updatedActive,
        )
        return state
    }

    fun addToQueue(tracks: List<Track>): QueueSnapshot {
        if (tracks.isEmpty()) return state
        if (state.activeQueue.isEmpty()) {
            return setQueue(tracks, 0, state.sourceLabel)
        }

        val newEntries = tracks.map { QueueEntry(entryId = idGenerator(), track = it) }
        state = state.copy(
            originalOrder = state.originalOrder + newEntries,
            activeQueue = state.activeQueue + newEntries,
        )
        return state
    }

    fun reorder(fromIndex: Int, toIndex: Int): QueueSnapshot {
        if (fromIndex !in state.activeQueue.indices || toIndex !in state.activeQueue.indices || fromIndex == toIndex) {
            return state
        }

        val mutableActive = state.activeQueue.toMutableList()
        val moved = mutableActive.removeAt(fromIndex)
        mutableActive.add(toIndex, moved)

        val updatedIndex = when {
            state.currentIndex == fromIndex -> toIndex
            fromIndex < state.currentIndex && toIndex >= state.currentIndex -> state.currentIndex - 1
            fromIndex > state.currentIndex && toIndex <= state.currentIndex -> state.currentIndex + 1
            else -> state.currentIndex
        }

        val updatedOriginal = if (state.isShuffled) state.originalOrder else mutableActive.toList()

        state = state.copy(
            originalOrder = updatedOriginal,
            activeQueue = mutableActive,
            currentIndex = updatedIndex,
        )
        return state
    }

    fun removeAt(index: Int): QueueRemoveResult {
        if (index !in state.activeQueue.indices) {
            return QueueRemoveResult(snapshot = state, removedActiveTrack = false)
        }

        val mutableActive = state.activeQueue.toMutableList()
        val removed = mutableActive.removeAt(index)
        val updatedOriginal = state.originalOrder.filterNot { it.entryId == removed.entryId }

        val removedActive = index == state.currentIndex
        val nextIndex = when {
            mutableActive.isEmpty() -> -1
            index < state.currentIndex -> state.currentIndex - 1
            index == state.currentIndex -> index.coerceAtMost(mutableActive.lastIndex)
            else -> state.currentIndex
        }

        state = state.copy(
            originalOrder = updatedOriginal,
            activeQueue = mutableActive,
            currentIndex = nextIndex,
        )
        return QueueRemoveResult(snapshot = state, removedActiveTrack = removedActive)
    }

    fun removeByEntryId(entryId: String): QueueRemoveResult {
        val index = state.activeQueue.indexOfFirst { it.entryId == entryId }
        if (index < 0) {
            return QueueRemoveResult(snapshot = state, removedActiveTrack = false)
        }
        return removeAt(index)
    }

    fun clear(): QueueSnapshot {
        state = state.copy(
            originalOrder = emptyList(),
            activeQueue = emptyList(),
            currentIndex = -1,
        )
        return state
    }

    fun toggleShuffle(): QueueSnapshot = setShuffleEnabled(!state.isShuffled)

    fun setShuffleEnabled(enabled: Boolean): QueueSnapshot {
        if (enabled == state.isShuffled) return state
        if (state.activeQueue.isEmpty()) {
            state = state.copy(isShuffled = enabled)
            return state
        }

        state = if (enabled) {
            val currentEntry = state.currentEntry
            if (currentEntry == null) {
                state.copy(
                    activeQueue = state.originalOrder.shuffled(random),
                    currentIndex = 0,
                    isShuffled = true,
                )
            } else {
                val others = state.activeQueue.filterNot { it.entryId == currentEntry.entryId }.shuffled(random)
                state.copy(
                    activeQueue = listOf(currentEntry) + others,
                    currentIndex = 0,
                    isShuffled = true,
                )
            }
        } else {
            val currentId = state.currentEntry?.entryId
            val restoredOrder = state.originalOrder.ifEmpty { state.activeQueue }
            val restoredIndex = if (currentId != null) {
                restoredOrder.indexOfFirst { it.entryId == currentId }.takeIf { it >= 0 } ?: 0
            } else {
                0
            }
            state.copy(
                activeQueue = restoredOrder,
                currentIndex = if (restoredOrder.isEmpty()) -1 else restoredIndex,
                isShuffled = false,
            )
        }
        return state
    }

    fun cycleRepeatMode(): QueueSnapshot = setRepeatMode(state.repeatMode.next())

    fun setRepeatMode(mode: RepeatMode): QueueSnapshot {
        state = state.copy(repeatMode = mode)
        return state
    }

    fun setCurrentIndex(index: Int): QueueSnapshot {
        if (state.activeQueue.isEmpty()) {
            state = state.copy(currentIndex = -1)
        } else if (index in state.activeQueue.indices) {
            state = state.copy(currentIndex = index)
        }
        return state
    }

    fun updateTracksMetadata(tracksById: Map<String, Track>): QueueSnapshot {
        if (tracksById.isEmpty() || state.activeQueue.isEmpty()) return state
        var changed = false
        val updatedActive = state.activeQueue.map { entry ->
            val fresh = tracksById[entry.track.id]
            if (fresh != null && fresh != entry.track) {
                changed = true
                entry.copy(track = fresh)
            } else {
                entry
            }
        }
        if (!changed) return state
        val updatedOriginal = state.originalOrder.map { entry ->
            val fresh = tracksById[entry.track.id]
            if (fresh != null && fresh != entry.track) entry.copy(track = fresh) else entry
        }
        state = state.copy(originalOrder = updatedOriginal, activeQueue = updatedActive)
        return state
    }

    fun reconcileWithLibrary(tracksById: Map<String, Track>): QueueRemoveResult {
        if (state.activeQueue.isEmpty()) {
            return QueueRemoveResult(snapshot = state, removedActiveTrack = false)
        }
        val oldActiveId = state.currentEntry?.entryId
        var mutated = false

        val updatedActive = ArrayList<QueueEntry>(state.activeQueue.size)
        for (entry in state.activeQueue) {
            val fresh = tracksById[entry.track.id]
            if (fresh == null) {
                if (entry.track.isYouTubeMusic) {
                    updatedActive.add(entry)
                } else {
                    mutated = true
                }
            } else if (fresh != entry.track) {
                mutated = true
                updatedActive.add(entry.copy(track = fresh))
            } else {
                updatedActive.add(entry)
            }
        }

        val updatedOriginal = ArrayList<QueueEntry>(state.originalOrder.size)
        for (entry in state.originalOrder) {
            val fresh = tracksById[entry.track.id]
            if (fresh == null) {
                if (entry.track.isYouTubeMusic) {
                    updatedOriginal.add(entry)
                } else {
                    mutated = true
                }
            } else if (fresh != entry.track) {
                mutated = true
                updatedOriginal.add(entry.copy(track = fresh))
            } else {
                updatedOriginal.add(entry)
            }
        }

        if (!mutated) {
            return QueueRemoveResult(snapshot = state, removedActiveTrack = false)
        }

        val resolvedIndex = if (updatedActive.isEmpty()) {
            -1
        } else if (oldActiveId != null) {
            val preserved = updatedActive.indexOfFirst { it.entryId == oldActiveId }
            if (preserved >= 0) preserved else state.currentIndex.coerceIn(0, updatedActive.lastIndex)
        } else {
            state.currentIndex.coerceIn(0, updatedActive.lastIndex)
        }

        val removedActive = oldActiveId != null && updatedActive.none { it.entryId == oldActiveId }

        state = state.copy(
            originalOrder = updatedOriginal,
            activeQueue = updatedActive,
            currentIndex = resolvedIndex,
        )
        return QueueRemoveResult(snapshot = state, removedActiveTrack = removedActive)
    }

    fun restore(
        activeTracks: List<Track>,
        originalTracks: List<Track>,
        currentIndex: Int,
        isShuffled: Boolean,
        repeatMode: RepeatMode,
        sourceLabel: String,
    ): QueueSnapshot {
        if (activeTracks.isEmpty()) {
            state = QueueSnapshot(isShuffled = isShuffled, repeatMode = repeatMode, sourceLabel = sourceLabel)
            return state
        }

        val activeEntries = activeTracks.map { QueueEntry(entryId = idGenerator(), track = it) }
        val originalEntries = if (!isShuffled || originalTracks.isEmpty()) {
            activeEntries
        } else {
            // Pair matching track IDs to preserve identity across unshuffle after process restart.
            val poolByTrackId = activeEntries.groupBy { it.track.id }.mapValues { it.value.toMutableList() }
            val mapped = originalTracks.map { track ->
                poolByTrackId[track.id]?.removeFirstOrNull()
                    ?: QueueEntry(entryId = idGenerator(), track = track)
            }
            val usedIds = mapped.map { it.entryId }.toHashSet()
            mapped + activeEntries.filterNot { it.entryId in usedIds }
        }

        state = QueueSnapshot(
            originalOrder = originalEntries,
            activeQueue = activeEntries,
            currentIndex = currentIndex.coerceIn(0, activeEntries.lastIndex),
            isShuffled = isShuffled,
            repeatMode = repeatMode,
            sourceLabel = sourceLabel,
        )
        return state
    }
}
