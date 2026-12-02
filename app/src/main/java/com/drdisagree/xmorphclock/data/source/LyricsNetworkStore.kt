package com.drdisagree.xmorphclock.data.source

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

class LyricsNetworkStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PrefKeys.GROUP, Context.MODE_PRIVATE)

    val isAllowed: Boolean
        get() = prefs.getBoolean(PrefKeys.LYRICS_NETWORK_ALLOWED, false)

    val allowed: Flow<Boolean> = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == PrefKeys.LYRICS_NETWORK_ALLOWED) trySend(isAllowed)
        }
        trySend(isAllowed)
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate()

    fun setAllowed(allowed: Boolean) {
        prefs.edit { putBoolean(PrefKeys.LYRICS_NETWORK_ALLOWED, allowed) }
    }

    suspend fun applyAndNotify(): Boolean {
        val applied = SystemUiNetworkPatch.apply()
        if (applied) XposedServiceSource.edit {
            it.putLong(PrefKeys.LYRICS_NETWORK_STAMP, System.currentTimeMillis())
        }
        return applied
    }
}
