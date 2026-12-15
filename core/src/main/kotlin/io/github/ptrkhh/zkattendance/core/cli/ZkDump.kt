package io.github.ptrkhh.zkattendance.core.cli

import io.github.ptrkhh.zkattendance.core.zk.ZkClient
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.PrintStream
import java.time.format.DateTimeFormatter
import kotlin.system.exitProcess

private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

/**
 * `zkdump HOST [PORT] [COMMKEY]`: prints `user,<id>,<name>` by numeric ID, then the sorted `punch,<id>,<time>` lines,
 * and nothing else. Read-only: the client refuses every write command. The output is personal data when the terminal
 * is real, so run it there only through tools/crosscheck.sh.
 */
fun main(args: Array<String>) {
    if (args.isEmpty() || args.size > 3) {
        System.err.println("usage: zkdump HOST [PORT] [COMMKEY]")
        exitProcess(2)
    }
    val (users, punches) = try {
        ZkClient(args[0], args.getOrNull(1)?.toInt() ?: 4370, args.getOrNull(2)?.toInt() ?: 0, writeAllowed = { false }).use { c ->
            c.connect()
            c.readUsers() to c.readAttendance().map { "punch,${it.userId},${it.time.format(TIME)}" }.sorted()
        }
    } catch (e: Exception) {
        System.err.println("${e.javaClass.name}: ${e.message}") // same shape as a Python traceback's last line
        exitProcess(1)
    }
    val out = PrintStream(FileOutputStream(FileDescriptor.out), false, "UTF-8") // not the locale's charset, so it equals pyzk_dump.py
    users.entries.sortedWith(compareBy({ it.key.toLongOrNull() ?: Long.MAX_VALUE }, { it.key }))
        .forEach { out.print("user,${it.key},${it.value}\n") }
    punches.forEach { out.print("$it\n") }
    out.flush()
}
