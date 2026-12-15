package io.github.ptrkhh.zkattendance.core

import java.io.Closeable
import java.io.File

/**
 * Starts `tools/fake_terminal.py` on a free port of 127.0.0.1 and kills it on close. Gradle runs the tests with `core/`
 * as the working directory, so the script is at `../tools`. [args] are extra fake options (`--now`, `--max-direct`, ...).
 */
class FakeTerminal(vararg args: String, csv: File = File("src/test/resources/sample.csv")) : Closeable {
    private val log = File.createTempFile("fake-terminal", ".log")
    private val process = ProcessBuilder(
        "python3", "-I", "../tools/fake_terminal.py", "--csv", csv.path, "--port", "0", "--log", log.path, *args,
    ).redirectErrorStream(true).start()
    val port: Int

    init {
        // the first line is "listening 127.0.0.1:<port>"; anything else is the fake's own error
        val first = process.inputStream.bufferedReader().readLine()
        if (first == null || !first.startsWith("listening ")) {
            close()
            throw AssertionError("fake terminal did not start: $first")
        }
        port = first.substringAfterLast(':').toInt()
    }

    /** The command numbers the fake has received so far, in order. */
    fun commands(): List<Int> = log.readLines().filter { it.isNotBlank() }.map { it.substringBefore(' ').toInt() }

    override fun close() {
        process.destroyForcibly().waitFor()
        log.delete()
    }
}
