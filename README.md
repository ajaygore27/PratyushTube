# PratyushTube (Supabase family sync)

## One-time Supabase setup
1. Create a free project at supabase.com.
2. SQL Editor -> paste `supabase/supabase_setup.sql` -> Run.
3. Project Settings -> API: copy the Project URL and the `anon public` key.
4. Put them in `app/src/main/java/com/pratyush/tube/SupabaseConfig.kt` (keep the repo private),
   or type them into Parent Settings on each phone (Family sync section).

## Build
Push to GitHub; `.github/workflows/android-build.yml` builds the debug APK
(artifact: `PratyushTube-debug-apk`). Install the same APK on all phones.

## Parent access
Default PIN `1234`. Tap the logo 5x, or on the No-Internet screen long-press the cloud 3 s /
tap the top-right corner 5x. (Works even while offline so you can enter Supabase settings.)
