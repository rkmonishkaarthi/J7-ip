package com.monish.ipcamera
import java.io.File
import java.nio.file.Files
fun main() {
    fun trial(block: (File)->Unit) {
        val dir = Files.createTempDirectory("j7-policy-").toFile()
        try { block(dir) } finally { dir.deleteRecursively() }
    }
    fun clip(root:File, t:Int, bytes:Int=10) = File(root,"j7-179870000000$t-abcdef123456.mp4").apply { writeBytes(ByteArray(bytes)) }
    val plenty = { Long.MAX_VALUE/2 }
    trial { d ->
        val a=clip(d,1); val b=clip(d,2); val c=clip(d,3)
        val other=File(d,"important.jpg").apply { writeText("safe") }
        val part=File(d,"j7-1798700000000-abcdef123456.mp4.part").apply { writeText("in progress") }
        check(RecordingPolicy.makeRoom(d,25,5,emptySet(),plenty))
        check(!a.exists()&&b.exists()&&c.exists()&&other.exists()&&part.exists())
    }
    trial { d ->
        val a=clip(d,1); val b=clip(d,2)
        check(RecordingPolicy.makeRoom(d,12,2,setOf(a.canonicalPath),plenty))
        check(a.exists()&&!b.exists())
    }
    trial { d ->
        val a=clip(d,1)
        check(!RecordingPolicy.makeRoom(d,5,0,setOf(a.canonicalPath),plenty));check(a.exists())
    }
    trial { d ->
        val a=clip(d,1);val other=File(d,"unrelated.mp4").apply { writeText("safe") }
        check(!RecordingPolicy.makeRoom(d,100,0,emptySet()){0})
        check(!a.exists()&&other.exists())
    }
    check(!RecordingPolicy.namePattern.matches("../../private.mp4"))
    println("Recording cleanup policy: all 5 checks passed")
}
