package com.pratyush.tube

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pratyush.tube.sync.FamilyState
import com.pratyush.tube.sync.SyncRepository
import com.pratyush.tube.sync.VideoItem
import com.pratyush.tube.sync.WatchStat
import com.pratyush.tube.sync.watchStatsOf
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class UiSettings(
    val limit: Int,
    val random: Boolean,
    val pin: String,
    /** Can be negative when bonus videos were granted today. */
    val watchedToday: Int
) {
    val remaining: Int get() = (limit - watchedToday).coerceAtLeast(0)

    companion object {
        val EMPTY = UiSettings(limit = 2, random = false, pin = "1234", watchedToday = 0)
    }
}

private fun FamilyState.toUi() = UiSettings(
    limit = dailyLimit,
    random = randomMode,
    pin = pin,
    watchedToday = watchedCount
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = SyncRepository(app, viewModelScope)

    /** Last known shared settings (null until Supabase was reached at least once). */
    val settings: StateFlow<UiSettings?> =
        repo.state.map { it?.toUi() }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val videos: StateFlow<List<VideoItem>> =
        repo.state.map { repo.videosOf(it) }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** How often / when each approved video was watched (shared by all phones). */
    val watchStats: StateFlow<Map<String, WatchStat>> =
        repo.state.map { watchStatsOf(it) }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** False when offline OR Supabase is unreachable -> fake "No Internet" screen. */
    val online: StateFlow<Boolean> = repo.online
    val checked: StateFlow<Boolean> = repo.checked
    val lastError: StateFlow<String?> = repo.lastError

    /** One-line feedback shown in Parent Settings. */
    val notice = MutableStateFlow<String?>(null)

    init {
        repo.start()
    }

    fun onAppResumed() {
        viewModelScope.launch { repo.refresh() }
    }

    /** Counts one finished video on the server, then calls [onDone]. */
    fun markWatched(entryId: String, onDone: () -> Unit) {
        viewModelScope.launch {
            repo.recordWatched(entryId)
            onDone()
        }
    }

    // ----- Parent actions (all go to Supabase, so every phone sees them) -----

    private fun write(success: String, block: suspend () -> Boolean) {
        viewModelScope.launch {
            notice.value = if (block()) success else "Could not save. Check internet and Supabase setup."
        }
    }

    fun setLimit(value: Int) = write("Daily limit updated.") {
        repo.updateSettings(limit = value.coerceIn(1, 10))
    }

    fun addBonus() = write("Bonus video added for today.") { repo.addBonus() }

    fun resetToday() = write("Today's counter reset.") { repo.resetCount() }

    fun setRandom(value: Boolean) = write("Play mode updated.") { repo.updateSettings(random = value) }

    fun changePin(newPin: String): Boolean {
        if (newPin.length != 4 || !newPin.all { it.isDigit() }) {
            notice.value = "PIN must be exactly 4 digits."
            return false
        }
        write("PIN changed on all phones.") { repo.updateSettings(pin = newPin) }
        return true
    }

    /**
     * Adds one or many videos from pasted text (links or IDs separated by new lines, spaces or commas).
     * Start/End times are used only when exactly one video is pasted.
     * Returns an error message, or null when the videos are being added.
     */
    fun addVideos(input: String, startText: String, endText: String): String? {
        val tokens = input.split(Regex("[\\s,;]+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return "Paste at least one YouTube link or video ID."

        val ids = LinkedHashSet<String>()
        var invalid = 0
        for (token in tokens) {
            val id = VideoUtils.extractVideoId(token)
            if (id == null) invalid++ else ids.add(id)
        }
        if (ids.isEmpty()) return "Could not find a valid YouTube link or 11-character video ID."
        if (ids.size > 30) return "Please add at most 30 links at a time."

        val single = ids.size == 1
        var start = 0
        var end = 0
        if (single) {
            start = if (startText.isBlank()) 0
            else VideoUtils.parseTime(startText) ?: return "Start time must look like 10:00 (MM:SS)."
            end = if (endText.isBlank()) 0
            else VideoUtils.parseTime(endText) ?: return "End time must look like 25:00 (MM:SS)."
            if (end != 0 && end <= start) return "End time must be after the start time."
        }

        viewModelScope.launch {
            notice.value = "Fetching ${ids.size} video title(s)\u2026"
            val titles = ids.map { id -> async { id to VideoUtils.fetchTitle(id) } }.awaitAll()

            val existingIds = videos.value.map { it.videoId }.toSet()
            val newItems = ArrayList<VideoItem>()
            var duplicates = 0
            for ((id, fetched) in titles) {
                // A single pasted link may be added again (e.g. a different clip of the same video).
                if (!single && id in existingIds) {
                    duplicates++
                    continue
                }
                newItems.add(
                    VideoItem(
                        id = UUID.randomUUID().toString(),
                        videoId = id,
                        title = fetched ?: "YouTube video $id",
                        startSeconds = start,
                        endSeconds = end,
                        enabled = true
                    )
                )
            }
            if (newItems.isEmpty()) {
                notice.value = "Nothing new to add ($duplicates already in the list)."
                return@launch
            }
            val saved = repo.updateSettings(videos = videos.value + newItems)
            if (saved) {
                val parts = mutableListOf(
                    if (newItems.size == 1) "Added: ${newItems[0].title}" else "Added ${newItems.size} videos"
                )
                if (duplicates > 0) parts.add("$duplicates already in list")
                if (invalid > 0) parts.add("$invalid not recognised")
                notice.value = parts.joinToString(" \u2022 ")
            } else {
                notice.value = "Could not save. Check internet and Supabase setup."
            }
        }
        return null
    }

    fun setVideoEnabled(video: VideoItem, enabled: Boolean) = write("Video updated.") {
        repo.updateSettings(videos = videos.value.map { if (it.id == video.id) it.copy(enabled = enabled) else it })
    }

    fun deleteVideo(video: VideoItem) = write("Video deleted.") {
        repo.updateSettings(videos = videos.value.filter { it.id != video.id })
    }

    // ----- Supabase connection settings (stored locally on this phone) -----

    fun syncUrl(): String = repo.prefs.supabaseUrl
    fun syncKey(): String = repo.prefs.supabaseAnonKey
    fun syncFamilyId(): String = repo.prefs.familyId

    fun saveSyncConfig(url: String, anonKey: String, familyId: String) {
        repo.saveConfig(url, anonKey, familyId)
        notice.value = "Saved. Connecting\u2026"
    }
}
