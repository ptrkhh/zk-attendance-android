package io.github.ptrkhh.zkattendance.core.model

import io.github.ptrkhh.zkattendance.core.zk.Punch
import io.github.ptrkhh.zkattendance.core.zk.ZkClient
import java.time.LocalDateTime

/** Everything one terminal read gives: its clock, the user names by user ID, and the punches grouped by day. */
data class Snapshot(val terminalTime: LocalDateTime, val names: Map<String, String>, val rows: List<DayRow>)

/** `build_payload` of the web version's server.py: rows sorted by (date, uid) as strings, seconds sorted. */
fun buildRows(punches: List<Punch>): List<DayRow> =
    punches.groupBy { it.time.toLocalDate().toString() to it.userId }
        .toSortedMap(compareBy({ it.first }, { it.second }))
        .map { (key, day) -> DayRow(key.first, key.second, day.map { it.time.toLocalTime().toSecondOfDay() }.sorted()) }

/** Reads users, then attendance, then the time, as the web version does. */
fun readSnapshot(c: ZkClient): Snapshot {
    val names = c.readUsers()
    val punches = c.readAttendance()
    return Snapshot(c.readTime(), names, buildRows(punches))
}
