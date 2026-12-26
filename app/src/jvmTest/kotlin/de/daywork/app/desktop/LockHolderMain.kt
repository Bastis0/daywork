package de.daywork.app.desktop

import java.nio.file.Path

/** Child process for DesktopTest: holds the lock until killed. */
object LockHolderMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val lock = InstanceLock.tryAcquire(Path.of(args[0]))
        println(if (lock != null) "LOCKED" else "BUSY")
        System.out.flush()
        Thread.sleep(60_000)
    }
}
