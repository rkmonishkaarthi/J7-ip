package com.monish.ipcamera

import android.content.Context
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.util.UUID

/** Only app-created, finalized files inside the signed-in owner's private directories are exposed. */
class RecordingStore(private val context: Context, private val uid: String) {
    companion object {
        const val MAX_CLIP_BYTES = RecordingPolicy.MAX_CLIP_BYTES
        private val filename = RecordingPolicy.namePattern
        private val locked = mutableSetOf<String>()
    }
    init { require(uid.matches(Regex("[A-Za-z0-9_-]{1,128}"))) }
    private fun internalDir() = File(context.filesDir, "recordings/$uid")
    private fun sdDir(): File? = context.getExternalFilesDirs(null).filterNotNull().firstOrNull {
        try { Environment.isExternalStorageRemovable(it) && Environment.getExternalStorageState(it) == Environment.MEDIA_MOUNTED } catch (_: Exception) { false }
    }?.let { File(it, "recordings/$uid") }
    fun destination(sd: Boolean): File {
        val root = if (sd) sdDir() ?: error("Removable SD card is unavailable or not writable") else internalDir()
        if (!root.isDirectory && !root.mkdirs()) error("Cannot create recording folder")
        return root
    }
    private data class Entry(val file: File, val at: Long, val storage: String)
    private fun entries(): List<Entry> {
        val roots = listOfNotNull(internalDir() to "internal", sdDir()?.let { it to "sd" }).distinctBy { it.first.absolutePath }
        return roots.flatMap { (root, storage) ->
            root.listFiles()?.mapNotNull { f ->
                val at = filename.matchEntire(f.name)?.groupValues?.get(1)?.toLongOrNull()
                if (at == null || !f.isFile || f.length() !in 1..MAX_CLIP_BYTES || f.canonicalFile.parentFile != root.canonicalFile) null else Entry(f, at, storage)
            } ?: emptyList()
        }.sortedWith(compareByDescending<Entry> { it.at }.thenByDescending { it.file.name })
    }
    fun nextPart(root: File): File {
        val name = "j7-${System.currentTimeMillis()}-${UUID.randomUUID().toString().replace("-", "").take(12)}.mp4"
        return File(root, "$name.part")
    }
    fun publish(part: File): Boolean {
        synchronized(locked) {
            val final = File(part.parentFile, part.name.removeSuffix(".part"))
            if (!part.isFile || part.length() <= 0 || part.length() > MAX_CLIP_BYTES || final.exists()) { part.delete(); return false }
            return part.renameTo(final).also { if (!it) part.delete() }
        }
    }
    /** Remove only finalized, unpinned clips from the selected storage volume, never arbitrary files. */
    fun makeRoom(root: File, limit: Long, reserve: Long = MAX_CLIP_BYTES): Boolean {
        synchronized(locked) {
            return RecordingPolicy.makeRoom(root,limit,reserve,locked)
        }
    }
    fun removeAbandonedParts(root: File) {
        // A forcibly terminated process can leave incomplete MP4s. Never offer these to playback.
        root.listFiles()?.filter { it.isFile && it.name.endsWith(".part") && filename.matches(it.name.removeSuffix(".part")) &&
            System.currentTimeMillis() - it.lastModified() > 24L * 60 * 60 * 1000 }?.forEach { it.delete() }
    }
    fun list(from: Long, to: Long, before: String?): JSONObject = synchronized(locked) {
        val all = entries().filter { it.at >= from && it.at < to && (before.isNullOrEmpty() || it.file.name < before) }
        val page = all.take(60)
        val items = JSONArray()
        page.forEach { e -> items.put(JSONObject().put("id", e.file.name).put("at", e.at).put("bytes", e.file.length()).put("storage", e.storage)) }
        JSONObject().put("type","list").put("items",items).put("next", if (all.size > page.size) page.last().file.name else JSONObject.NULL)
    }
    class Lease(val file: File, val input: FileInputStream, private val release: () -> Unit) : AutoCloseable {
        override fun close() { try { input.close() } finally { release() } }
    }
    fun open(id: String): Lease? = synchronized(locked) {
        if (!filename.matches(id)) return@synchronized null
        val file = entries().firstOrNull { it.file.name == id }?.file ?: return@synchronized null
        if (file.length() !in 1..MAX_CLIP_BYTES) return@synchronized null
        val path = file.canonicalPath
        if (!locked.add(path)) return@synchronized null
        try { Lease(file, FileInputStream(file)) { synchronized(locked) { locked.remove(path) } } }
        catch (_: Exception) { locked.remove(path); null }
    }
}
