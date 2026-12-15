package io.github.ptrkhh.zkattendance.core

import io.github.ptrkhh.zkattendance.core.model.DayRow
import java.io.File

/**
 * The exported terminal log (personal data, never committed), read and grouped the way
 * test_policy.mjs lines 9-25 do. [punchCount] is the number of punches up to [CUTOFF].
 */
class RealData(val punchCount: Int, val rows: List<DayRow>) {
    companion object {
        const val CUTOFF = "2026-11-25 09:39:53"

        // Gradle runs the tests in core/, so the repo root is the parent of the working directory.
        private val defaultFile: File =
            File(System.getProperty("user.dir")).absoluteFile.parentFile.resolve("../zkteco_fp/attendance.csv").normalize()

        fun load(): RealData {
            val env = System.getenv("ATTENDANCE_CSV")?.takeIf { it.isNotEmpty() }
            val file = if (env != null) File(env) else defaultFile
            if (!file.isFile) {
                throw AssertionError(
                    "Attendance CSV not found at ${file.absolutePath}. Set ATTENDANCE_CSV to the exported log, " +
                        "or put it at the default path $defaultFile.",
                )
            }
            val text = file.readText(Charsets.UTF_8).removePrefix("﻿")
            val byKey = LinkedHashMap<String, Triple<String, String, MutableList<Int>>>()
            var n = 0
            for (line in text.split(Regex("\r?\n")).drop(1)) {
                if (line.isEmpty()) continue
                val fields = line.split(',')
                val uid = fields[0]
                val ts = fields[2]
                if (ts > CUTOFF) continue
                n++
                val (date, time) = ts.split(' ')
                val (h, m, s) = time.split(':').map { it.toInt() }
                byKey.getOrPut("$date|$uid") { Triple(date, uid, mutableListOf()) }.third.add(h * 3600 + m * 60 + s)
            }
            return RealData(n, byKey.values.map { (date, uid, punches) -> DayRow(date, uid, punches.sorted()) })
        }
    }
}
