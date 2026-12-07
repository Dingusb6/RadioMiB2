package com.passat.mibradio

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.*

data class HybridStation(
    val name: String,
    val fmFrequencyKhz: Int,
    val streamUrl: String,
    val logoUrl: String
)

data class YanosikEvent(
    val title: String,
    val speedLimit: String,
    val distance: String
)

object YanosikAlertState {
    val activeAlert = MutableStateFlow<YanosikEvent?>(null)
}

class YanosikListenerService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == "pl.neptis.yanosik.mobi.android") {
            val extras = sbn.notification.extras
            val title = extras.getString("android.title") ?: "Kontrola prędkości"
            val text = extras.getCharSequence("android.text")?.toString() ?: "za 400 m"
            val speedRegex = Regex("\\b(30|40|50|60|70|80|90|100|110|120|140)\\b")
            val speed = speedRegex.find("$title $text")?.value ?: "50"
            YanosikAlertState.activeAlert.value = YanosikEvent(title, speed, text)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName == "pl.neptis.yanosik.mobi.android") {
            YanosikAlertState.activeAlert.value = null
        }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PassatMibCompleteApp()
        }
    }
}

enum class AppScreen { RADIO, MENU, SEARCH, NAV, CLIMATE, CAR, AMBIENT }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PassatMibCompleteApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    LaunchedEffect(Unit) {
        val perms = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms.add(Manifest.permission.BLUETOOTH_SCAN)
            perms.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    val stations = remember {
        mutableStateListOf(
            HybridStation("RMF FM", 98000, "https://rmfstream.pl", "https://wikimedia.org"),
            HybridStation("Radio ZET", 107500, "https://redcdn.pl", "https://wikimedia.org"),
            HybridStation("Yanosik EDM", 101200, "https://open.fm", "https://googleusercontent.com"),
            HybridStation("Antyradio", 94000, "https://eurozet.pl", "https://wikimedia.org"),
            HybridStation("Radio Eska", 105600, "https://smcdn.pl", "https://wikimedia.org"),
            HybridStation("RMF MAXX", 95800, "https://rmfstream.pl", "https://wikimedia.org"),
            HybridStation("VOX FM", 104400, "https://smcdn.pl", "https://wikimedia.org"),
            HybridStation("Meloradio", 97800, "https://eurozet.pl", "https://wikimedia.org"),
            HybridStation("Radio Pogoda", 88400, "https://radiostream.pl", "https://wikimedia.org"),
            HybridStation("TOK FM", 97700, "https://radiostream.pl", "https://wikimedia.org")
        )
    }

    var currentScreen by remember { mutableStateOf(AppScreen.RADIO) }
    var currentIndex by remember { mutableIntStateOf(0) }
    var isFmMode by remember { mutableStateOf(false) }
    var showFmScaleBar by remember { mutableStateOf(false) }
    var fmFreqSlider by remember { mutableFloatStateOf(98.0f) }

    var showCoverOnTile by remember { mutableStateOf(false) }
    var currentCoverUrl by remember { mutableStateOf<String?>(null) }
    var trackOrRadioText by remember { mutableStateOf("Łączenie ze strumieniem...") }

    var currentTime by remember { mutableStateOf("10:05") }
    var fullStreetName by remember { mutableStateOf("Szukanie ulicy GPS...") }

    var controlsVisible by remember { mutableStateOf(true) }
    var lastTouchTime by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val yanosikAlert by YanosikAlertState.activeAlert.collectAsState()

    var fuelLiters by remember { mutableIntStateOf(38) }
    var avgConsumption by remember { mutableFloatStateOf(6.5f) }
    var outsideTemp by remember { mutableStateOf("14.5°C") }
    var batteryVoltage by remember { mutableStateOf("14.2 V") }
    var doorsStatus by remember { mutableStateOf("Wszystkie drzwi zamknięte") }

    var leftTemp by remember { mutableFloatStateOf(20.0f) }
    var rightTemp by remember { mutableFloatStateOf(20.0f) }
    var fanSpeed by remember { mutableIntStateOf(3) }
    var isAcSync by remember { mutableStateOf(true) }
    var isAcOff by remember { mutableStateOf(false) }
    var leftSeatHeat by remember { mutableIntStateOf(0) }
    var rightSeatHeat by remember { mutableIntStateOf(0) }

    var isAmbientOn by remember { mutableStateOf(true) }
    var ambientColor by remember { mutableStateOf(Color(0xFF00E676)) }
    var ambientBrightness by remember { mutableFloatStateOf(0.85f) }
    val connectedBleGatts = remember { mutableStateListOf<BluetoothGatt>() }

    LaunchedEffect(lastTouchTime, currentScreen) {
        controlsVisible = true
        if (currentScreen == AppScreen.RADIO) {
            delay(10_000L)
            controlsVisible = false
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            currentTime = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            delay(10000)
        }
    }

    DisposableEffect(context) {
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
