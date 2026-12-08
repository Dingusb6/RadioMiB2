package com.passat.mibradio

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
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
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

@SuppressLint("MissingPermission")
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
            HybridStation("RMF FM", 98000, "https://rs6-krk2.rmfstream.pl/RMFFM48", "https://upload.wikimedia.org/wikipedia/commons/thumb/a/a7/RMF_FM_logo.svg/512px-RMF_FM_logo.svg.png"),
            HybridStation("Radio ZET", 107500, "https://zt01.cdn.eurozet.pl/zet-net.mp3", "https://upload.wikimedia.org/wikipedia/commons/thumb/5/50/Radio_ZET_logo.svg/512px-Radio_ZET_logo.svg.png"),
            HybridStation("Yanosik EDM", 101200, "https://stream.open.fm/166", "https://open.fm/favicon.ico"),
            HybridStation("Antyradio", 94000, "https://an01.cdn.eurozet.pl/ant-waw.mp3", "https://upload.wikimedia.org/wikipedia/commons/thumb/4/45/Antyradio_logo.svg/512px-Antyradio_logo.svg.png"),
            HybridStation("Radio Eska", 105600, "https://ic1.smcdn.pl/2380-1.mp3", "https://upload.wikimedia.org/wikipedia/commons/thumb/0/07/Radio_Eska_logo.svg/512px-Radio_Eska_logo.svg.png"),
            HybridStation("RMF MAXX", 95800, "https://rs101-krk.rmfstream.pl/RMFMAXXX48", "https://upload.wikimedia.org/wikipedia/commons/thumb/d/d3/RMF_MAXX_logo.svg/512px-RMF_MAXX_logo.svg.png"),
            HybridStation("VOX FM", 104400, "https://ic1.smcdn.pl/3990-1.mp3", "https://upload.wikimedia.org/wikipedia/commons/thumb/4/4e/VOX_FM_logo.svg/512px-VOX_FM_logo.svg.png"),
            HybridStation("Meloradio", 97800, "https://ml01.cdn.eurozet.pl/mel-net.mp3", "https://upload.wikimedia.org/wikipedia/commons/thumb/8/87/Meloradio_logo.svg/512px-Meloradio_logo.svg.png"),
            HybridStation("Radio Pogoda", 88400, "https://stream10.radioagora.pl/tuba38-1.mp3", "https://upload.wikimedia.org/wikipedia/commons/thumb/5/59/Radio_Pogoda_logo.svg/512px-Radio_Pogoda_logo.svg.png"),
            HybridStation("TOK FM", 97700, "https://stream10.radioagora.pl/tuba10-1.mp3", "https://upload.wikimedia.org/wikipedia/commons/thumb/f/f1/TOK_FM_logo.svg/512px-TOK_FM_logo.svg.png")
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
    var isPlaying by remember { mutableStateOf(true) }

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

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                val title = mediaMetadata.title?.toString()
                val artist = mediaMetadata.artist?.toString()
                if (!title.isNullOrBlank()) {
                    trackOrRadioText = if (!artist.isNullOrBlank()) "$artist - $title" else title
                }
                mediaMetadata.artworkUri?.let {
                    currentCoverUrl = it.toString()
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing && trackOrRadioText == "Łączenie ze strumieniem...") {
                    trackOrRadioText = stations.getOrNull(currentIndex)?.name ?: "Radio Internetowe"
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(currentIndex, isFmMode) {
        val station = stations.getOrNull(currentIndex) ?: return@LaunchedEffect
        fmFreqSlider = station.fmFrequencyKhz / 1000f
        currentCoverUrl = null
        if (!isFmMode) {
            trackOrRadioText = "Łączenie ze strumieniem..."
            try {
                exoPlayer.setMediaItem(MediaItem.fromUri(station.streamUrl))
                exoPlayer.prepare()
                exoPlayer.play()
            } catch (e: Exception) {
                trackOrRadioText = "Błąd strumienia: ${station.name}"
            }
        } else {
            exoPlayer.pause()
            trackOrRadioText = "FM ${String.format(Locale.US, "%.1f", fmFreqSlider)} MHz"
        }
    }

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
        val locationListener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                scope.launch(Dispatchers.IO) {
                    try {
                        @Suppress("DEPRECATION")
                        val geocoder = Geocoder(context, Locale.getDefault())
                        @Suppress("DEPRECATION")
                        val addresses = geocoder.getFromLocation(location.latitude, location.longitude, 1)
                        val street = addresses?.firstOrNull()?.thoroughfare
                            ?: addresses?.firstOrNull()?.locality
                        if (!street.isNullOrBlank()) {
                            withContext(Dispatchers.Main) {
                                fullStreetName = street
                            }
                        }
                    } catch (_: Exception) {
                    }
                }
            }
            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }

        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (hasFine || hasCoarse) {
            try {
                if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 5000L, 10f, locationListener)
                } else if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                    locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000L, 10f, locationListener)
                }
            } catch (_: Exception) {
                fullStreetName = "Brak sygnału GPS"
            }
        } else {
            fullStreetName = "Brak uprawnień GPS"
        }

        onDispose {
            try {
                locationManager.removeUpdates(locationListener)
            } catch (_: Exception) {
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0D12))
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent()
                        lastTouchTime = System.currentTimeMillis()
                    }
                }
            }
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            MibTopBar(
                currentTime = currentTime,
                streetName = fullStreetName,
                outsideTemp = outsideTemp,
                isFmMode = isFmMode,
                onToggleMode = { isFmMode = !isFmMode }
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                when (currentScreen) {
                    AppScreen.RADIO -> MibRadioScreen(
                        stations = stations,
                        currentIndex = currentIndex,
                        isFmMode = isFmMode,
                        fmFreqSlider = fmFreqSlider,
                        showFmScaleBar = showFmScaleBar,
                        trackOrRadioText = trackOrRadioText,
                        currentCoverUrl = currentCoverUrl,
                        showCoverOnTile = showCoverOnTile,
                        isPlaying = isPlaying,
                        onSelectStation = { idx ->
                            currentIndex = idx
                            lastTouchTime = System.currentTimeMillis()
                        },
                        onPrevStation = {
                            currentIndex = if (currentIndex - 1 < 0) stations.lastIndex else currentIndex - 1
                            lastTouchTime = System.currentTimeMillis()
                        },
                        onNextStation = {
                            currentIndex = if (currentIndex + 1 > stations.lastIndex) 0 else currentIndex + 1
                            lastTouchTime = System.currentTimeMillis()
                        },
                        onTogglePlayPause = {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            lastTouchTime = System.currentTimeMillis()
                        },
                        onToggleCover = { showCoverOnTile = !showCoverOnTile },
                        onToggleFmScale = { showFmScaleBar = !showFmScaleBar },
                        onFmSliderChange = { newFreq ->
                            fmFreqSlider = newFreq
                            trackOrRadioText = "FM ${String.format(Locale.US, "%.1f", newFreq)} MHz"
                        }
                    )

                    AppScreen.MENU -> MibMenuScreen(
                        onNavigate = { target -> currentScreen = target },
                        onOpenNotificationSettings = {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        }
                    )

                    AppScreen.SEARCH -> MibSearchScreen(
                        stations = stations,
                        currentIndex = currentIndex,
                        onSelectAndBack = { idx ->
                            currentIndex = idx
                            currentScreen = AppScreen.RADIO
                        }
                    )

                    AppScreen.NAV -> MibNavScreen(
                        streetName = fullStreetName,
                        onLaunchExternalNav = {
                            val launchIntent = context.packageManager.getLaunchIntentForPackage("pl.neptis.yanosik.mobi.android")
                                ?: context.packageManager.getLaunchIntentForPackage("com.google.android.apps.maps")
                            if (launchIntent != null) {
                                context.startActivity(launchIntent)
                            } else {
                                Toast.makeText(context, "Brak zainstalowanej nawigacji", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )

                    AppScreen.CLIMATE -> MibClimateScreen(
                        leftTemp = leftTemp,
                        rightTemp = rightTemp,
                        fanSpeed = fanSpeed,
                        isAcSync = isAcSync,
                        isAcOff = isAcOff,
                        leftSeatHeat = leftSeatHeat,
                        rightSeatHeat = rightSeatHeat,
                        onLeftTempChange = {
                            leftTemp = it
                            if (isAcSync) rightTemp = it
                        },
                        onRightTempChange = {
                            rightTemp = it
                            isAcSync = false
                        },
                        onFanChange = { fanSpeed = it },
                        onToggleSync = {
                            isAcSync = !isAcSync
                            if (isAcSync) rightTemp = leftTemp
                        },
                        onToggleOff = { isAcOff = !isAcOff },
                        onLeftSeatToggle = { leftSeatHeat = (leftSeatHeat + 1) % 4 },
                        onRightSeatToggle = { rightSeatHeat = (rightSeatHeat + 1) % 4 }
                    )

                    AppScreen.CAR -> MibCarScreen(
                        fuelLiters = fuelLiters,
                        avgConsumption = avgConsumption,
                        outsideTemp = outsideTemp,
                        batteryVoltage = batteryVoltage,
                        doorsStatus = doorsStatus,
                        onFuelChange = { fuelLiters = it },
                        onConsumptionChange = { avgConsumption = it }
                    )

                    AppScreen.AMBIENT -> MibAmbientScreen(
                        isAmbientOn = isAmbientOn,
                        ambientColor = ambientColor,
                        ambientBrightness = ambientBrightness,
                        connectedCount = connectedBleGatts.size,
                        onToggleAmbient = { isAmbientOn = !isAmbientOn },
                        onColorChange = { ambientColor = it },
                        onBrightnessChange = { ambientBrightness = it },
                        onScanBle = {
                            scanAndConnectBle(context, connectedBleGatts)
                        }
                    )
                }
            }

            AnimatedVisibility(
                visible = controlsVisible || currentScreen != AppScreen.RADIO,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                MibBottomNavBar(
                    currentScreen = currentScreen,
                    onSelectScreen = { screen ->
                        currentScreen = screen
                        lastTouchTime = System.currentTimeMillis()
                    }
                )
            }
        }

        AnimatedVisibility(
            visible = yanosikAlert != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 56.dp)
        ) {
            yanosikAlert?.let { alert ->
                YanosikAlertBanner(
                    event = alert,
                    onDismiss = { YanosikAlertState.activeAlert.value = null }
                )
            }
        }
    }
}

@Composable
fun MibTopBar(
    currentTime: String,
    streetName: String,
    outsideTemp: String,
    isFmMode: Boolean,
    onToggleMode: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(Color(0xFF11161F))
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.Radio,
                contentDescription = null,
                tint = Color(0xFF00B0FF),
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (isFmMode) "TUNER FM" else "RADIO ONLINE",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFF1E2736))
                    .clickable { onToggleMode() }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.Navigation,
                contentDescription = null,
                tint = Color(0xFF64B5F6),
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = streetName,
                color = Color(0xFFB0BEC5),
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = outsideTemp,
                color = Color(0xFF90CAF9),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.width(16.dp))
            Text(
                text = currentTime,
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MibRadioScreen(
    stations: List<HybridStation>,
    currentIndex: Int,
    isFmMode: Boolean,
    fmFreqSlider: Float,
    showFmScaleBar: Boolean,
    trackOrRadioText: String,
    currentCoverUrl: String?,
    showCoverOnTile: Boolean,
    isPlaying: Boolean,
    onSelectStation: (Int) -> Unit,
    onPrevStation: () -> Unit,
    onNextStation: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onToggleCover: () -> Unit,
    onToggleFmScale: () -> Unit,
    onFmSliderChange: (Float) -> Unit
) {
    val activeStation = stations.getOrNull(currentIndex) ?: stations.first()

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onPrevStation,
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF161D29))
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = "Poprzednia",
                    tint = Color.White,
                    modifier = Modifier.size(38.dp)
                )
            }

            Spacer(modifier = Modifier.width(16.dp))

            Box(
                modifier = Modifier
                    .size(210.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF1E293B), Color(0xFF0F172A))
                        )
                    )
                    .border(2.dp, Color(0xFF00B0FF), RoundedCornerShape(18.dp))
                    .combinedClickable(
                        onClick = onTogglePlayPause,
                        onLongClick = onToggleCover
                    ),
                contentAlignment = Alignment.Center
            ) {
                val imageToLoad = if (showCoverOnTile && !currentCoverUrl.isNullOrBlank()) {
                    currentCoverUrl
                } else {
                    activeStation.logoUrl
                }

                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(imageToLoad)
                        .crossfade(true)
                        .build(),
                    contentDescription = activeStation.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp)
                )

                if (!isPlaying && !isFmMode) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Pause,
                            contentDescription = "Pauza",
                            tint = Color.White,
                            modifier = Modifier.size(54.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(24.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = activeStation.name,
                    color = Color.White,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = String.format(Locale.US, "%.1f MHz • RDS", fmFreqSlider),
                    color = Color(0xFF00B0FF),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = trackOrRadioText,
                    color = Color(0xFFCFD8DC),
                    fontSize = 18.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AssistChip(
                        onClick = onToggleFmScale,
                        label = { Text("Skala FM", color = Color.White) },
                        colors = AssistChipDefaults.assistChipColors(containerColor = Color(0xFF1E2736))
                    )
                    AssistChip(
                        onClick = onToggleCover,
                        label = { Text(if (showCoverOnTile) "Logo stacji" else "Okładka", color = Color.White) },
                        colors = AssistChipDefaults.assistChipColors(containerColor = Color(0xFF1E2736))
                    )
                }
            }

            Spacer(modifier = Modifier.width(16.dp))

            IconButton(
                onClick = onNextStation,
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF161D29))
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "Następna",
                    tint = Color.White,
                    modifier = Modifier.size(38.dp)
                )
            }
        }

        if (showFmScaleBar) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF131A24))
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("87.5 MHz", color = Color.Gray, fontSize = 12.sp)
                    Text(
                        String.format(Locale.US, "%.1f MHz", fmFreqSlider),
                        color = Color(0xFF00B0FF),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Text("108.0 MHz", color = Color.Gray, fontSize = 12.sp)
                }
                Slider(
                    value = fmFreqSlider,
                    onValueChange = onFmSliderChange,
                    valueRange = 87.5f..108.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color(0xFF00B0FF),
                        activeTrackColor = Color(0xFF00B0FF)
                    )
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(82.dp)
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            stations.take(6).forEachIndexed { idx, st ->
                val selected = idx == currentIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) Color(0xFF1B3554) else Color(0xFF141B26))
                        .border(
                            width = if (selected) 2.dp else 1.dp,
                            color = if (selected) Color(0xFF00B0FF) else Color(0xFF263244),
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable { onSelectStation(idx) }
                        .padding(6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "${idx + 1}",
                            color = if (selected) Color(0xFF00B0FF) else Color.Gray,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = st.name,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MibBottomNavBar(
    currentScreen: AppScreen,
    onSelectScreen: (AppScreen) -> Unit
) {
    val items = listOf(
        Triple(AppScreen.RADIO, "RADIO", Icons.Default.Radio),
        Triple(AppScreen.SEARCH, "STACJE", Icons.AutoMirrored.Filled.List),
        Triple(AppScreen.NAV, "NAWIGACJA", Icons.Default.Navigation),
        Triple(AppScreen.CLIMATE, "KLIMA", Icons.Default.AcUnit),
        Triple(AppScreen.CAR, "CAR", Icons.Default.DirectionsCar),
        Triple(AppScreen.AMBIENT, "AMBIENT", Icons.Default.Lightbulb),
        Triple(AppScreen.MENU, "MENU", Icons.Default.GridView)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(62.dp)
            .background(Color(0xFF0E131B))
            .border(1.dp, Color(0xFF1F2937)),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEach { (screen, label, icon) ->
            val active = currentScreen == screen
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable { onSelectScreen(screen) }
                    .background(if (active) Color(0xFF162436) else Color.Transparent),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (active) Color(0xFF00B0FF) else Color(0xFF90A4AE),
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = label,
                    color = if (active) Color.White else Color(0xFF90A4AE),
                    fontSize = 11.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                )
            }
        }
    }
}

@Composable
fun YanosikAlertBanner(
    event: YanosikEvent,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier
            .widthIn(min = 340.dp, max = 560.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF1B1F2A))
            .border(2.dp, Color(0xFFFF3D00), RoundedCornerShape(16.dp))
            .clickable { onDismiss() }
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(Color.White)
                .border(5.dp, Color(0xFFD50000), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = event.speedLimit,
                color = Color.Black,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = event.title,
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = event.distance,
                color = Color(0xFFFFAB91),
                fontSize = 15.sp
            )
        }
        Icon(
            imageVector = Icons.Default.Close,
            contentDescription = "Zamknij",
            tint = Color.Gray
        )
    }
}

@Composable
fun MibMenuScreen(
    onNavigate: (AppScreen) -> Unit,
    onOpenNotificationSettings: () -> Unit
) {
    val tiles = listOf(
        Triple("Radio", Icons.Default.Radio, AppScreen.RADIO),
        Triple("Lista Stacji", Icons.AutoMirrored.Filled.List, AppScreen.SEARCH),
        Triple("Nawigacja", Icons.Default.Navigation, AppScreen.NAV),
        Triple("Klimatyzacja", Icons.Default.AcUnit, AppScreen.CLIMATE),
        Triple("Samochód", Icons.Default.DirectionsCar, AppScreen.CAR),
        Triple("Ambiente", Icons.Default.Lightbulb, AppScreen.AMBIENT)
    )

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tiles.forEach { (title, icon, target) ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .height(170.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xFF151D2B))
                        .border(1.dp, Color(0xFF29384D), RoundedCornerShape(18.dp))
                        .clickable { onNavigate(target) }
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = Color(0xFF00B0FF),
                        modifier = Modifier.size(46.dp)
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        Button(
            onClick = onOpenNotificationSettings,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B)),
            modifier = Modifier.align(Alignment.End)
        ) {
            Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = Color(0xFF00B0FF))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Uprawnienia powiadomień Yanosik", color = Color.White)
        }
    }
}

@Composable
fun MibSearchScreen(
    stations: List<HybridStation>,
    currentIndex: Int,
    onSelectAndBack: (Int) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        itemsIndexed(stations) { idx, st ->
            val selected = idx == currentIndex
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) Color(0xFF1A3350) else Color(0xFF141B26))
                    .border(1.dp, if (selected) Color(0xFF00B0FF) else Color(0xFF222D3D), RoundedCornerShape(12.dp))
                    .clickable { onSelectAndBack(idx) }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${idx + 1}.",
                        color = Color(0xFF00B0FF),
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Text(
                        text = st.name,
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(
                    text = String.format(Locale.US, "%.1f MHz", st.fmFrequencyKhz / 1000f),
                    color = Color(0xFF90A4AE),
                    fontSize = 15.sp
                )
            }
        }
    }
}

@Composable
fun MibNavScreen(
    streetName: String,
    onLaunchExternalNav: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF121822))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.Explore,
            contentDescription = null,
            tint = Color(0xFF00B0FF),
            modifier = Modifier.size(64.dp)
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "Aktualna pozycja GPS",
            color = Color(0xFF90A4AE),
            fontSize = 16.sp
        )
        Text(
            text = streetName,
            color = Color.White,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = onLaunchExternalNav,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00B0FF)),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(Icons.Default.Navigation, contentDescription = null, tint = Color.Black)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Uruchom Yanosik / Mapy", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
    }
}

@Composable
fun MibClimateScreen(
    leftTemp: Float,
    rightTemp: Float,
    fanSpeed: Int,
    isAcSync: Boolean,
    isAcOff: Boolean,
    leftSeatHeat: Int,
    rightSeatHeat: Int,
    onLeftTempChange: (Float) -> Unit,
    onRightTempChange: (Float) -> Unit,
    onFanChange: (Int) -> Unit,
    onToggleSync: () -> Unit,
    onToggleOff: () -> Unit,
    onLeftSeatToggle: () -> Unit,
    onRightSeatToggle: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF121822))
            .padding(20.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("KIEROWCA", color = Color.Gray, fontSize = 13.sp)
            IconButton(onClick = { if (leftTemp < 28f) onLeftTempChange(leftTemp + 0.5f) }) {
                Icon(Icons.Default.KeyboardArrowUp, contentDescription = null, tint = Color(0xFFFF5252), modifier = Modifier.size(36.dp))
            }
            Text(
                text = if (isAcOff) "OFF" else String.format(Locale.US, "%.1f°", leftTemp),
                color = Color.White,
                fontSize = 36.sp,
                fontWeight = FontWeight.Bold
            )
            IconButton(onClick = { if (leftTemp > 16f) onLeftTempChange(leftTemp - 0.5f) }) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = Color(0xFF40C4FF), modifier = Modifier.size(36.dp))
            }
            Button(
                onClick = onLeftSeatToggle,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (leftSeatHeat > 0) Color(0xFFD50000) else Color(0xFF1E293B)
                )
            ) {
                Text("Fotel L: $leftSeatHeat/3", color = Color.White)
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("NAWIEW: $fanSpeed / 7", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = { if (fanSpeed > 1) onFanChange(fanSpeed - 1) },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B))
                ) { Text("-", fontSize = 22.sp, color = Color.White) }
                Button(
                    onClick = { if (fanSpeed < 7) onFanChange(fanSpeed + 1) },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B))
                ) { Text("+", fontSize = 22.sp, color = Color.White) }
            }
            Spacer(modifier = Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = onToggleSync,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isAcSync) Color(0xFF00B0FF) else Color(0xFF1E293B)
                    )
                ) { Text("SYNC", color = if (isAcSync) Color.Black else Color.White, fontWeight = FontWeight.Bold) }

                Button(
                    onClick = onToggleOff,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isAcOff) Color(0xFFD50000) else Color(0xFF1E293B)
                    )
                ) { Text("OFF", color = Color.White, fontWeight = FontWeight.Bold) }
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("PASAŻER", color = Color.Gray, fontSize = 13.sp)
            IconButton(onClick = { if (rightTemp < 28f) onRightTempChange(rightTemp + 0.5f) }) {
                Icon(Icons.Default.KeyboardArrowUp, contentDescription = null, tint = Color(0xFFFF5252), modifier = Modifier.size(36.dp))
            }
            Text(
                text = if (isAcOff) "OFF" else String.format(Locale.US, "%.1f°", rightTemp),
                color = Color.White,
                fontSize = 36.sp,
                fontWeight = FontWeight.Bold
            )
            IconButton(onClick = { if (rightTemp > 16f) onRightTempChange(rightTemp - 0.5f) }) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = Color(0xFF40C4FF), modifier = Modifier.size(36.dp))
            }
            Button(
                onClick = onRightSeatToggle,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (rightSeatHeat > 0) Color(0xFFD50000) else Color(0xFF1E293B)
                )
            ) {
                Text("Fotel P: $rightSeatHeat/3", color = Color.White)
            }
        }
    }
}

@Composable
fun MibCarScreen(
    fuelLiters: Int,
    avgConsumption: Float,
    outsideTemp: String,
    batteryVoltage: String,
    doorsStatus: String,
    onFuelChange: (Int) -> Unit,
    onConsumptionChange: (Float) -> Unit
) {
    val estimatedRange = ((fuelLiters / avgConsumption) * 100).toInt()

    Row(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF121822))
            .padding(20.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("DANE POJAZDU (PASSAT MIB)", color = Color(0xFF00B0FF), fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text("Zasięg szacowany: $estimatedRange km", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text("Paliwo w zbiorniku: $fuelLiters L", color = Color(0xFFB0BEC5), fontSize = 16.sp)
            Slider(
                value = fuelLiters.toFloat(),
                onValueChange = { onFuelChange(it.toInt()) },
                valueRange = 1f..66f
            )
            Text("Średnie spalanie: ${String.format(Locale.US, "%.1f", avgConsumption)} L/100km", color = Color(0xFFB0BEC5), fontSize = 16.sp)
            Slider(
                value = avgConsumption,
                onValueChange = onConsumptionChange,
                valueRange = 4.0f..15.0f
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF182232))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("STATUS SYSTEMÓW", color = Color(0xFF00B0FF), fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text("Akumulator: $batteryVoltage", color = Color.White, fontSize = 18.sp)
            Text("Temperatura zewn.: $outsideTemp", color = Color.White, fontSize = 18.sp)
            Text("Nadwozie: $doorsStatus", color = Color(0xFF00E676), fontSize = 16.sp)
        }
    }
}

@Composable
fun MibAmbientScreen(
    isAmbientOn: Boolean,
    ambientColor: Color,
    ambientBrightness: Float,
    connectedCount: Int,
    onToggleAmbient: () -> Unit,
    onColorChange: (Color) -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onScanBle: () -> Unit
) {
    val presetColors = listOf(
        Color(0xFF00E676),
        Color(0xFF00B0FF),
        Color(0xFFFF3D00),
        Color(0xFFD500F9),
        Color(0xFFFFEA00),
        Color.White
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF121822))
            .padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("OŚWIETLENIE AMBIENTE (BLE: $connectedCount)", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onScanBle, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B))) {
                    Text("Skanuj BLE", color = Color.White)
                }
                Switch(checked = isAmbientOn, onCheckedChange = { onToggleAmbient() })
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            presetColors.forEach { color ->
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(color)
                        .border(
                            width = if (ambientColor == color) 4.dp else 1.dp,
                            color = if (ambientColor == color) Color.White else Color.Gray,
                            shape = CircleShape
                        )
                        .clickable { onColorChange(color) }
                )
            }
        }

        Column {
            Text("Jasność: ${(ambientBrightness * 100).toInt()}%", color = Color.White, fontSize = 16.sp)
            Slider(
                value = ambientBrightness,
                onValueChange = onBrightnessChange,
                valueRange = 0.05f..1.0f
            )
        }
    }
}

@SuppressLint("MissingPermission")
fun scanAndConnectBle(context: Context, connectedBleGatts: MutableList<BluetoothGatt>) {
    try {
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = btManager?.adapter ?: return
        val scanner = adapter.bluetoothLeScanner ?: return
        Toast.makeText(context, "Skanowanie listew LED BLE...", Toast.LENGTH_SHORT).show()
        scanner.startScan(object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device
                val name = device.name ?: return
                if (name.contains("LED", ignoreCase = true) || name.contains("ELK", ignoreCase = true)) {
                    scanner.stopScan(this)
                    device.connectGatt(context, false, object : BluetoothGattCallback() {
                        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                            if (newState == BluetoothGatt.STATE_CONNECTED && !connectedBleGatts.contains(gatt)) {
                                connectedBleGatts.add(gatt)
                            }
                        }
                    })
                }
            }
        })
    } catch (_: Exception) {
        Toast.makeText(context, "Sprawdź uprawnienia Bluetooth", Toast.LENGTH_SHORT).show()
    }
}
