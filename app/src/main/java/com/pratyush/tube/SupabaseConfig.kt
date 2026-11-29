package com.pratyush.tube

/**
 * Set these once so every phone you install the APK on connects automatically.
 * (They can still be overridden per phone in Parent Settings.)
 *
 * Supabase Dashboard -> Project Settings -> API:
 *   DEFAULT_URL      = "Project URL"        e.g. "https://abcdxyz.supabase.co"
 *   DEFAULT_ANON_KEY = "anon public" key
 *
 * Tip: keep the GitHub repo PRIVATE if you commit your real values here.
 */
object SupabaseConfig {
    const val DEFAULT_URL: String = "https://olljrkrocmgctszpecie.supabase.co"
    const val DEFAULT_ANON_KEY: String = "sb_publishable_yfC4asIx8olHeM7r9ktCxA_SwkyawgN"
    const val DEFAULT_FAMILY_ID: String = "PRATYUSH_HOME"
}
