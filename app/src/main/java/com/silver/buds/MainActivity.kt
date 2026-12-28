package com.silver.buds

import android.Manifest
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.media.AudioManager
import android.view.KeyEvent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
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
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        checkBluetoothPermission()
        setContent {
            var isEnglish by remember { mutableStateOf(false) }
            BudsScreen(
                isEnglish = isEnglish,
                onLanguageChange = { isEnglish = it },
                pairedCount = pairedCount,
                headsetConnected = headsetConnected,
                permissionGranted = permissionGranted,
                onRequestPermission = { checkBluetoothPermission() },
                onRefresh = { refreshPairedDevices() },
                onMediaCommand = { command -> dispatchMediaCommand(command) }
            )
        }
    }

    override fun onStart() {
        super.onStart()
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
        runCatching { unregisterReceiver(bluetoothReceiver) }
        super.onStop()
    }

    private fun checkBluetoothPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val permission = Manifest.permission.BLUETOOTH_CONNECT
            if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) {
                permissionGranted = true
                refreshPairedDevices()
            } else permissionLauncher.launch(permission)
        } else {
            permissionGranted = true
            refreshPairedDevices()
        }
    }

    private fun dispatchMediaCommand(command: String) {
        val keyCode = when (command) {
            "play_pause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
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
    onMediaCommand: (String) -> Unit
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
                            MediaControl(
                                icon = Icons.Default.SkipPrevious,
                                label = previous,
                                onClick = { onMediaCommand("previous") },
                                prominent = false
                            )
                            MediaControl(
                                icon = Icons.Default.PlayArrow,
                                label = playPause,
                                onClick = { onMediaCommand("play_pause") },
                                prominent = true
                            )
                            MediaControl(
                                icon = Icons.Default.SkipNext,
                                label = next,
                                onClick = { onMediaCommand("next") },
                                prominent = false
                            )
                        }
                        Text(mediaHint, color = Color.LightGray, fontSize = 11.sp)
                    }
                }
                Text("SILVER BUDS • v0.4.2", color = Color.Gray, fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

@Composable
private fun MediaControl(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    prominent: Boolean
) {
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
