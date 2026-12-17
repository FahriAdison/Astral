package com.fahriadison.astral.core.audio

import com.fahriadison.astral.core.model.QueueEntry
import com.fahriadison.astral.core.model.QueueTier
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

data class RemovedQueueEntry(
    val entryId: String,
    val track: Track,
    val tier: QueueTier,
    val originalIndex: Int,
)

data class QueueRemoveResult(
    val snapshot: QueueSnapshot,
    val removedActiveTrack: Boolean,
    val removedEntry: RemovedQueueEntry? = null,
)

data class QueueMutationResult(
    val snapshot: QueueSnapshot,
    val insertedAt: Int,
    val insertedCount: Int,
)

/**
 * Pure deterministic 3-tier queue state machine managing hand-queued tracks (USER_QUEUE),
 * source context tracks (CONTEXT), and radio/autoplay tracks (AUTOPLAY) with restorable shuffle.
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
        autoplayTracks: List<Track> = emptyList(),
    ): QueueSnapshot {
        val targetShuffle = shuffle ?: state.isShuffled
        if (tracks.isEmpty() && autoplayTracks.isEmpty()) {
            state = state.copy(
                originalOrder = emptyList(),
                activeQueue = emptyList(),
                currentIndex = -1,
                isShuffled = targetShuffle,
                sourceLabel = sourceLabel,
            )
            return state
        }

        val contextEntries = tracks.map {
            QueueEntry(entryId = idGenerator(), track = it, tier = QueueTier.CONTEXT)
        }
        val autoplayEntries = autoplayTracks.map {
            QueueEntry(entryId = idGenerator(), track = it, tier = QueueTier.AUTOPLAY)
        }
        val combinedOriginal = contextEntries + autoplayEntries
        val safeStart = startIndex.coerceIn(0, combinedOriginal.lastIndex)

        state = if (targetShuffle) {
            val anchor = combinedOriginal[safeStart]
            val remainingContext = contextEntries
                .filterNot { it.entryId == anchor.entryId }
                .shuffled(random)
            val remainingAutoplay = autoplayEntries
                .filterNot { it.entryId == anchor.entryId }
                .shuffled(random)
            state.copy(
                originalOrder = combinedOriginal,
                activeQueue = listOf(anchor) + remainingContext + remainingAutoplay,
                currentIndex = 0,
                isShuffled = true,
                sourceLabel = sourceLabel,
            )
        } else {
            state.copy(
                originalOrder = combinedOriginal,
                activeQueue = combinedOriginal,
                currentIndex = safeStart,
                isShuffled = false,
                sourceLabel = sourceLabel,
            )
        }
        return state
    }

    fun playNext(tracks: List<Track>): QueueSnapshot = playNextWithInsertion(tracks).snapshot

    fun playNextWithInsertion(tracks: List<Track>): QueueMutationResult {
        if (tracks.isEmpty()) {
            return QueueMutationResult(state, insertedAt = 0, insertedCount = 0)
        }
        if (state.activeQueue.isEmpty() || state.currentIndex !in state.activeQueue.indices) {
            val snap = setQueue(tracks, 0, state.sourceLabel)
            return QueueMutationResult(snap, insertedAt = 0, insertedCount = tracks.size)
        }

        val newEntries = tracks.map {
            QueueEntry(entryId = idGenerator(), track = it, tier = QueueTier.USER_QUEUE)
        }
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
        return QueueMutationResult(state, insertedAt = insertIndex, insertedCount = newEntries.size)
    }

    fun addToQueue(tracks: List<Track>): QueueSnapshot = addToQueueWithInsertion(tracks).snapshot

    fun addToQueueWithInsertion(tracks: List<Track>): QueueMutationResult {
        if (tracks.isEmpty()) {
            return QueueMutationResult(state, insertedAt = 0, insertedCount = 0)
        }
        if (state.activeQueue.isEmpty() || state.currentIndex !in state.activeQueue.indices) {
            val snap = setQueue(tracks, 0, state.sourceLabel)
            return QueueMutationResult(snap, insertedAt = 0, insertedCount = tracks.size)
        }

        val newEntries = tracks.map {
            QueueEntry(entryId = idGenerator(), track = it, tier = QueueTier.USER_QUEUE)
        }
        var insertIndex = (state.currentIndex + 1).coerceIn(0, state.activeQueue.size)
        while (
            insertIndex < state.activeQueue.size &&
            state.activeQueue[insertIndex].tier == QueueTier.USER_QUEUE
        ) {
            insertIndex++
        }
        val updatedActive = state.activeQueue.toMutableList().apply {
            addAll(insertIndex, newEntries)
        }

        val activeId = state.activeQueue[state.currentIndex].entryId
        val origIndex = state.originalOrder.indexOfFirst { it.entryId == activeId }
        val updatedOriginal = state.originalOrder.toMutableList().apply {
            var target = if (origIndex >= 0) (origIndex + 1).coerceIn(0, size) else size
            while (target < size && this[target].tier == QueueTier.USER_QUEUE) {
                target++
            }
            addAll(target, newEntries)
        }

        state = state.copy(
            originalOrder = updatedOriginal,
            activeQueue = updatedActive,
        )
        return QueueMutationResult(state, insertedAt = insertIndex, insertedCount = newEntries.size)
    }

    fun appendAutoplayWithInsertion(tracks: List<Track>): QueueMutationResult {
        if (tracks.isEmpty()) {
            return QueueMutationResult(state, insertedAt = state.activeQueue.size, insertedCount = 0)
        }
        if (state.activeQueue.isEmpty()) {
            val entries = tracks.map {
                QueueEntry(entryId = idGenerator(), track = it, tier = QueueTier.AUTOPLAY)
            }
            state = state.copy(
                originalOrder = entries,
                activeQueue = entries,
                currentIndex = 0,
            )
            return QueueMutationResult(state, insertedAt = 0, insertedCount = entries.size)
        }

        val upcomingTrackIds = state.activeQueue
            .drop(state.currentIndex.coerceAtLeast(0))
            .mapTo(HashSet()) { it.track.id }
        val newEntries = tracks
            .filter { it.id !in upcomingTrackIds }
            .distinctBy { it.id }
            .map { QueueEntry(entryId = idGenerator(), track = it, tier = QueueTier.AUTOPLAY) }
        if (newEntries.isEmpty()) {
            return QueueMutationResult(state, insertedAt = state.activeQueue.size, insertedCount = 0)
        }

        val insertAt = state.activeQueue.size
        state = state.copy(
            originalOrder = state.originalOrder + newEntries,
            activeQueue = state.activeQueue + newEntries,
        )
        return QueueMutationResult(state, insertedAt = insertAt, insertedCount = newEntries.size)
    }

    /**
     * Replaces leftover context/autoplay items after [currentIndex] with radio [QueueTier.AUTOPLAY]
     * tracks while keeping history, the active track, and any hand-queued [QueueTier.USER_QUEUE] entries.
     */
    fun replaceUpcomingWithRadio(
        expectedTrackId: String,
        radioTracks: List<Track>,
        sourceLabel: String,
    ): QueueSnapshot {
        if (state.activeQueue.isEmpty() || state.currentIndex !in state.activeQueue.indices) {
            return state
        }
        val activeEntry = state.activeQueue[state.currentIndex]
        if (activeEntry.track.id != expectedTrackId) {
            return state
        }
        val pastAndCurrent = state.activeQueue.subList(0, state.currentIndex + 1).toList()
        val upcomingUserQueue = state.activeQueue
            .drop(state.currentIndex + 1)
            .filter { it.tier == QueueTier.USER_QUEUE }
        val blockedIds = HashSet<String>().apply {
            add(activeEntry.track.id)
            upcomingUserQueue.forEach { add(it.track.id) }
        }
        val radioEntries = radioTracks
            .filter { it.id !in blockedIds }
            .distinctBy { it.id }
            .map { QueueEntry(entryId = idGenerator(), track = it, tier = QueueTier.AUTOPLAY) }
        if (radioEntries.isEmpty()) {
            return state
        }

        val newOriginal = pastAndCurrent + upcomingUserQueue + radioEntries
        val newActive = if (state.isShuffled) {
            pastAndCurrent + upcomingUserQueue + radioEntries.shuffled(random)
        } else {
            newOriginal
        }
        state = state.copy(
            originalOrder = newOriginal,
            activeQueue = newActive,
            currentIndex = pastAndCurrent.lastIndex,
            sourceLabel = sourceLabel,
        )
        return state
    }

    fun reorder(fromIndex: Int, toIndex: Int): QueueSnapshot {
        if (fromIndex !in state.activeQueue.indices || toIndex !in state.activeQueue.indices || fromIndex == toIndex) {
            return state
        }

        val mutableActive = state.activeQueue.toMutableList()
        var moved = mutableActive.removeAt(fromIndex)
        // Tier is derived purely from the destination zone, regardless of drag direction,
        // so shuffle-restore stays consistent with what the user sees.
        val destinationTier = mutableActive.getOrNull(toIndex)?.tier
            ?: mutableActive.lastOrNull()?.tier
            ?: moved.tier
        if (moved.tier != destinationTier) {
            moved = moved.copy(tier = destinationTier)
        }
        mutableActive.add(toIndex, moved)

        val updatedIndex = when {
            state.currentIndex == fromIndex -> toIndex
            fromIndex < state.currentIndex && toIndex >= state.currentIndex -> state.currentIndex - 1
            fromIndex > state.currentIndex && toIndex <= state.currentIndex -> state.currentIndex + 1
            else -> state.currentIndex
        }

        val updatedOriginal = if (!state.isShuffled) {
            mutableActive.toList()
        } else if (moved.tier == QueueTier.USER_QUEUE) {
            // Sync the hand-queued order in `originalOrder` for both drag directions.
            syncHandQueuedOrderInOriginal(
                original = state.originalOrder,
                active = mutableActive,
                activeIndex = updatedIndex,
                movedEntry = moved,
            )
        } else {
            state.originalOrder.map { entry ->
                if (entry.entryId == moved.entryId) moved else entry
            }
        }

        state = state.copy(
            originalOrder = updatedOriginal,
            activeQueue = mutableActive,
            currentIndex = updatedIndex,
        )
        return state
    }

    private fun syncHandQueuedOrderInOriginal(
        original: List<QueueEntry>,
        active: List<QueueEntry>,
        activeIndex: Int,
        movedEntry: QueueEntry,
    ): List<QueueEntry> {
        val activeUserBlock = active
            .drop((activeIndex + 1).coerceAtLeast(0))
            .takeWhile { it.tier == QueueTier.USER_QUEUE }
        if (activeUserBlock.isEmpty()) return original

        val blockIds = activeUserBlock.mapTo(HashSet()) { it.entryId }
        val currentId = active.getOrNull(activeIndex)?.entryId
        val cleaned = original.filterNot { it.entryId in blockIds || it.entryId == movedEntry.entryId }.toMutableList()
        val anchorOrigIdx = currentId?.let { id -> cleaned.indexOfFirst { it.entryId == id } } ?: -1
        val insertAt = if (anchorOrigIdx >= 0) anchorOrigIdx + 1 else 0
        cleaned.addAll(insertAt, activeUserBlock)
        return cleaned
    }

    fun removeAt(index: Int): QueueRemoveResult {
        if (index !in state.activeQueue.indices) {
            return QueueRemoveResult(snapshot = state, removedActiveTrack = false, removedEntry = null)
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
        return QueueRemoveResult(
            snapshot = state,
            removedActiveTrack = removedActive,
            removedEntry = RemovedQueueEntry(
                entryId = removed.entryId,
                track = removed.track,
                tier = removed.tier,
                originalIndex = index,
            ),
        )
    }

    fun restoreEntry(removed: RemovedQueueEntry): QueueMutationResult {
        if (state.activeQueue.any { it.entryId == removed.entryId }) {
            return QueueMutationResult(state, insertedAt = -1, insertedCount = 0)
        }

        val targetActiveIdx = removed.originalIndex.coerceIn(0, state.activeQueue.size)
        val restoredEntry = QueueEntry(
            entryId = removed.entryId,
            track = removed.track,
            tier = removed.tier,
        )
        val mutableActive = state.activeQueue.toMutableList().apply {
            add(targetActiveIdx, restoredEntry)
        }
        val nextCurrentIndex = when {
            state.activeQueue.isEmpty() -> 0
            state.currentIndex < 0 -> 0
            targetActiveIdx <= state.currentIndex -> state.currentIndex + 1
            else -> state.currentIndex
        }

        val updatedOriginal = if (!state.isShuffled) {
            mutableActive.toList()
        } else {
            val mutableOrig = state.originalOrder.toMutableList()
            val prevEntry = mutableActive.getOrNull(targetActiveIdx - 1)
            val nextEntry = mutableActive.getOrNull(targetActiveIdx + 1)
            val prevOrigIdx = prevEntry?.let { p -> mutableOrig.indexOfFirst { it.entryId == p.entryId } } ?: -1
            val nextOrigIdx = nextEntry?.let { n -> mutableOrig.indexOfFirst { it.entryId == n.entryId } } ?: -1

            val insertOrigIdx = when {
                removed.tier == QueueTier.USER_QUEUE && prevOrigIdx >= 0 -> prevOrigIdx + 1
                removed.tier == QueueTier.USER_QUEUE && nextOrigIdx >= 0 -> nextOrigIdx
                prevEntry?.tier == removed.tier && prevOrigIdx >= 0 -> prevOrigIdx + 1
                nextEntry?.tier == removed.tier && nextOrigIdx >= 0 -> nextOrigIdx
                removed.tier == QueueTier.CONTEXT -> {
                    val firstAutoplay = mutableOrig.indexOfFirst { it.tier == QueueTier.AUTOPLAY }
                    if (firstAutoplay >= 0) firstAutoplay else mutableOrig.size
                }
                else -> mutableOrig.size
            }.coerceIn(0, mutableOrig.size)

            mutableOrig.add(insertOrigIdx, restoredEntry)
            mutableOrig.toList()
        }

        state = state.copy(
            originalOrder = updatedOriginal,
            activeQueue = mutableActive,
            currentIndex = nextCurrentIndex,
        )
        return QueueMutationResult(state, insertedAt = targetActiveIdx, insertedCount = 1)
    }

    fun removeByEntryId(entryId: String): QueueRemoveResult {
        val index = state.activeQueue.indexOfFirst { it.entryId == entryId }
        if (index < 0) {
            return QueueRemoveResult(snapshot = state, removedActiveTrack = false, removedEntry = null)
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
                val userQueue = state.originalOrder.filter { it.tier == QueueTier.USER_QUEUE }
                val shuffledContext = state.originalOrder
                    .filter { it.tier == QueueTier.CONTEXT }
                    .shuffled(random)
                val shuffledAutoplay = state.originalOrder
                    .filter { it.tier == QueueTier.AUTOPLAY }
                    .shuffled(random)
                state.copy(
                    activeQueue = userQueue + shuffledContext + shuffledAutoplay,
                    currentIndex = 0,
                    isShuffled = true,
                )
            } else {
                val safeCurrentIdx = state.currentIndex.coerceIn(0, state.activeQueue.lastIndex)
                val pastUserQueue = state.activeQueue
                    .subList(0, safeCurrentIdx)
                    .filter { it.tier == QueueTier.USER_QUEUE }
                val upcomingUserQueue = state.activeQueue
                    .subList(safeCurrentIdx + 1, state.activeQueue.size)
                    .filter { it.tier == QueueTier.USER_QUEUE }
                val shuffledContext = state.activeQueue
                    .filter { it.entryId != currentEntry.entryId && it.tier == QueueTier.CONTEXT }
                    .shuffled(random)
                val shuffledAutoplay = state.activeQueue
                    .filter { it.entryId != currentEntry.entryId && it.tier == QueueTier.AUTOPLAY }
                    .shuffled(random)
                val rebuilt = pastUserQueue + currentEntry + upcomingUserQueue + shuffledContext + shuffledAutoplay
                state.copy(
                    activeQueue = rebuilt,
                    currentIndex = pastUserQueue.size,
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
        activeTiers: List<QueueTier> = emptyList(),
        originalTiers: List<QueueTier> = emptyList(),
    ): QueueSnapshot {
        if (activeTracks.isEmpty()) {
            state = QueueSnapshot(isShuffled = isShuffled, repeatMode = repeatMode, sourceLabel = sourceLabel)
            return state
        }

        val activeEntries = activeTracks.mapIndexed { idx, track ->
            QueueEntry(
                entryId = idGenerator(),
                track = track,
                tier = activeTiers.getOrElse(idx) { QueueTier.CONTEXT },
            )
        }
        val originalEntries = if (!isShuffled || originalTracks.isEmpty()) {
            activeEntries
        } else {
            val poolByTrackAndTier = activeEntries
                .groupBy { it.track.id to it.tier }
                .mapValues { it.value.toMutableList() }
            val fallbackPoolByTrackId = activeEntries
                .groupBy { it.track.id }
                .mapValues { it.value.toMutableList() }

            val mapped = originalTracks.mapIndexed { idx, track ->
                val tier = originalTiers.getOrElse(idx) { QueueTier.CONTEXT }
                val matched = poolByTrackAndTier[track.id to tier]?.removeFirstOrNull()?.also { picked ->
                    fallbackPoolByTrackId[track.id]?.remove(picked)
                } ?: fallbackPoolByTrackId[track.id]?.removeFirstOrNull()?.also { picked ->
                    poolByTrackAndTier[track.id to picked.tier]?.remove(picked)
                }
                matched ?: QueueEntry(entryId = idGenerator(), track = track, tier = tier)
            }
            val usedIds = mapped.mapTo(HashSet()) { it.entryId }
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
