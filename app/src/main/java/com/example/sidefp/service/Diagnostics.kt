package com.example.sidefp.service

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Last event/result, shown in the app UI and in the service notification. */
object Diagnostics {
    private val _last = MutableStateFlow("no events yet")
    val last: StateFlow<String> = _last.asStateFlow()

    /** Returns the time-stamped message. */
    fun post(msg: String): String {
        val stamped = "${SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())}  $msg"
        _last.value = stamped
        Log.d("FpFx", msg)
        return stamped
    }
}
