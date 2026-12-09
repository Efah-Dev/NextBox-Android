package dev.efah.nextbox.ui

import dev.efah.nextbox.data.PolicyView
import java.util.Calendar

// How a policy group picks its member, in words (cards, lists), as NextBox
// for Windows (policies.ts policyMode / policyHow).

/** 延迟最低, 下载最快, 按顺序 or 手动选择. */
fun policyMode(mode: String): String = when (mode) {
    "speed" -> T("下载最快")
    "fallback" -> T("按顺序")
    "select" -> T("手动选择")
    else -> T("延迟最低")
}

/** The mode and when an automatic group tests: "延迟最低 · 每 10 分钟", "下载最快 · 每天 08:00、21:00". */
fun policyHow(p: PolicyView): String = when {
    p.mode == "select" -> policyMode(p.mode)
    p.schedule == "daily" -> T("%s · 每天 %s", policyMode(p.mode), dailyTimes(p.times).joinToString(T("、")))
    else -> T("%s · 每 %d 分钟", policyMode(p.mode), if (p.mode == "speed") maxOf(30, p.interval.takeIf { it > 0 } ?: 10) else p.interval.takeIf { it > 0 } ?: 10)
}

/** The daily times in order (21:00 when none is set, as store.Policy.DailyTimes). */
fun dailyTimes(times: List<String>): List<String> =
    times.filter { Regex("""\d{1,2}:\d{2}""").matches(it) }.map { it.padStart(5, '0') }.distinct().sorted().ifEmpty { listOf("21:00") }

/** When a daily group tests next: "今天 21:00" or "明天 08:00". */
fun nextDailyTest(times: List<String>): String {
    val now = Calendar.getInstance()
    val minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
    val list = dailyTimes(times)
    val today = list.firstOrNull { t -> t.substring(0, 2).toInt() * 60 + t.substring(3).toInt() > minute }
    return if (today != null) T("今天 %s", today) else T("明天 %s", list.first())
}
