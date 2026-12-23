package com.recipeapp.app

import android.content.ContentProvider
import android.content.Context
import android.content.pm.ProviderInfo
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import com.recipeapp.core.backup.BackupException
import kotlinx.coroutines.runBlocking
import kotlinx.io.writeString
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class AndroidBackupFilesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val document = Uri.parse("content://other.backups/document/1")

    private fun files(uri: Uri = document, maxBytes: Long = 1_000) =
        AndroidBackupFiles(context, createDocument = { uri }, openDocument = { uri }, maxBytes = maxBytes)

    private fun register() {
        val info = ProviderInfo().apply { authority = "other.backups"; packageName = "com.other"; name = BackupProvider::class.java.name }
        shadowOf(context.packageManager).addOrUpdateProvider(info)
        Robolectric.buildContentProvider(BackupProvider::class.java).create(info)
        BackupProvider.file = File.createTempFile("document", ".zip").apply { writeText("zip bytes"); deleteOnExit() }
        BackupProvider.deleted = false
    }

    private fun copies() = File(context.cacheDir, "restore").list()?.toList().orEmpty()

    @Test fun savesStraightIntoTheDocument(): Unit = runBlocking {
        register()
        assertTrue(files().save("b.zip") { it.writeString("new") })
        assertEquals("new", BackupProvider.file.readText())
        assertFalse(BackupProvider.deleted)
    }

    @Test fun aFailedSaveDeletesThePartialDocument(): Unit = runBlocking {
        register()
        assertFailsWith<IOException> { files().save("b.zip") { throw IOException("disk full") } }
        assertTrue(BackupProvider.deleted)
    }

    @Test fun picksACopyThatCloseRemoves(): Unit = runBlocking {
        register()
        val picked = files().pick()!!
        assertEquals("zip bytes", File(picked.path.toString()).readText())
        picked.close()
        assertEquals(emptyList(), copies())
        assertEquals("zip bytes", BackupProvider.file.readText())
    }

    @Test fun aFileOverTheCapIsRefusedAndNotKept(): Unit = runBlocking {
        register()
        assertFailsWith<BackupException> { files(maxBytes = 3).pick() }
        assertEquals(emptyList(), copies())
    }

    @Test fun ourOwnAndNonContentUrisAreRefused(): Unit = runBlocking {
        register()
        for (uri in listOf("file:///data/x.zip", "content://${context.packageName}.fileprovider/x.zip"))
            assertFailsWith<BackupException> { files(Uri.parse(uri)).pick() }
    }

    @Test fun savingToOurOwnOrANonContentUriIsRefusedBeforeAnythingIsWritten(): Unit = runBlocking {
        register()
        val own = File.createTempFile("own", ".db").apply { writeText("precious"); deleteOnExit() }
        for (uri in listOf(Uri.fromFile(own), Uri.parse("content://${context.packageName}.fileprovider/x.zip"))) {
            var wrote = false
            assertFailsWith<BackupException> { files(uri).save("b.zip") { wrote = true } }
            assertFalse(wrote)
        }
        assertEquals("precious", own.readText())
    }
}

class BackupProvider : GoodProvider() {
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        if (method == "android:deleteDocument") deleted = true
        return Bundle()
    }

    companion object {
        lateinit var file: File
        var deleted = false
    }
}
