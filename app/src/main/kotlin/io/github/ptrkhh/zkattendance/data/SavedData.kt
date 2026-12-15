package io.github.ptrkhh.zkattendance.data

import io.github.ptrkhh.zkattendance.core.model.DayRow
import io.github.ptrkhh.zkattendance.core.model.Snapshot
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** The last read of the terminal and when this phone downloaded it. */
data class Saved(val snapshot: Snapshot, val downloadedAtMillis: Long)

/** One JSON file in [dir], written beside itself and renamed over the old one, so a read never sees half a file. */
class SavedData(dir: File) {
    private val file = File(dir, "attendance.json")
    private val tmp = File(dir, "attendance.json.tmp")

    fun save(s: Saved) {
        val names = JSONObject().also { o -> s.snapshot.names.forEach { (id, name) -> o.put(id, name) } }
        val rows = JSONArray()
        for (r in s.snapshot.rows) {
            val secs = JSONArray().also { a -> r.punches.forEach { a.put(it) } }
            rows.put(JSONArray().put(r.date).put(r.uid).put(secs))
        }
        val json = JSONObject()
            .put("downloaded_at", s.downloadedAtMillis)
            .put("terminal_time", s.snapshot.terminalTime.format(TIME))
            .put("names", names)
            .put("rows", rows)
        tmp.writeText(json.toString())
        if (!tmp.renameTo(file)) throw IOException("could not replace ${file.name}")
    }

    /** Null when there is no file or it cannot be read: it is a cache of the terminal, and the next read replaces it. */
    fun load(): Saved? = try {
        val json = JSONObject(file.readText())
        val names = json.getJSONObject("names")
        val rows = json.getJSONArray("rows")
        Saved(
            Snapshot(
                LocalDateTime.parse(json.getString("terminal_time"), TIME),
                names.keys().asSequence().associateWith { names.getString(it) },
                (0 until rows.length()).map { i ->
                    val r = rows.getJSONArray(i)
                    val secs = r.getJSONArray(2)
                    DayRow(r.getString(0), r.getString(1), (0 until secs.length()).map { secs.getInt(it) })
                },
            ),
            json.getLong("downloaded_at"),
        )
    } catch (_: Exception) {
        null
    }

    fun forget() {
        file.delete()
        tmp.delete()
    }

    private companion object {
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    }
}
