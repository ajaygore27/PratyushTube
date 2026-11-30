package com.pratyush.tube.sync

import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

data class WatchStat(val count: Int, val lastWatched: Long)

/** Reads the shared `watch_history` column into a map keyed by video entry id. */
fun watchStatsOf(state: FamilyState?): Map<String, WatchStat> {
    if (state == null) return emptyMap()
    val result = HashMap<String, WatchStat>()
    for ((key, element) in state.watchHistory) {
        try {
            val obj = element.jsonObject
            val count = obj["c"]?.jsonPrimitive?.intOrNull ?: 0
            val last = obj["t"]?.jsonPrimitive?.longOrNull ?: 0L
            result[key] = WatchStat(count, last)
        } catch (e: Exception) {
            // ignore malformed entry
        }
    }
    return result
}

/**
 * Feed order: never-watched first (newest added first), then the least-watched,
 * and among equals the one watched longest ago.
 */
fun rankVideos(videos: List<VideoItem>, stats: Map<String, WatchStat>): List<VideoItem> =
    videos.withIndex()
        .sortedWith(
            compareBy<IndexedValue<VideoItem>> { stats[it.value.id]?.count ?: 0 }
                .thenBy { stats[it.value.id]?.lastWatched ?: 0L }
                .thenByDescending { it.index }
        )
        .map { it.value }

/** Random pick that prefers unwatched videos, then the least-watched ones. */
fun pickRandomVideo(videos: List<VideoItem>, stats: Map<String, WatchStat>, excludeId: String): VideoItem {
    val pool = videos.filter { it.id != excludeId }.ifEmpty { videos }
    val unwatched = pool.filter { (stats[it.id]?.count ?: 0) == 0 }
    if (unwatched.isNotEmpty()) return unwatched.random()
    val fewest = pool.minOf { stats[it.id]?.count ?: 0 }
    return pool.filter { (stats[it.id]?.count ?: 0) == fewest }.random()
}
