package com.xaytag.app.data

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import com.xaytag.app.core.DayInfo
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Fragt NFD Calendar nach freien Tagen und dem ersten Termin. Mehr gibt der Kalender nicht heraus. */
object Days {
    const val PERMISSION = "com.xaytag.calendar.permission.FREE_DAYS"
    private val URI = Uri.parse("content://com.xaytag.calendar.days/days")

    fun installed(c: Context) = c.packageManager.resolveContentProvider(URI.authority!!, 0) != null
    fun allowed(c: Context) = c.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    suspend fun read(c: Context): Map<LocalDate, DayInfo>? = withContext(Dispatchers.IO) {
        if (!allowed(c)) return@withContext null
        runCatching {
            c.contentResolver.query(URI, null, null, null, null)?.use { r ->
                generateSequence { if (r.moveToNext()) r else null }.associate { LocalDate.parse(it.getString(0)) to DayInfo(it.getInt(1) == 1, it.getInt(2).takeIf { m -> m in 0..1439 }?.let { m -> LocalTime.of(m / 60, m % 60) }) }
            }?.takeIf { it.isNotEmpty() }
        }.onFailure { android.util.Log.w("NFD", "Kalender", it) }.getOrNull()
    }
}
