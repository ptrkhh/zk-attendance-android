package io.github.ptrkhh.zkattendance.core.model

/** One person's punches on one day: [date] is yyyy-MM-dd, [punches] are seconds since midnight, sorted. */
data class DayRow(val date: String, val uid: String, val punches: List<Int>)
