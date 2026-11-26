package com.fahriadison.astral.core.source

import com.fahriadison.astral.core.model.FolderNode
import com.fahriadison.astral.core.model.Track

class FolderIndexer {

    private class MutableNode(
        val path: String,
        val name: String,
        var directTrackCount: Int = 0,
        val children: LinkedHashMap<String, MutableNode> = LinkedHashMap(),
    )

    fun buildTree(
        tracks: List<Track>,
        collapseSingleChild: Boolean = false,
    ): List<FolderNode> {
        if (tracks.isEmpty()) return emptyList()

        val countsByPath = LinkedHashMap<String, Int>()
        for (track in tracks) {
            val normalized = AudioFileFilter.normalizePath(track.folderPath)
            if (normalized.isNotEmpty()) {
                countsByPath[normalized] = (countsByPath[normalized] ?: 0) + 1
            }
        }
        if (countsByPath.isEmpty()) return emptyList()

        val allSegments = countsByPath.keys.map { toSegments(it) }
        val commonPrefix = longestCommonPrefix(allSegments)
        val commonPrefixPath = fromSegments(commonPrefix)

        // Keep the common prefix visible as a node when tracks live directly inside it.
        val rootPrefixSegments = if (
            commonPrefix.isNotEmpty() &&
            (countsByPath.containsKey(commonPrefixPath) || countsByPath.size == 1)
        ) {
            commonPrefix.dropLast(1)
        } else {
            commonPrefix
        }

        val roots = LinkedHashMap<String, MutableNode>()

        for ((path, count) in countsByPath) {
            val segments = toSegments(path)
            if (segments.isEmpty()) {
                val rootNode = roots.getOrPut("/") { MutableNode(path = "/", name = "Root") }
                rootNode.directTrackCount += count
                continue
            }
            if (segments.size <= rootPrefixSegments.size) continue

            var currentChildren = roots
            var runningPath = fromSegments(rootPrefixSegments)

            for (idx in rootPrefixSegments.size until segments.size) {
                val segment = segments[idx]
                runningPath = appendSegment(runningPath, segment)
                val node = currentChildren.getOrPut(runningPath) {
                    MutableNode(path = runningPath, name = segment)
                }
                if (idx == segments.lastIndex) {
                    node.directTrackCount += count
                }
                currentChildren = node.children
            }
        }

        return roots.values
            .map { toImmutableNode(it, collapseSingleChild) }
            .sortedBy { it.name.lowercase() }
    }

    private fun toImmutableNode(
        node: MutableNode,
        collapseSingleChild: Boolean,
    ): FolderNode {
        var current = node
        var displayName = current.name

        if (collapseSingleChild) {
            while (current.directTrackCount == 0 && current.children.size == 1) {
                val child = current.children.values.first()
                displayName = "$displayName / ${child.name}"
                current = child
            }
        }

        val childNodes = current.children.values
            .map { toImmutableNode(it, collapseSingleChild) }
            .sortedBy { it.name.lowercase() }

        val totalCount = current.directTrackCount + childNodes.sumOf { it.totalTrackCount }

        return FolderNode(
            path = current.path,
            name = displayName,
            directTrackCount = current.directTrackCount,
            totalTrackCount = totalCount,
            childFolders = childNodes,
        )
    }

    private fun toSegments(path: String): List<String> {
        return path.split('/').filter { it.isNotEmpty() }
    }

    private fun fromSegments(segments: List<String>): String {
        if (segments.isEmpty()) return ""
        return "/" + segments.joinToString("/")
    }

    private fun appendSegment(basePath: String, segment: String): String {
        return if (basePath.isEmpty()) "/$segment" else "$basePath/$segment"
    }

    private fun longestCommonPrefix(paths: List<List<String>>): List<String> {
        if (paths.isEmpty()) return emptyList()
        var prefix = paths.first()
        for (i in 1 until paths.size) {
            val candidate = paths[i]
            val limit = minOf(prefix.size, candidate.size)
            var matched = 0
            while (matched < limit && prefix[matched] == candidate[matched]) {
                matched++
            }
            prefix = prefix.subList(0, matched)
            if (prefix.isEmpty()) break
        }
        return prefix
    }
}
