package io.github.ptrkhh.zkattendance.data

import io.github.ptrkhh.zkattendance.core.model.DayRow
import io.github.ptrkhh.zkattendance.core.model.Snapshot
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDateTime

class SavedDataTest {
    @get:Rule val tmp = TemporaryFolder()

    private val saved = Saved(
        Snapshot(
            LocalDateTime.of(2026, 12, 14, 17, 42, 5),
            mapOf("1" to "Ayu Test", "2" to "Budi \"B\" Sample", "7" to ""),
            listOf(
                DayRow("2026-12-13", "1", listOf(28_800, 61_200)),
                DayRow("2026-12-14", "2", listOf(29_000)),
                DayRow("2026-12-14", "7", emptyList()),
            ),
        ),
        1_765_000_000_000L,
    )

    @Test
    fun roundTrip() {
        val data = SavedData(tmp.root)
        data.save(saved)
        assertEquals(saved, data.load())
    }

    @Test
    fun fileShape() {
        SavedData(tmp.root).save(saved)
        val json = JSONObject(File(tmp.root, "attendance.json").readText())
        assertEquals(1_765_000_000_000L, json.getLong("downloaded_at"))
        assertEquals("2026-12-14 17:42:05", json.getString("terminal_time"))
        assertEquals("Ayu Test", json.getJSONObject("names").getString("1"))
        val row = json.getJSONArray("rows").getJSONArray(0)
        assertEquals("2026-12-13", row.getString(0))
        assertEquals("1", row.getString(1))
        assertEquals(61_200, row.getJSONArray(2).getInt(1))
    }

    @Test
    fun saveReplacesTheFileAndLeavesNoTmp() {
        val data = SavedData(tmp.root)
        data.save(saved)
        val newer = saved.copy(downloadedAtMillis = saved.downloadedAtMillis + 1)
        data.save(newer)
        assertEquals(newer, data.load())
        assertFalse(File(tmp.root, "attendance.json.tmp").exists())
    }

    @Test
    fun forgetThenLoadGivesNull() {
        val data = SavedData(tmp.root)
        data.save(saved)
        data.forget()
        assertNull(data.load())
    }

    @Test
    fun partialTmpFileIsIgnored() {
        val data = SavedData(tmp.root)
        data.save(saved)
        File(tmp.root, "attendance.json.tmp").writeText("""{"downloaded_at": 5, "terminal_""")
        assertEquals(saved, data.load())
    }

    @Test
    fun missingOrUnreadableFileGivesNull() {
        val data = SavedData(tmp.root)
        assertNull(data.load())
        File(tmp.root, "attendance.json").writeText("""{"downloaded_at": 5, "terminal_""")
        assertNull(data.load())
        File(tmp.root, "attendance.json").writeText("""{"downloaded_at": 5, "terminal_time": "not a time", "names": {}, "rows": []}""")
        assertNull(data.load())
    }
}
