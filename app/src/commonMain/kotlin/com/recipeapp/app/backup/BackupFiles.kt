package com.recipeapp.app.backup

import kotlinx.io.Sink
import kotlinx.io.files.Path

/** A backup file the user chose, readable at [path] until [close]. */
interface PickedBackup {
    val path: Path

    /** Removes any temporary copy. It never touches the user's own file. */
    fun close()
}

/** Where backups are saved to and picked from: the system document picker on Android, a file dialog on desktop. */
interface BackupFiles {
    /**
     * Asks where to save, then fills the file through [write], which is called off the main thread. False = the user
     * cancelled. A failed write throws and leaves no partial backup behind.
     */
    suspend fun save(suggestedName: String, write: (Sink) -> Unit): Boolean

    /** Null when the user cancelled. The caller must [PickedBackup.close] the result. */
    suspend fun pick(): PickedBackup?
}
