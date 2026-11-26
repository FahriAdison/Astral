package com.fahriadison.astral

import com.fahriadison.astral.core.model.Track
import com.fahriadison.astral.core.source.FolderIndexer
import org.junit.Assert.assertEquals
import org.junit.Test

class FolderIndexerTest {

    private val indexer = FolderIndexer()

    @Test
    fun buildTree_buildsHierarchyAndRecursiveCounts() {
        val tracks = listOf(
            sampleTrack("1", "/storage/emulated/0/Music/Rock/FLAC"),
            sampleTrack("2", "/storage/emulated/0/Music/Rock/FLAC"),
            sampleTrack("3", "/storage/emulated/0/Download"),
        )

        val roots = indexer.buildTree(tracks, collapseSingleChild = false)

        assertEquals(listOf("Download", "Music"), roots.map { it.name })
        assertEquals(1, roots[0].totalTrackCount)
        assertEquals(2, roots[1].totalTrackCount)
        assertEquals("Rock", roots[1].childFolders.single().name)
        assertEquals("FLAC", roots[1].childFolders.single().childFolders.single().name)
        assertEquals(2, roots[1].childFolders.single().childFolders.single().directTrackCount)
    }

    @Test
    fun buildTree_keepsSingleLeafFolderVisible() {
        val tracks = listOf(
            sampleTrack("1", "/storage/emulated/0/Music"),
            sampleTrack("2", "/storage/emulated/0/Music"),
        )

        val roots = indexer.buildTree(tracks, collapseSingleChild = false)

        assertEquals(1, roots.size)
        assertEquals("Music", roots.single().name)
        assertEquals(2, roots.single().directTrackCount)
        assertEquals(2, roots.single().totalTrackCount)
    }

    @Test
    fun buildTree_collapsesIntermediateSingleChildChainWhenRequested() {
        val tracks = listOf(
            sampleTrack("1", "/storage/emulated/0/Music/Rock/FLAC"),
            sampleTrack("2", "/storage/emulated/0/Download"),
        )

        val roots = indexer.buildTree(tracks, collapseSingleChild = true)

        assertEquals(listOf("Download", "Music / Rock / FLAC"), roots.map { it.name })
        assertEquals("/storage/emulated/0/Music/Rock/FLAC", roots[1].path)
    }

    private fun sampleTrack(id: String, folderPath: String): Track {
        return Track(
            id = id,
            sourceId = "local:mediastore",
            uri = "content://media/external/audio/media/$id",
            title = "Track $id",
            artist = "Artist",
            album = "Album",
            albumId = "1",
            durationMs = 180_000L,
            folderPath = folderPath,
        )
    }
}
