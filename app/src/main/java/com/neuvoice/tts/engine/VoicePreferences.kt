package com.neuvoice.tts.engine

import android.content.Context
import android.content.SharedPreferences
import com.neuvoice.tts.core.VoiceRegistry

object VoicePreferences {
    private const val PREFS_NAME = "neuvoice_prefs"
    private const val KEY_ACTIVE_VOICE_ID = "active_voice_id"
    private const val KEY_PREFS_VERSION = "prefs_version"
    const val DEFAULT_VOICE_ID = VoiceRegistry.DEFAULT_STOCK_VOICE_ID

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getActiveVoiceId(context: Context): String =
        VoiceRegistry.migrateVoiceId(prefs(context).getString(KEY_ACTIVE_VOICE_ID, DEFAULT_VOICE_ID))

    fun setActiveVoiceId(context: Context, voiceId: String) {
        val p = prefs(context)
        val nextVersion = p.getLong(KEY_PREFS_VERSION, 0L) + 1L
        p.edit()
            .putString(KEY_ACTIVE_VOICE_ID, voiceId)
            .putLong(KEY_PREFS_VERSION, nextVersion)
            .apply()
    }

    fun getVersion(context: Context): Long =
        prefs(context).getLong(KEY_PREFS_VERSION, 0L)

    fun bumpVersion(context: Context) {
        val p = prefs(context)
        val nextVersion = p.getLong(KEY_PREFS_VERSION, 0L) + 1L
        p.edit().putLong(KEY_PREFS_VERSION, nextVersion).apply()
    }
}
