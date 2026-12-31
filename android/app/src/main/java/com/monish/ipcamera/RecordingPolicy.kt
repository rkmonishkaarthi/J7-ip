package com.monish.ipcamera

import java.io.File

/** Filesystem-only quota policy; testable without Android. Only finalized camera clips are eligible. */
object RecordingPolicy {
    const val MAX_CLIP_BYTES = 16 * 1024 * 1024L
    const val FREE_RESERVE = 128 * 1024 * 1024L
    val namePattern = Regex("^j7-(\\d{13})-([a-f0-9]{12})\\.mp4$")

    fun makeRoom(root: File, limit: Long, reserve: Long, pinned: Set<String>, free: () -> Long = { root.usableSpace }): Boolean {
        require(limit >= 0 && reserve >= 0)
        val canonical = root.canonicalFile
        val files = root.listFiles()?.filter { it.isFile && namePattern.matches(it.name) &&
            it.canonicalFile.parentFile == canonical }?.sortedBy { it.name } ?: emptyList()
        var used = files.sumOf { it.length() }
        for (f in files) {
            if (used + reserve <= limit && free() >= FREE_RESERVE + reserve) break
            if (pinned.contains(f.canonicalPath)) continue
            val bytes = f.length()
            if (f.delete()) used -= bytes
        }
        return used + reserve <= limit && free() >= FREE_RESERVE + reserve
    }
}
