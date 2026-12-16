package com.xs.quire.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Stores the Craft API link (a secret) encrypted on the device. */
class Prefs(ctx: Context) {
    private val sp: SharedPreferences = try {
        val key = MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            ctx, "quire_secure", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (e: Exception) {
        ctx.getSharedPreferences("quire_plain", Context.MODE_PRIVATE)
    }

    private val _apiBase = MutableStateFlow(sp.getString("apiBase", null))
    val apiBaseFlow: StateFlow<String?> = _apiBase

    var apiBase: String?
        get() = _apiBase.value
        set(v) { sp.edit().putString("apiBase", v).apply(); _apiBase.value = v }

    var apiKey: String?
        get() = sp.getString("apiKey", null)
        set(v) { sp.edit().putString("apiKey", v).apply() }

    var spaceId: String?
        get() = sp.getString("spaceId", null)
        set(v) { sp.edit().putString("spaceId", v).apply() }

    var spaceName: String?
        get() = sp.getString("spaceName", null)
        set(v) { sp.edit().putString("spaceName", v).apply() }

    private val _lastSync = MutableStateFlow(sp.getLong("lastSync", 0L))
    val lastSyncFlow: StateFlow<Long> = _lastSync
    var lastSync: Long
        get() = _lastSync.value
        set(v) { sp.edit().putLong("lastSync", v).apply(); _lastSync.value = v }

    var textScale: Float
        get() = sp.getFloat("textScale", 1f)
        set(v) { sp.edit().putFloat("textScale", v).apply() }

    /** Sync with Craft on its own: on opening the app, every few minutes while open, and in the background. */
    private val _autoSync = MutableStateFlow(sp.getBoolean("autoSync", true))
    val autoSyncFlow: StateFlow<Boolean> = _autoSync
    var autoSync: Boolean
        get() = _autoSync.value
        set(v) { sp.edit().putBoolean("autoSync", v).apply(); _autoSync.value = v }

    var serifFont: Boolean
        get() = sp.getBoolean("serif", false)
        set(v) { sp.edit().putBoolean("serif", v).apply() }

    fun clear() {
        sp.edit().clear().apply()
        _apiBase.value = null
        _lastSync.value = 0
    }

    companion object {
        private val linkRe = Regex("connect\\.craft\\.do/links?/([A-Za-z0-9_-]+)")

        /** Turns whatever the user pasted from Craft into the API base URL, or null. */
        fun normalizeLink(input: String): String? {
            val id = linkRe.find(input.trim())?.groupValues?.get(1) ?: return null
            return "https://connect.craft.do/links/$id/api/v1"
        }
    }
}
