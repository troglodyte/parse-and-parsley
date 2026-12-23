package com.recipeapp.app.backup

import com.recipeapp.app.DesktopBackupFiles
import kotlinx.coroutines.test.runTest
import kotlinx.io.writeString
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopBackupFilesTest {
    private val dir: File = Files.createTempDirectory("backup-test").toFile()
    private val target = File(dir, "backup.zip")

    private fun files(chosen: File? = target) = DesktopBackupFiles(chooseTarget = { chosen }, chooseBackup = { chosen })

    @Test fun saveReplacesTheTargetAndLeavesNothingElse() = runTest {
        target.writeText("old")
        assertTrue(files().save("x.zip") { it.writeString("new") })
        assertEquals("new", target.readText())
        assertEquals(listOf("backup.zip"), dir.list()!!.toList())
    }

    @Test fun aFailedSaveKeepsTheEarlierBackup() = runTest {
        target.writeText("old")
        assertFailsWith<IOException> {
            files().save("x.zip") { it.writeString("half"); it.flush(); throw IOException("disk full") }
        }
        assertEquals("old", target.readText())
        assertEquals(listOf("backup.zip"), dir.list()!!.toList())
    }

    @Test fun cancellingTheDialogsDoesNothing() = runTest {
        assertFalse(files(null).save("x.zip") { error("not called") })
        assertNull(files(null).pick())
    }

    @Test fun closingAPickedBackupKeepsTheUsersFile() = runTest {
        target.writeText("mine")
        val picked = files().pick()!!
        assertEquals(target.absolutePath, picked.path.toString())
        picked.close()
        assertEquals("mine", target.readText())
    }
}
