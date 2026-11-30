package com.pratyush.tube

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

object VideoUtils {
    private val ID_ONLY = Regex("^[A-Za-z0-9_-]{11}$")
    private val URL_ID = Regex(
        """(?:youtube\.com/(?:watch\?(?:[^#\s]*&)?v=|shorts/|embed/|live/|v/)|youtu\.be/)([A-Za-z0-9_-]{11})"""
    )

    fun extractVideoId(input: String): String? {
        val text = input.trim()
        if (ID_ONLY.matches(text)) return text
        return URL_ID.find(text)?.groupValues?.get(1)
    }

    /** Accepts "SS", "MM:SS" or "H:MM:SS". Returns null if invalid. */
    fun parseTime(text: String): Int? {
        val parts = text.trim().split(":")
        if (parts.size !in 1..3) return null
        val nums = parts.map { it.trim().toIntOrNull() ?: return null }
        if (nums.any { it < 0 }) return null
        return when (nums.size) {
            1 -> nums[0]
            2 -> if (nums[1] > 59) null else nums[0] * 60 + nums[1]
            else -> if (nums[1] > 59 || nums[2] > 59) null else nums[0] * 3600 + nums[1] * 60 + nums[2]
        }
    }

    fun formatTime(totalSeconds: Int): String {
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    /** Real video title from YouTube's public oEmbed endpoint. Null if unavailable. */
    suspend fun fetchTitle(videoId: String): String? = withContext(Dispatchers.IO) {
        try {
            val target = URLEncoder.encode("https://www.youtube.com/watch?v=$videoId", "UTF-8")
            val connection = URL("https://www.youtube.com/oembed?format=json&url=$target")
                .openConnection() as HttpURLConnection
            connection.connectTimeout = 6000
            connection.readTimeout = 6000
            connection.requestMethod = "GET"
            try {
                if (connection.responseCode != 200) return@withContext null
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                Json.parseToJsonElement(body).jsonObject["title"]?.jsonPrimitive?.contentOrNull
                    ?.trim()?.takeIf { it.isNotEmpty() }
            } finally {
                connection.disconnect()
            }
        } catch (e: Exception) {
            null
        }
    }

    fun thumbnailUrl(videoId: String): String = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

    fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
}
