package com.silver.buds

import android.Manifest
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.SearchManager
import android.provider.MediaStore
import android.content.ContentUris
import android.database.Cursor
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import android.media.AudioManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

private val Night = Color(0xFF080914)
private val Purple = Color(0xFF9B5CFF)
private val Cyan = Color(0xFF39D9FF)

class MainActivity : ComponentActivity() {
    private var pairedCount by mutableIntStateOf(0)
    private var headsetConnected by mutableStateOf(false)
    private var permissionGranted by mutableStateOf(false)
    private var voiceStatus by mutableStateOf("دستیار صوتی هنگام ورود به برنامه فعال می‌شود")
    private var isListening by mutableStateOf(false)
    private var speechRecognizer: SpeechRecognizer? = null
    private var pendingVoiceLanguage = "fa-IR"
    private var activityVisible = false
    private var autoVoiceEnabled = true
    private var microphonePermissionRequested = false
    private var notificationPermissionRequested = false
    private var bluetoothPermissionRequested = false
    private var previousMusicVolume = -1
    private var localPlayer: ExoPlayer? = null
    private val localPlaylist = mutableListOf<android.net.Uri>()
    private var localTrackIndex = -1
    private var audioLibraryPermissionRequested = false
    private var audioFocusRequest: AudioFocusRequest? = null
    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { }
    private val voiceHandler = Handler(Looper.getMainLooper())
    private val restartVoice = Runnable {
        if (autoVoiceEnabled && activityVisible &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startVoiceRecognition(pendingVoiceLanguage)
        }
    }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothDeviceAction.CONNECTED,
                BluetoothDeviceAction.DISCONNECTED -> refreshPairedDevices()
            }
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionGranted = granted
        if (granted) refreshPairedDevices()
        requestStartupPermissions()
    }

    private val audioLibraryPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        audioLibraryPermissionRequested = true
        if (granted) voiceStatus = "کتابخانه موسیقی گوشی آماده جست‌وجو است"
        else voiceStatus = "برای جست‌وجوی آهنگ‌ها، اجازه دسترسی به موسیقی را فعال کن"
    }

    private val microphonePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            voiceStatus = "میکروفون آماده است؛ برای شنیدن فرمان دکمه را بزن"
        } else {
            voiceStatus = "اجازه میکروفون داده نشد؛ از تنظیمات گوشی آن را فعال کن"
        }
        requestAudioLibraryPermission()
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        requestMicrophonePermission()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        localPlayer = ExoPlayer.Builder(this).build()
        setContent {
            var isEnglish by remember { mutableStateOf(false) }
            BudsScreen(
                isEnglish = isEnglish,
                onLanguageChange = {
                    isEnglish = it
                    pendingVoiceLanguage = if (it) "en-US" else "fa-IR"
                    voiceStatus = if (isEnglish) "Language set to English" else "زبان فرمان صوتی تغییر کرد"
                },
                pairedCount = pairedCount,
                headsetConnected = headsetConnected,
                permissionGranted = permissionGranted,
                onRequestPermission = { checkBluetoothPermission() },
                onRefresh = { refreshPairedDevices() },
                onMediaCommand = { command -> dispatchMediaCommand(command) },
                onVoiceButtonClick = { listenFromButton() },
                voiceStatus = if (isEnglish) translateVoiceStatus(voiceStatus) else voiceStatus,
                isListening = isListening,
                onOpenAppSettings = {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                },
            )
        }
    }

    override fun onStart() {
        super.onStart()
        activityVisible = true
        if (autoVoiceEnabled) {
            val needsBluetoothPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
            if (needsBluetoothPermission) {
                if (!bluetoothPermissionRequested) {
                    bluetoothPermissionRequested = true
                    permissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                }
            } else {
                permissionGranted = true
                requestStartupPermissions()
             }
        }
        val filter = IntentFilter().apply {
            addAction(BluetoothDeviceAction.CONNECTED)
            addAction(BluetoothDeviceAction.DISCONNECTED)
        }
        ContextCompat.registerReceiver(
            this, bluetoothReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED
        )
        if (permissionGranted) refreshPairedDevices()
    }

    override fun onStop() {
        activityVisible = false
        voiceHandler.removeCallbacks(restartVoice)
        runCatching { unregisterReceiver(bluetoothReceiver) }
        speechRecognizer?.cancel()
        speechRecognizer?.destroy()
        speechRecognizer = null
        isListening = false
        releaseVoiceAudioFocus()
        super.onStop()
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        speechRecognizer = null
        localPlayer?.release()
        localPlayer = null
        super.onDestroy()
    }

    private fun translateVoiceStatus(status: String): String = when {
        status.contains("گوش می‌دهد") -> "Listening… say a command"
        status.contains("اجازه میکروفون") -> "Microphone permission denied"
        status.contains("پشتیبانی") -> "Speech recognition is unavailable"
        status.contains("متوجه") -> "Command not recognized"
        status.contains("اجرا شد") -> status.substringBefore("؛")
        else -> "Voice assistant is ready"
    }

    private fun listenFromButton() {
        if (!activityVisible) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            microphonePermissionRequested = false
            microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        voiceHandler.removeCallbacks(restartVoice)
        startVoiceRecognition(pendingVoiceLanguage)
    }

    private fun requestMicrophonePermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED) {
            microphonePermissionRequested = true
            requestAudioLibraryPermission()
            return
        }
        if (!microphonePermissionRequested) {
            microphonePermissionRequested = true
            microphonePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun requestStartupPermissions() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !notificationPermissionRequested) {
            notificationPermissionRequested = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            requestMicrophonePermission()
        }
    }

    private fun requestVoiceAudioFocus() {
        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener(audioFocusListener)
            .build()
        audioFocusRequest = request
        audioManager.requestAudioFocus(request)
    }

    private fun releaseVoiceAudioFocus() {
        val request = audioFocusRequest ?: return
        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        audioManager.abandonAudioFocusRequest(request)
        audioFocusRequest = null
    }

    private fun startVoiceRecognition(languageTag: String) {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            voiceStatus = "تشخیص گفتار در این گوشی پشتیبانی نمی‌شود"
            return
        }
        runCatching {
            releaseVoiceAudioFocus()
            requestVoiceAudioFocus()
            speechRecognizer?.destroy()
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).also { recognizer ->
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        isListening = true
                        voiceStatus = "گوش می‌دهد؛ فرمانت را بگو"
                    }
                    override fun onBeginningOfSpeech() { }
                    override fun onRmsChanged(rmsdB: Float) { }
                    override fun onBufferReceived(buffer: ByteArray?) { }
                    override fun onEndOfSpeech() { isListening = false }
                    override fun onError(error: Int) {
                        isListening = false
                        releaseVoiceAudioFocus()
                        voiceStatus = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "منتظر فرمان صوتی…"
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "اجازه میکروفون داده نشده"
                            else -> "اتصال تشخیص گفتار در حال بازیابی…"
                        }
 
                    }
                    override fun onResults(results: Bundle?) {
                        isListening = false
                        releaseVoiceAudioFocus()
                        val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull().orEmpty()
                        handleVoiceCommand(spoken)
 
                    }
                    override fun onPartialResults(partialResults: Bundle?) { }
                    override fun onEvent(eventType: Int, params: Bundle?) { }
                })
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                }
                recognizer.startListening(intent)
            }
        }.onFailure {
            releaseVoiceAudioFocus()
            isListening = false
            voiceStatus = "شروع تشخیص صدا ممکن نشد؛ تلاش مجدد…"
            voiceHandler.removeCallbacks(restartVoice)
            voiceHandler.postDelayed(restartVoice, 1500)
        }
    }

    private fun handleVoiceCommand(raw: String) {
        val phrase = raw.lowercase()
            .replace('ي', 'ی')
            .replace('ى', 'ی')
            .replace('ك', 'ک')
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .trim()
        when {
            listOf("صدا رو زیاد", "صدا را زیاد", "بلندتر", "زیاد کن صدا", "volume up", "turn up the volume", "louder").any { phrase.contains(it) } -> {
                adjustMusicVolume(AudioManager.ADJUST_RAISE)
                voiceStatus = "صدای موسیقی بیشتر شد؛ تشخیص: $raw"
                return
            }
            listOf("صدا رو کم", "صدا را کم", "کمتر", "کم کن صدا", "volume down", "turn down the volume", "quieter").any { phrase.contains(it) } -> {
                adjustMusicVolume(AudioManager.ADJUST_LOWER)
                voiceStatus = "صدای موسیقی کمتر شد؛ تشخیص: $raw"
                return
            }
            listOf("بی صدا", "قطع صدا", "صدا رو قطع", "mute", "mute volume").any { phrase.contains(it) } -> {
                muteMusic()
                voiceStatus = "صدای موسیقی بی‌صدا شد؛ تشخیص: $raw"
                return
            }
            listOf("وصل صدا", "صدا رو وصل", "لغو بی صدا", "unmute", "unmute volume").any { phrase.contains(it) } -> {
                unmuteMusic()
                voiceStatus = "صدای موسیقی وصل شد؛ تشخیص: $raw"
                return
            }
        }
        val songQuery = if (phrase == "play music" || phrase == "play" || phrase == "resume") null else extractSongQuery(phrase)
        if (!songQuery.isNullOrBlank()) {
            playSongFromSearch(songQuery)
            return
        }
        val command = when {
            listOf("استپ", "توقف", "قطع پخش", "پخش را متوقف", "آهنگ را متوقف", "stop", "pause", "stop music").any { phrase.contains(it) } -> "stop"
            listOf("ادامه", "ادامه بده", "از سر بگیر", "resume", "continue", "play music").any { phrase == it || phrase.contains(it) } -> "play"
            listOf("آهنگ بعدی", "بعدی", "بعدش", "بعد", "next", "next song", "skip").any { phrase.contains(it) } -> "next"
            listOf("آهنگ قبلی", "قبلی", "قبل", "previous", "previous song", "go back").any { phrase.contains(it) } -> "previous"
            else -> null
        }
        if (command == null) {
            voiceStatus = if (raw.isBlank()) "صدایی دریافت نشد؛ دوباره تلاش کن" else "متوجه فرمان «$raw» نشدم"
            return
        }
        dispatchMediaCommand(command)
        voiceStatus = when (command) {
            "stop" -> "فرمان توقف اجرا شد؛ تشخیص: $raw"
            "play" -> "فرمان ادامه پخش اجرا شد؛ تشخیص: $raw"
            "next" -> "فرمان آهنگ بعدی اجرا شد؛ تشخیص: $raw"
            else -> "فرمان آهنگ قبلی اجرا شد؛ تشخیص: $raw"
        }
    }

    private fun adjustMusicVolume(direction: Int) {
        val audio = getSystemService(AUDIO_SERVICE) as AudioManager
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
    }

    private fun muteMusic() {
        val audio = getSystemService(AUDIO_SERVICE) as AudioManager
        val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (current > 0) previousMusicVolume = current
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI)
    }

    private fun unmuteMusic() {
        val audio = getSystemService(AUDIO_SERVICE) as AudioManager
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val restore = if (previousMusicVolume > 0) previousMusicVolume else maxOf(1, max / 2)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, restore.coerceAtMost(max), AudioManager.FLAG_SHOW_UI)
        previousMusicVolume = -1
    }

    private fun extractSongQuery(phrase: String): String? {
        val cleaned = phrase
            .removePrefix("لطفا").removePrefix("لطفاً").trim()
        val patterns = listOf(
            Regex("^(?:پخش آهنگ|آهنگ)\\s+(.+?)\\s+(?:رو|را)?\\s*(?:پخش کن|اجرا کن)$"),
            Regex("^پخش\\s+(.+?)\\s*(?:رو|را)?\\s*(?:پخش کن)?$"),
            Regex("^آهنگ\\s+(.+?)\\s*(?:رو|را)?\\s*پخش کن$"),
            Regex("^play\\s+(?:the\\s+)?(?:song\\s+)?(.+)$"),
            Regex("^play\\s+music\\s+by\\s+(.+)$")
        )
        val byArtist = Regex("^play\\s+music\\s+by\\s+(.+)$").find(cleaned)
        if (byArtist != null) return "artist:" + byArtist.groupValues[1].trim()
        return patterns.firstNotNullOfOrNull { pattern ->
            pattern.find(cleaned)?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { it.isNotBlank() && it !in setOf("music", "آهنگ") }
        }
    }

    private fun requestAudioLibraryPermission() {
        val permission = if (Build.VERSION.SDK_INT >= 33)
            Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) {
            audioLibraryPermissionRequested = true
            return
        }
        if (!audioLibraryPermissionRequested) {
            audioLibraryPermissionRequested = true
            audioLibraryPermissionLauncher.launch(permission)
        }
    }

    private fun normalizeMusicText(value: String): String =
        value.lowercase()
            .replace('ي', 'ی').replace('ى', 'ی').replace('ك', 'ک')
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()

    private data class LocalTrack(val uri: android.net.Uri, val title: String, val artist: String)

    private fun playSongFromSearch(query: String) {
        val permission = if (Build.VERSION.SDK_INT >= 33)
            Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
            audioLibraryPermissionRequested = false
            requestAudioLibraryPermission()
            voiceStatus = "ابتدا اجازه دسترسی به موسیقی گوشی را فعال کن"
            return
        }
        val artistSearch = query.startsWith("artist:")
        val term = normalizeMusicText(if (artistSearch) query.removePrefix("artist:") else query)
        if (term.isBlank()) {
            voiceStatus = "نام آهنگ یا خواننده را متوجه نشدم"
            return
        }
        val tracks = mutableListOf<Pair<Int, LocalTrack>>()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.IS_MUSIC
        )
        try {
            contentResolver.query(
                collection, projection, "${MediaStore.Audio.Media.IS_MUSIC} != 0",
                null, MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                while (cursor.moveToNext()) {
                    val title = cursor.getString(titleCol).orEmpty()
                    val artist = cursor.getString(artistCol).orEmpty()
                    val haystack = normalizeMusicText(if (artistSearch) artist else "$title $artist")
                    val score = when {
                        haystack == term -> 100
                        haystack.contains(term) -> 80
                        term.split(" ").filter { it.length > 1 }.count { haystack.contains(it) } >=
                            maxOf(1, term.split(" ").count { it.length > 1 } / 2) -> 50
                        else -> 0
                    }
                    if (score > 0) {
                        val id = cursor.getLong(idCol)
                        tracks.add(score to LocalTrack(ContentUris.withAppendedId(collection, id), title, artist))
                    }
                }
            }
        } catch (_: SecurityException) {
            voiceStatus = "دسترسی به فایل‌های موسیقی مجاز نیست"
            return
        }
        if (tracks.isEmpty()) {
            voiceStatus = "آهنگ «$query» در موسیقی‌های گوشی پیدا نشد"
            return
        }
        val rankedTracks = tracks.sortedByDescending { it.first }.map { it.second }
        localPlaylist.clear()
        localPlaylist.addAll(rankedTracks.map { it.uri })
        localTrackIndex = 0
        localPlayer?.apply {
            setMediaItems(localPlaylist.map { MediaItem.fromUri(it) })
            prepare()
            play()
        }
        val first = rankedTracks.first()
        voiceStatus = "در حال پخش: ${first.title} — ${first.artist} (از گوشی)"
    }

    private fun checkBluetoothPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val permission = Manifest.permission.BLUETOOTH_CONNECT
            if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) {
                permissionGranted = true
                refreshPairedDevices()
            } else {
                bluetoothPermissionRequested = true
                permissionLauncher.launch(permission)
            }
        } else {
            permissionGranted = true
            refreshPairedDevices()
            requestStartupPermissions()
        }
    }

    private fun dispatchMediaCommand(command: String) {
        val player = localPlayer
        if (player != null && player.mediaItemCount > 0) {
            when (command) {
                "play_pause" -> if (player.isPlaying) player.pause() else player.play()
                "play" -> player.play()
                "stop" -> player.pause()
                "next" -> if (player.hasNextMediaItem()) player.seekToNextMediaItem()
                "previous" -> if (player.currentPosition > 3000) player.seekTo(0) else if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem()
            }
            return
        }
        val keyCode = when (command) {
            "play_pause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> return
        }
        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        val downTime = android.os.SystemClock.uptimeMillis()
        audioManager.dispatchMediaKeyEvent(KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN, keyCode, 0))
        audioManager.dispatchMediaKeyEvent(KeyEvent(android.os.SystemClock.uptimeMillis(), downTime, KeyEvent.ACTION_UP, keyCode, 0))
    }

    @Suppress("MissingPermission")
    private fun refreshPairedDevices() {
        if (!permissionGranted) return
        val manager = getSystemService(BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = manager.adapter
        pairedCount = runCatching { adapter?.bondedDevices?.size ?: 0 }.getOrDefault(0)
        headsetConnected = runCatching {
            adapter != null && (
                adapter.getProfileConnectionState(BluetoothProfile.A2DP) == BluetoothProfile.STATE_CONNECTED ||
                adapter.getProfileConnectionState(BluetoothProfile.HEADSET) == BluetoothProfile.STATE_CONNECTED
            )
        }.getOrDefault(false)
    }
}

class HeadsetConnectionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BluetoothDeviceAction.CONNECTED) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "silver_buds_connection"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(channelId, "اتصال هندزفری", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val openApp = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(context, 101, openApp, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            android.app.Notification.Builder(context, channelId)
        } else {
            @Suppress("DEPRECATION")
            android.app.Notification.Builder(context)
        }
        val notification = builder.setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("SILVER BUDS")
            .setContentText("هندزفری متصل شد؛ برای فعال‌شدن دستیار صوتی لمس کن")
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        if (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            manager.notify(101, notification)
        }
    }
}

private object BluetoothDeviceAction {
    const val CONNECTED = "android.bluetooth.device.action.ACL_CONNECTED"
    const val DISCONNECTED = "android.bluetooth.device.action.ACL_DISCONNECTED"
}

@Composable
private fun BudsScreen(
    isEnglish: Boolean,
    onLanguageChange: (Boolean) -> Unit,
    pairedCount: Int,
    headsetConnected: Boolean,
    permissionGranted: Boolean,
    onRequestPermission: () -> Unit,
    onRefresh: () -> Unit,
    onMediaCommand: (String) -> Unit,
    onVoiceButtonClick: () -> Unit,
    voiceStatus: String,
    isListening: Boolean,
    onOpenAppSettings: () -> Unit,
) {
    val title = if (isEnglish) "SILVER BUDS" else "سیلور بادز"
    val pairedLabel = if (isEnglish) "Paired devices" else "دستگاه جفت‌شده"
    val connectionTitle = if (isEnglish) "Headset connection" else "اتصال هندزفری"
    val connectedText = if (isEnglish) "Connected" else "متصل"
    val disconnectedText = if (isEnglish) "Not connected" else "متصل نیست"
    val scan = if (isEnglish) "Refresh devices" else "به‌روزرسانی دستگاه‌ها"
    val equalizer = if (isEnglish) "Sound & equalizer" else "صدا و اکولایزر"
    val controls = if (isEnglish) "Music controls" else "کنترل موسیقی"
    val hint = if (isEnglish) "Pair your earbuds in Android Bluetooth settings first." else "ابتدا هندزفری را از تنظیمات بلوتوث اندروید جفت کنید."
    val mediaHint = if (isEnglish) "Controls the active music player on your phone." else "فرمان‌ها به برنامه پخش موسیقی فعال گوشی ارسال می‌شوند."
    val previous = if (isEnglish) "Previous" else "قبلی"
    val playPause = if (isEnglish) "Play / Pause" else "پخش / توقف"
    val next = if (isEnglish) "Next" else "بعدی"
    val voiceTitle = if (isEnglish) "Voice assistant" else "دستیار صوتی"
    val micLabel = if (isEnglish) "Voice commands • music may duck while listening" else "فرمان صوتی؛ هنگام شنود صدای موسیقی ممکن است کم شود"

    MaterialTheme(colorScheme = darkColorScheme(
        background = Night, surface = Color(0xFF151629), primary = Purple, secondary = Cyan
    )) {
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color(0xFF17112D), Night, Color(0xFF080D1C)))
            ).padding(20.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(title, color = Color.White, fontSize = 25.sp)
                        Text("NEON AUDIO EXPERIENCE", color = Cyan, fontSize = 10.sp, letterSpacing = 2.sp)
                    }
                    IconButton(onClick = { onLanguageChange(!isEnglish) }) {
                        Icon(Icons.Default.Language, contentDescription = "Language", tint = Purple)
                    }
                    Text(if (isEnglish) "EN" else "فا", color = Color.White)
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xAA20213B)),
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Default.Headphones, null, tint = Purple, modifier = Modifier.size(76.dp))
                        Text(if (isEnglish) "Your earbuds" else "هندزفری شما", color = Color.White, fontSize = 21.sp)
                        Text("$connectionTitle: ${if (headsetConnected) connectedText else disconnectedText}",
                            color = if (headsetConnected) Cyan else Color.LightGray)
                        Text("$pairedCount $pairedLabel", color = Color.LightGray, fontSize = 12.sp)
                        Text(hint, color = Color.LightGray, fontSize = 12.sp)
                        Button(onClick = { if (!permissionGranted) onRequestPermission() else onRefresh() }) {
                            Icon(Icons.Default.Bluetooth, null)
                            Spacer(Modifier.width(8.dp))
                            Text(scan)
                        }
                    }
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xDD17192D)),
                    shape = RoundedCornerShape(26.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(voiceTitle, color = Color.White, fontSize = 18.sp)
                        Box(
                            modifier = Modifier.size(76.dp).background(
                                if (isListening) Color(0xFFB8325C) else Purple,
                                CircleShape
                            ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Headphones, contentDescription = micLabel, tint = Color.White, modifier = Modifier.size(34.dp))
                        }
                        Text(micLabel, color = Cyan, fontSize = 12.sp)
                        Text(voiceStatus, color = Color.LightGray, fontSize = 12.sp)
                        Button(
                            onClick = onVoiceButtonClick,
                            enabled = !isListening,
                            colors = ButtonDefaults.buttonColors(containerColor = if (isListening) Color(0xFFB8325C) else Purple)
                        ) {
                            Icon(Icons.Default.Headphones, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (isEnglish) "Tap to speak" else "برای گفتن فرمان لمس کن")
                        }
                        OutlinedButton(onClick = onOpenAppSettings) {
                            Text(if (isEnglish) "Open app permission settings" else "تنظیم و فعال‌سازی مجوزها")
                        }
                        Text(
                            if (isEnglish) "Say: pause, resume, next, previous, volume up/down, mute, or play [song name]" else "بزن و بگو: توقف، ادامه، بعدی، قبلی، صدا رو زیاد/کم کن، بی‌صدا یا پخش آهنگ [نام آهنگ]",
                            color = Color.Gray, fontSize = 11.sp
                        )
                    }
                }

                InfoCard(Icons.Default.Equalizer, equalizer,
                    if (isEnglish) "Equalizer controls will be added in the next stage." else "کنترل‌های اکولایزر در مرحله بعد اضافه می‌شوند.")

                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xDD17192D)),
                    shape = RoundedCornerShape(26.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.MusicNote, null, tint = Cyan, modifier = Modifier.size(25.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(controls, color = Color.White, fontSize = 18.sp)
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MediaControl(Icons.Default.SkipPrevious, previous, { onMediaCommand("previous") }, false)
                            MediaControl(Icons.Default.PlayArrow, playPause, { onMediaCommand("play_pause") }, true)
                            MediaControl(Icons.Default.SkipNext, next, { onMediaCommand("next") }, false)
                        }
                        Text(mediaHint, color = Color.LightGray, fontSize = 11.sp)
                    }
                }
                Text("SILVER BUDS • v0.7.1", color = Color.Gray, fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

@Composable
private fun MediaControl(icon: ImageVector, label: String, onClick: () -> Unit, prominent: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledIconButton(
            onClick = onClick,
            modifier = Modifier.size(if (prominent) 76.dp else 60.dp),
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = if (prominent) Purple else Color(0xFF292B49),
                contentColor = Color.White
            )
        ) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(if (prominent) 38.dp else 28.dp))
        }
        Text(label, color = if (prominent) Color.White else Color.LightGray, fontSize = 11.sp)
    }
}

@Composable
private fun InfoCard(icon: ImageVector, title: String, subtitle: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xCC17192D)),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Cyan, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(14.dp))
            Column {
                Text(title, color = Color.White)
                Text(subtitle, color = Color.LightGray, fontSize = 11.sp)
            }
        }
    }
}
