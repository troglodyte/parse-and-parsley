package com.recipeapp.app

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Another app's file provider can fail in any way it likes; that must read as "no file", never crash this app. */
@RunWith(RobolectricTestRunner::class)
class ReadPickedTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test fun readsTheNameAndBytesOfAForeignFile() {
        register<GoodProvider>("other.good")
        val file = assertNotNull(readPicked(context, Uri.parse("content://other.good/1")))
        assertEquals("soup.md", file.name)
        assertEquals("# Soup", file.bytes.decodeToString())
    }

    @Test fun aFileWeMayNotReadIsRefused() {
        register<DeniedProvider>("other.denied")
        assertNull(readPicked(context, Uri.parse("content://other.denied/1")))
    }

    @Test fun aFileThatIsGoneIsRefused() {
        register<GoneProvider>("other.gone")
        assertNull(readPicked(context, Uri.parse("content://other.gone/1")))
    }

    private inline fun <reified T : ContentProvider> register(authority: String) {
        val info = ProviderInfo().apply { this.authority = authority; packageName = "com.other"; name = T::class.java.name }
        shadowOf(context.packageManager).addOrUpdateProvider(info)
        Robolectric.buildContentProvider(T::class.java).create(info)
    }
}

open class GoodProvider : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor? =
        MatrixCursor(arrayOf("_display_name")).apply { addRow(arrayOf("soup.md")) }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? =
        ParcelFileDescriptor.open(File.createTempFile("soup", ".md").apply { writeText("# Soup"); deleteOnExit() }, ParcelFileDescriptor.MODE_READ_ONLY)
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
}

class DeniedProvider : GoodProvider() {
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor? =
        throw SecurityException("no access to $uri")
}

class GoneProvider : GoodProvider() {
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? = throw java.io.FileNotFoundException("$uri")
}
