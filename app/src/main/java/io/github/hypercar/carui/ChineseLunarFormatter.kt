package io.github.hypercar.carui

import android.icu.util.ChineseCalendar
import java.time.LocalDate
import java.time.ZoneId

internal object ChineseLunarFormatter {

    private const val STEMS = "甲乙丙丁戊己庚辛壬癸"
    private const val BRANCHES = "子丑寅卯辰巳午未申酉戌亥"

    private val MONTH_NAMES = arrayOf(
        "正月", "二月", "三月", "四月", "五月", "六月",
        "七月", "八月", "九月", "十月", "冬月", "腊月",
    )

    private val DAY_NAMES = arrayOf(
        "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
        "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
        "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十",
    )

    fun formatLunarParts(
        yearInCycle: Int,
        month1Based: Int,
        dayOfMonth: Int,
        isLeapMonth: Boolean,
    ): String {
        if (month1Based !in 1..12 || dayOfMonth !in 1..30) return ""

        val monthText = (if (isLeapMonth) "闰" else "") + MONTH_NAMES[month1Based - 1]
        val dayText = DAY_NAMES[dayOfMonth - 1]

        return if (yearInCycle in 1..60) {
            val idx = yearInCycle - 1
            val ganZhi = "${STEMS[idx % 10]}${BRANCHES[idx % 12]}"
            "${ganZhi}年 · 农历${monthText}${dayText}"
        } else {
            "农历${monthText}${dayText}"
        }
    }

    fun formatForDate(date: LocalDate): String = runCatching {
        val calendar = ChineseCalendar()
        calendar.timeInMillis = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        formatLunarParts(
            yearInCycle = calendar.get(ChineseCalendar.YEAR),
            month1Based = calendar.get(ChineseCalendar.MONTH) + 1,
            dayOfMonth = calendar.get(ChineseCalendar.DAY_OF_MONTH),
            isLeapMonth = calendar.get(ChineseCalendar.IS_LEAP_MONTH) == 1,
        )
    }.getOrDefault("")
}
