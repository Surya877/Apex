package com.example.core

import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

object MarketTime {
    val IST: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")
    val UTC: TimeZone = TimeZone.getTimeZone("UTC")

    fun nowUtcMillis(): Long = System.currentTimeMillis()

    fun formatIstTime(utcMillis: Long): String {
        val sdf = SimpleDateFormat("HH:mm:ss", Locale.ENGLISH)
        sdf.timeZone = IST
        return sdf.format(Date(utcMillis)) + " IST"
    }

    fun formatIstShort(utcMillis: Long): String {
        val sdf = SimpleDateFormat("dd MMM HH:mm", Locale.ENGLISH)
        sdf.timeZone = IST
        return sdf.format(Date(utcMillis))
    }

    fun formatIstDate(utcMillis: Long): String {
        val sdf = SimpleDateFormat("dd MMM", Locale.ENGLISH)
        sdf.timeZone = IST
        return sdf.format(Date(utcMillis))
    }

    fun formatIstFull(utcMillis: Long): String {
        val sdf = SimpleDateFormat("dd MMM yyyy, HH:mm 'IST'", Locale.ENGLISH)
        sdf.timeZone = IST
        return sdf.format(Date(utcMillis))
    }

    fun getMarketStatus(utcMillis: Long = nowUtcMillis()): NseMarketStatus {
        val cal = Calendar.getInstance(IST).apply { timeInMillis = utcMillis }
        val day = cal.get(Calendar.DAY_OF_WEEK)
        if (day == Calendar.SATURDAY || day == Calendar.SUNDAY) {
            return NseMarketStatus.CLOSED_WEEKEND
        }
        val minutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return when {
            minutes in (9 * 60)..(9 * 60 + 14) -> NseMarketStatus.PRE_OPEN
            minutes in (9 * 60 + 15)..(15 * 60 + 29) -> NseMarketStatus.OPEN
            minutes in (15 * 60 + 30)..(16 * 60) -> NseMarketStatus.POST_CLOSE
            else -> NseMarketStatus.CLOSED
        }
    }

    fun isMarketOpen(utcMillis: Long = nowUtcMillis()): Boolean =
        getMarketStatus(utcMillis) == NseMarketStatus.OPEN

    fun minutesSince(utcMillis: Long, nowMillis: Long = nowUtcMillis()): Long =
        ((nowMillis - utcMillis) / 60_000L).coerceAtLeast(0L)
}

enum class NseMarketStatus(val label: String, val shortLabel: String) {
    PRE_OPEN("NSE Pre-Open (09:00–09:15 IST)", "PRE-OPEN"),
    OPEN("NSE Market Open", "OPEN"),
    POST_CLOSE("NSE Post-Close", "POST-CLOSE"),
    CLOSED("NSE Closed (09:15–15:30 IST)", "CLOSED"),
    CLOSED_WEEKEND("NSE Closed (Weekend)", "WEEKEND")
}

object PriceFormatter {
    private val inrFormat = DecimalFormat("#,##,##0.00")
    private val pctFormat = DecimalFormat("0.00")
    private val ratioFormat = DecimalFormat("0.00")

    fun inr(value: Double, showSymbol: Boolean = true): String {
        val sign = if (value < 0) "-" else ""
        val formatted = inrFormat.format(abs(value))
        return if (showSymbol) "${sign}₹$formatted" else "$sign$formatted"
    }

    fun compactInr(value: Double): String {
        val absVal = abs(value)
        val sign = if (value < 0) "-" else ""
        return when {
            absVal >= 1_00_00_000.0 -> "${sign}₹${ratioFormat.format(absVal / 1_00_00_000.0)}Cr"
            absVal >= 1_00_000.0 -> "${sign}₹${ratioFormat.format(absVal / 1_00_000.0)}L"
            absVal >= 1_000.0 -> "${sign}₹${ratioFormat.format(absVal / 1_000.0)}K"
            else -> inr(value)
        }
    }

    fun signedPct(value: Double): String {
        val sign = if (value > 0) "+" else if (value < 0) "-" else ""
        return "$sign${pctFormat.format(abs(value))}%"
    }

    fun pct(value: Double): String = "${pctFormat.format(value)}%"

    fun signedPrice(value: Double): String {
        val sign = if (value > 0) "+" else if (value < 0) "-" else ""
        return "$sign${inrFormat.format(abs(value))}"
    }

    fun volume(vol: Long): String = when {
        vol >= 10_000_000L -> "${ratioFormat.format(vol / 10_000_000.0)}Cr"
        vol >= 100_000L -> "${ratioFormat.format(vol / 100_000.0)}L"
        vol >= 1_000L -> "${ratioFormat.format(vol / 1_000.0)}K"
        else -> vol.toString()
    }

    fun num(value: Double, decimals: Int = 2): String =
        String.format(Locale.ENGLISH, "%.${decimals}f", value)
}
