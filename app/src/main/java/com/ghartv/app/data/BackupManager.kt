package com.ghartv.app.data

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import java.io.File

/**
 * Exports and imports WitcherTV settings, favorites order, playlists, hidden categories,
 * PIN, and URLs as portable JSON (via Storage Access Framework or local app backup file).
 */
object BackupManager {

    const val BACKUP_FILENAME = "witchertv_backup.json"

    fun localFallbackFile(context: Context): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(base, BACKUP_FILENAME)
    }

    fun exportToUri(context: Context, uri: Uri, prefs: PrefsManager): Result<Unit> = runCatching {
        val json = prefs.exportToJson().toString(2)
        context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(json.toByteArray(Charsets.UTF_8))
        } ?: error("Could not open backup destination")
    }

    fun importFromUri(context: Context, uri: Uri, prefs: PrefsManager): Result<Unit> = runCatching {
        val text = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
            it.readText()
        } ?: error("Could not read backup file")
        prefs.importFromJson(JSONObject(text))
    }

    fun exportToLocalFile(context: Context, prefs: PrefsManager): Result<File> = runCatching {
        val file = localFallbackFile(context)
        file.writeText(prefs.exportToJson().toString(2), Charsets.UTF_8)
        file
    }

    fun importFromLocalFile(context: Context, prefs: PrefsManager): Result<File> = runCatching {
        val file = localFallbackFile(context)
        if (!file.exists()) error("No local backup found at ${file.absolutePath}")
        prefs.importFromJson(JSONObject(file.readText(Charsets.UTF_8)))
        file
    }
}
