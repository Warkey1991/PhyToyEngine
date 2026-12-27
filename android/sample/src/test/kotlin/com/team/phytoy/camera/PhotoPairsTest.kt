package com.team.phytoy.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoPairsTest {
    private val edit = PhotoPairs.File("edit", "PT_20261225_184305_000.jpg", legacy = true)
    private val original = PhotoPairs.File("source", "PT_20261225_184305_000_ORIG.jpg", legacy = true)
    private fun pairs(vararg files: PhotoPairs.File) = PhotoPairs.resolve(files.toList())

    @Test fun exactLegacyPairWorksInEitherOrder() {
        assertEquals(mapOf("edit" to "source"), pairs(edit, original))
        assertEquals(pairs(edit, original), pairs(original, edit))
    }

    @Test fun noGuessingForNearbyOrMalformedNames() {
        assertTrue(pairs(edit, original.copy(name = original.name.replace("_000", "_001"))).isEmpty())
        assertTrue(pairs(edit.copy(name = "PT_a.jpg"), original.copy(name = "PT_a_ORIG.jpg")).isEmpty())
        assertTrue(pairs(edit.copy(legacy = false), original).isEmpty())
    }

    @Test fun duplicateNamesStayIndependent() {
        assertTrue(pairs(edit, edit.copy(id = "other"), original).isEmpty())
        assertTrue(pairs(edit, original, original.copy(id = "other")).isEmpty())
    }

    @Test fun explicitLinkOutranksFilenameAndCannotBeShared() {
        val linked = edit.copy(id = "new", name = "different.jpg", originalId = original.id, legacy = false)
        assertEquals(mapOf("new" to "source"), pairs(edit, original, linked))
        assertTrue(pairs(linked, linked.copy(id = "duplicate"), original).isEmpty())
    }

    @Test fun incompleteLinksNeverHideAnotherPhoto() {
        assertTrue(pairs(edit.copy(originalId = "missing"), original).isEmpty())
        assertTrue(pairs(edit.copy(originalId = "source"), original.copy(name = "PT_other.jpg")).isEmpty())
        assertTrue(pairs(original).isEmpty())
        assertTrue(pairs(edit.copy(originalId = "edit")).isEmpty())
    }

    @Test fun cameraCodesUniquelyIdentifyHistoricalStyles() {
        val codes = CameraStyle.entries.map { it.shortCode }
        assertEquals(codes.size, codes.toSet().size)
        assertTrue("PT" !in codes)
    }
}
