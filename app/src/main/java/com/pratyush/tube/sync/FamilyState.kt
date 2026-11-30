package com.pratyush.tube.sync

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** One row of the shared `family_state` table. */
@Serializable
data class FamilyState(
    @SerialName("family_id") val familyId: String,
    @SerialName("date") val date: String = "",
    @SerialName("watched_count") val watchedCount: Int = 0,
    @SerialName("daily_limit") val dailyLimit: Int = 2,
    @SerialName("pin") val pin: String = "1234",
    @SerialName("random_mode") val randomMode: Boolean = false,
    @SerialName("videos_json") val videosJson: String = "[]",
    /** entryId -> {"c": times watched, "t": last watched (epoch seconds)} */
    @SerialName("watch_history") val watchHistory: JsonObject = JsonObject(emptyMap())
)

/**
 * One approved video, stored inside `videos_json`.
 * [id] is a unique entry id (so the same YouTube video can be added with different clips),
 * [videoId] is the 11-character YouTube ID. endSeconds == 0 means "to the end".
 */
@Serializable
data class VideoItem(
    val id: String,
    val videoId: String,
    val title: String,
    val startSeconds: Int = 0,
    val endSeconds: Int = 0,
    val enabled: Boolean = true
)
