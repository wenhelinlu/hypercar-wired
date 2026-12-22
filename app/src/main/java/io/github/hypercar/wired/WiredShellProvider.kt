package io.github.hypercar.wired

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import io.github.hypercar.spike.ISpikeShell

/**
 * Receives privileged root shell Binders pushed by [WiredAudioHelper] (`uid=0`).
 * Protected by `android.permission.DUMP` and an explicit caller UID check.
 */
class WiredShellProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val caller = Binder.getCallingUid()
        if (caller != Process.ROOT_UID && caller != Process.SHELL_UID) {
            throw SecurityException("WiredShellProvider rejects caller uid=$caller")
        }
        if (method != WiredRootShell.METHOD_ATTACH || extras == null) {
            return null
        }
        val spikeBinder = extras.getBinder(WiredRootShell.EXTRA_SPIKE_SHELL)
        val execBinder = extras.getBinder(WiredRootShell.EXTRA_EXEC)
        val spike = spikeBinder?.let { ISpikeShell.Stub.asInterface(it) }
        WiredRootShell.attach(spike, execBinder)
        return Bundle().apply {
            putBoolean("ok", true)
            putBoolean("exec", WiredRootShell.isReady)
            putBoolean("spike", WiredRootShell.isSpikeConnected)
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0
}
