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

/**
 * Newest-first event log, shown in the app and PERSISTED, so it survives the process being killed:
 * after the app is swiped away you can still see which broadcasts arrived and whether the process
 * was restarted (a new "engine started, pid ..." line).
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

    /** Returns the time-stamped message. */
    fun post(msg: String): String {
        val stamped = "${SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())}  $msg"
        synchronized(lock) {
            val list = (listOf(stamped) + _history.value.filter { it != EMPTY }).take(MAX)
            _history.value = list
            prefs?.edit()?.putString(KEY, list.joinToString("\n"))?.apply()
        }
        Log.d("FpFx", msg)
        return stamped
    }
}
