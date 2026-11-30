package com.pratyush.tube.sync

import android.content.Context
import com.pratyush.tube.SupabaseConfig

/** Local-only settings (SharedPreferences): Supabase connection + offline safety data. */
class LocalPrefs(context: Context) {

    private val sp = context.applicationContext
        .getSharedPreferences("pratyushtube_sync", Context.MODE_PRIVATE)

    var supabaseUrl: String
        get() = sp.getString(KEY_URL, null)?.takeIf { it.isNotBlank() } ?: SupabaseConfig.DEFAULT_URL
        set(value) {
            sp.edit().putString(KEY_URL, value.trim()).apply()
        }

    var supabaseAnonKey: String
        get() = sp.getString(KEY_ANON, null)?.takeIf { it.isNotBlank() } ?: SupabaseConfig.DEFAULT_ANON_KEY
        set(value) {
            sp.edit().putString(KEY_ANON, value.trim()).apply()
        }

    var familyId: String
        get() = sp.getString(KEY_FAMILY, null)?.takeIf { it.isNotBlank() } ?: SupabaseConfig.DEFAULT_FAMILY_ID
        set(value) {
            sp.edit().putString(KEY_FAMILY, value.trim()).apply()
        }

    /** Last state received from Supabase (used for the PIN and the parent screen while offline). */
    var cachedState: String?
        get() = sp.getString(KEY_CACHE, null)
        set(value) {
            sp.edit().putString(KEY_CACHE, value).apply()
        }

    /** Videos that finished while Supabase was unreachable; sent once we are back online. */
    var pendingIds: String
        get() = sp.getString(KEY_PENDING, "") ?: ""
        set(value) {
            sp.edit().putString(KEY_PENDING, value).apply()
        }

    var pendingDay: String
        get() = sp.getString(KEY_PENDING_DAY, "") ?: ""
        set(value) {
            sp.edit().putString(KEY_PENDING_DAY, value).apply()
        }

    private companion object {
        const val KEY_URL = "supabase_url"
        const val KEY_ANON = "supabase_anon_key"
        const val KEY_FAMILY = "family_id"
        const val KEY_CACHE = "cached_state"
        const val KEY_PENDING = "pending_ids"
        const val KEY_PENDING_DAY = "pending_day"
    }
}
