package com.example.sidefp.service

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Newest-first event log, shown in the app and PERSISTED, so it survives the process being killed.
 * post() only captures a timestamp and hands the rest (formatting, list update, disk write) to a
 * low-priority background thread: logging never delays the animation on the main thread.
 */
object Diagnostics {
    private const val PREFS = "diag"
    private const val KEY = "log"
    private const val MAX = 14
    private const val EMPTY = "no events yet"

    private val lock = Any()
    @Volatile private var prefs: SharedPreferences? = null
    private val _history = MutableStateFlow(listOf(EMPTY))
    val history: StateFlow<List<String>> = _history.asStateFlow()

    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "fpfx-diag").apply { priority = Thread.MIN_PRIORITY; isDaemon = true }
    }
    private val clock = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue() = SimpleDateFormat("HH:mm:ss", Locale.US)
    }

    fun init(ctx: Context) {
        if (prefs != null) return
        synchronized(lock) {
            if (prefs != null) return
            val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs = p
            val saved = p.getString(KEY, null)?.split('\n')?.filter { it.isNotBlank() }
            if (!saved.isNullOrEmpty()) _history.value = saved
        }
    }

    /** "HH:mm:ss  message" for a timestamp taken earlier (used for the notification text). */
    fun format(timestamp: Long, msg: String): String = "${clock.get()!!.format(Date(timestamp))}  $msg"

    /** Non-blocking. */
    fun post(msg: String) {
        val ts = System.currentTimeMillis()
        io.execute {
            val stamped = format(ts, msg)
            synchronized(lock) {
                val list = (listOf(stamped) + _history.value.filter { it != EMPTY }).take(MAX)
                _history.value = list
                prefs?.edit()?.putString(KEY, list.joinToString("\n"))?.apply()
            }
            Log.d("FpFx", msg)
        }
    }
}
