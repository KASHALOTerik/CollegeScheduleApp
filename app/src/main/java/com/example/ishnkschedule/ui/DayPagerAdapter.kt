package com.example.ishnkschedule.ui

import android.os.Bundle
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.viewpager2.adapter.FragmentStateAdapter
import com.example.ishnkschedule.cache.ScheduleCache
import java.util.Calendar

/**
 * Горизонтальный пейджер дней: каждая страница — [DayPageFragment] со своей датой.
 * Сегодня находится посередине ([TODAY_INDEX]); окно по HALF_PAGES дней в каждую сторону.
 * Страницы ленивые — фрагмент создаётся только для приближающихся позиций,
 * поэтому limit на число дней нет.
 */
class DayPagerAdapter(activity: FragmentActivity) : FragmentStateAdapter(activity) {

    companion object {
        /** Половина окна пейджера (дней в каждую сторону от сегодня). */
        private const val HALF_PAGES = 365
        /** Позиция страницы «сегодня» внутри [HALF_PAGES*2+1] элементов. */
        const val TODAY_INDEX = HALF_PAGES
    }

    private val todayCal: Calendar = ScheduleCache.parseDateIso(ScheduleCache.todayIso())
        ?: Calendar.getInstance()

    override fun getItemCount(): Int = HALF_PAGES * 2 + 1

    override fun createFragment(position: Int): Fragment = DayPageFragment().apply {
        arguments = Bundle().apply { putString(DayPageFragment.ARG_DATE_ISO, dateAtPosition(position)) }
    }

    /** Позиция → ISO-дата этого дня (сегодня — в середине). */
    fun dateAtPosition(position: Int): String {
        val cal = todayCal.clone() as Calendar
        cal.add(Calendar.DAY_OF_MONTH, position - HALF_PAGES)
        return formatIso(cal)
    }

    /** Произвольная дата → позиция пейджера (пограничные даты прижимаются к краям окна). */
    fun positionOf(dateIso: String): Int {
        val target = ScheduleCache.parseDateIso(dateIso) ?: return TODAY_INDEX
        val diffDays = daysBetween(todayCal, target)
        return (HALF_PAGES + diffDays).coerceIn(0, itemCount - 1)
    }

    private fun daysBetween(from: Calendar, to: Calendar): Int {
        val a = from.clone() as Calendar
        truncateToMidnight(a)
        val b = to.clone() as Calendar
        truncateToMidnight(b)
        return ((b.timeInMillis - a.timeInMillis) / 86_400_000L).toInt()
    }

    private fun truncateToMidnight(cal: Calendar) {
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
    }

    private fun formatIso(cal: Calendar): String =
        "%04d-%02d-%02d".format(java.util.Locale.US, cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))
}