// SPDX-License-Identifier: MIT
package moe.keydroid.app

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class GameRepositoryTest {
    @Test fun conflictsRequireTwoEnabledSupportedPatches() {
        val a = PatchEntry("a", "A", PatchKind.TRANSLATION, true, true, "", targetFiles = listOf("Scene.pck", "scene.PCK"))
        val b = PatchEntry("b", "B", PatchKind.FIX, true, true, "", targetFiles = listOf("SCENE.pck"))
        assertEquals(listOf(PatchConflict("a", "A", "b", "B", listOf("Scene.pck"))),
            detectPatchConflicts(listOf(a, b)))
        assertTrue(detectPatchConflicts(listOf(a, b.copy(enabled = false))).isEmpty())
        assertTrue(detectPatchConflicts(listOf(a.copy(supported = false), b)).isEmpty())
    }

    @Test fun formatsFileSizes() {
        assertEquals("0 B", formatByteSize(0))
        assertEquals("1023 B", formatByteSize(1023))
        assertEquals("1 KB", formatByteSize(1024))
        assertEquals("12.4 KB", formatByteSize(12_698))
        assertEquals("256 MB", formatByteSize(256L * 1024 * 1024))
        assertEquals("4.42 GB", formatByteSize(4_745_000_000))
    }

    @Test fun zipEntriesStayRelative() {
        for (bad in listOf("../etc/passwd", "/abs/path", "a/../../x", "a\\..\\b", "C:/x",
            "\\\\server\\share", ".", "", "dir/\u0000file")) assertNull(bad, sanitizeRelativeZipEntry(bad))
        assertEquals("游戏/dat/Scene.pck", sanitizeRelativeZipEntry("./游戏//dat/./Scene.pck"))
        assertEquals("savedata", sanitizeRelativeZipEntry("savedata/"))
    }

    @Test fun backupRoundTripPreservesSaveRootsAndLeavesGameAssetsAlone() {
        val game = Files.createTempDirectory("keydroid-save").toFile()
        try {
            fun seed(path: String, data: String) = game.resolve(path).apply { parentFile!!.mkdirs(); writeText(data) }
            val slot = seed("savedata/0001.sav", "slot")
            val translated = seed("save_chs/0001.sav", "translation")
            val asset = seed("Scene.pck", "original")
            val out = ByteArrayOutputStream()
            assertEquals(2, writeSaveBackup(game, out))
            slot.writeText("newer")
            translated.delete()
            assertEquals(2, restoreSaveBackup(game, out.toByteArray().inputStream()) { error("unexpected flat backup") })
            assertEquals("slot", slot.readText())
            assertEquals("translation", translated.readText())
            assertEquals("original", asset.readText())
        } finally { game.deleteRecursively() }
    }

    @Test fun unsafeArchiveCannotReplaceAnExistingSlotOrEscapeStaging() {
        val game = Files.createTempDirectory("keydroid-restore").toFile()
        try {
            val slot = game.resolve("savedata_rs/save000.sav").apply { parentFile!!.mkdirs(); writeText("original") }
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zip ->
                for (name in listOf("savedata_rs/save000.sav", "../../escape")) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write("replacement".toByteArray())
                    zip.closeEntry()
                }
            }
            assertThrows(IOException::class.java) {
                restoreSaveBackup(game, out.toByteArray().inputStream()) { "savedata_rs" }
            }
            assertEquals("original", slot.readText())
            assertEquals(listOf("savedata_rs"), game.list()!!.toList())
        } finally { game.deleteRecursively() }
    }

    @Test fun rootDotDirectoryEntryInSaveBackupIsHarmlesslySkipped() {
        val game = Files.createTempDirectory("keydroid-dot").toFile()
        try {
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry("./"))
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("savedata/0001.sav"))
                zip.write("data".toByteArray())
                zip.closeEntry()
            }
            assertEquals(1, restoreSaveBackup(game, out.toByteArray().inputStream()) { "savedata" })
            assertEquals("data", game.resolve("savedata/0001.sav").readText())
        } finally { game.deleteRecursively() }
    }
}
