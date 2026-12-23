package com.recipeapp.androidapp

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.recipeapp.app.App
import com.recipeapp.app.createAndroidGraph
import com.recipeapp.app.importing.sharedTextSource
import com.recipeapp.app.importing.ShareIntake
import com.recipeapp.app.importing.sniffedImportSource
import com.recipeapp.app.readPicked
import com.recipeapp.core.importing.ImportSource
import com.recipeapp.app.ActivityResults
import com.recipeapp.app.importing.PageIntake
import com.recipeapp.app.importing.PickResult
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel

class MainActivity : ComponentActivity() {
    // Shares that arrive while the app is open (or that start it) wait here until the UI collects them.
    private val scope = MainScope()
    private val shares = Channel<ImportSource>(Channel.UNLIMITED)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app only has a light theme, so the bars need dark icons even when the phone is in dark mode.
        val bars = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        ActivityResults.install(this) // before STARTED, with fixed keys, so results survive recreation
        val graph = createAndroidGraph(this)
        setContent { App(graph, incoming = shares.receiveAsFlow()) }
        if (savedInstanceState == null) handleShare(intent)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    /** `ACTION_SEND` with a link or text → [ImportSource.Url]/[ImportSource.Text]; a stream → file. The Import screen only prefills; nothing is fetched until the user presses Import. */
    private fun handleShare(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND_MULTIPLE) return handleSharedImages(intent)
        if (intent?.action != Intent.ACTION_SEND) return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        @Suppress("DEPRECATION")
        val stream = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        scope.launch {
            val source = when {
                // The stream is untrusted: readPicked refuses non-content and own URIs and caps the size, and the
                // parser is chosen from the bytes, not from intent.type.
                stream != null -> withContext(Dispatchers.IO) {
                    readPicked(this@MainActivity, stream)?.let { runCatching { it.sniffedImportSource() }.getOrNull() }
                } ?: ImportSource.Rejected("That file couldn't be opened. It may be larger than 25 MB, or the other app didn't allow it to be read.")
                text.isNullOrBlank() -> null
                text.length > ShareIntake.MAX_TEXT_CHARS -> ImportSource.Rejected(ShareIntake.TEXT_TOO_LONG)
                else -> sharedTextSource(text)
            }
            source?.let { shares.trySend(it) }
        }
    }

    /** `SEND_MULTIPLE` image shares: each URI goes through [readPicked]. Too many, unreadable or oversized pages are refused with a message, never cut. The import (OCR) only starts when the user presses Import. */
    private fun handleSharedImages(intent: Intent) {
        @Suppress("DEPRECATION")
        val streams = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        scope.launch {
            val result = withContext(Dispatchers.IO) { PageIntake.collect(streams, "shared") { readPicked(this@MainActivity, it)?.bytes } }
            shares.trySend(when (result) {
                is PickResult.Pages -> ImportSource.Images(result.pages)
                is PickResult.Refused -> ImportSource.Rejected(result.message)
            })
        }
    }
}
