package com.pratyush.tube.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.pratyush.tube.MainViewModel
import com.pratyush.tube.UiSettings
import com.pratyush.tube.VideoUtils
import com.pratyush.tube.sync.VideoItem
import com.pratyush.tube.sync.WatchStat

interface KioskController {
    fun lock()
    fun unlock()
    fun openSecuritySettings()
    fun pinningLikelyEnabled(): Boolean
}

@Composable
fun ParentScreen(
    vm: MainViewModel,
    settings: UiSettings,
    videos: List<VideoItem>,
    kiosk: KioskController,
    onClose: () -> Unit
) {
    val online by vm.online.collectAsState()
    val lastError by vm.lastError.collectAsState()
    val notice by vm.notice.collectAsState()
    val stats by vm.watchStats.collectAsState()

    var syncUrl by rememberSaveable { mutableStateOf(vm.syncUrl()) }
    var syncKey by rememberSaveable { mutableStateOf(vm.syncKey()) }
    var syncFamily by rememberSaveable { mutableStateOf(vm.syncFamilyId()) }

    var url by rememberSaveable { mutableStateOf("") }
    var start by rememberSaveable { mutableStateOf("") }
    var end by rememberSaveable { mutableStateOf("") }
    var formError by remember { mutableStateOf<String?>(null) }
    var newPin by rememberSaveable { mutableStateOf("") }
    var showPinningHelp by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("Parent Dashboard", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Button(onClick = onClose) { Text("Done") }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            notice?.let { message ->
                item {
                    Text(message, color = MaterialTheme.colorScheme.primary, fontSize = 14.sp)
                }
            }

            item {
                SectionCard("Family sync (Supabase)") {
                    Text(
                        if (online) "\u2713 Connected - all phones share the same counter"
                        else "Offline: ${lastError ?: "not connected yet"}",
                        color = if (online) Color(0xFF22C55E) else YouTubeRed,
                        fontSize = 14.sp
                    )
                    OutlinedTextField(
                        value = syncUrl,
                        onValueChange = { syncUrl = it },
                        label = { Text("Supabase URL") },
                        placeholder = { Text("https://xxxx.supabase.co") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = syncKey,
                        onValueChange = { syncKey = it },
                        label = { Text("Supabase Anon Key") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = syncFamily,
                        onValueChange = { syncFamily = it },
                        label = { Text("Family Sync ID (same on every phone)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(onClick = { vm.saveSyncConfig(syncUrl, syncKey, syncFamily) }) {
                        Text("Save & connect")
                    }
                }
            }

            item {
                SectionCard("Today (all phones)") {
                    Text(
                        "Videos left: ${settings.remaining}   \u2022   Watched: ${maxOf(0, settings.watchedToday)} of ${settings.limit}",
                        fontSize = 16.sp
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Daily limit", modifier = Modifier.weight(1f))
                        IconButton(onClick = { vm.setLimit(settings.limit - 1) }, enabled = settings.limit > 1) {
                            Icon(Icons.Filled.Remove, contentDescription = "Less")
                        }
                        Text(settings.limit.toString(), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        IconButton(onClick = { vm.setLimit(settings.limit + 1) }, enabled = settings.limit < 10) {
                            Icon(Icons.Filled.Add, contentDescription = "More")
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { vm.addBonus() }) { Text("+1 Bonus Video") }
                        OutlinedButton(onClick = { vm.resetToday() }) { Text("Reset today") }
                    }
                }
            }

            item {
                SectionCard("Play mode") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Random Play Mode", fontWeight = FontWeight.SemiBold)
                            Text(
                                if (settings.random) "Picks a random approved video automatically."
                                else "Pratyush taps a video from the approved list.",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = settings.random, onCheckedChange = { vm.setRandom(it) })
                    }
                }
            }

            item {
                SectionCard("Lock app to screen (this phone)") {
                    Text(
                        "Pins this app so Home and swipe-out are blocked. To exit: tap Unlock below, or hold Back + Overview.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            if (kiosk.pinningLikelyEnabled()) kiosk.lock() else showPinningHelp = true
                        }) { Text("Lock App to Screen") }
                        OutlinedButton(onClick = { kiosk.unlock() }) { Text("Unlock") }
                    }
                }
            }

            item {
                SectionCard("Change PIN (all phones)") {
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { newPin = it.filter(Char::isDigit).take(4) },
                        label = { Text("New 4-digit PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(onClick = { if (vm.changePin(newPin)) newPin = "" }) { Text("Save PIN") }
                }
            }

            item {
                SectionCard("Add videos") {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("YouTube links or IDs (one per line)") },
                        singleLine = false,
                        minLines = 3,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Paste one or many links. Titles are taken from YouTube automatically. Start/End apply only when you paste a single link.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = start,
                            onValueChange = { start = it },
                            label = { Text("Start (MM:SS)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = end,
                            onValueChange = { end = it },
                            label = { Text("End (MM:SS)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    formError?.let { Text(it, color = YouTubeRed, fontSize = 14.sp) }
                    Button(onClick = {
                        val error = vm.addVideos(url, start, end)
                        formError = error
                        if (error == null) {
                            url = ""
                            start = ""
                            end = ""
                        }
                    }) { Text("Add video(s)") }
                }
            }

            item {
                Text(
                    "Approved videos (${videos.size})",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            items(videos, key = { it.id }) { video ->
                VideoRow(
                    video = video,
                    stat = stats[video.id],
                    onToggle = { vm.setVideoEnabled(video, it) },
                    onDelete = { vm.deleteVideo(video) }
                )
            }
        }
    }

    if (showPinningHelp) {
        AlertDialog(
            onDismissRequest = { showPinningHelp = false },
            title = { Text("Turn on App Pinning first") },
            text = {
                Text(
                    "Open Settings \u2192 Security (or Security & privacy \u2192 More security settings) " +
                        "\u2192 App pinning / Pin windows, and switch it ON. Then come back and tap " +
                        "\"Lock App to Screen\" again.\n\nAlready enabled? Tap \"Try anyway\"."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showPinningHelp = false
                    kiosk.openSecuritySettings()
                }) { Text("Open Settings") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showPinningHelp = false
                    kiosk.lock()
                }) { Text("Try anyway") }
            }
        )
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun VideoRow(video: VideoItem, stat: WatchStat?, onToggle: (Boolean) -> Unit, onDelete: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(width = 96.dp, height = 54.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF303030))
        ) {
            AsyncImage(
                model = VideoUtils.thumbnailUrl(video.videoId),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(video.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val range = if (video.startSeconds == 0 && video.endSeconds == 0) "Full video"
            else "${VideoUtils.formatTime(video.startSeconds)} \u2192 " +
                if (video.endSeconds == 0) "end" else VideoUtils.formatTime(video.endSeconds)
            val watched = if (stat == null || stat.count == 0) "Not watched yet" else "Watched ${stat.count}\u00D7"
            Text("$range  \u2022  $watched", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = video.enabled, onCheckedChange = onToggle)
        IconButton(onClick = onDelete) {
            Icon(Icons.Filled.Delete, contentDescription = "Delete")
        }
    }
}
