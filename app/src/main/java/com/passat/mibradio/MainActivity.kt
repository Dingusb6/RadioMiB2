package com.passat.mibradio

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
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
            HybridStation("RMF FM", 98000, "https://rs6-krk2.rmfstream.pl/RMFFM48", "https://upload.wikimedia.org/wikipedia/commons/thumb/3/3e/RMF_FM_logo.svg/512px-RMF_FM_logo.svg.png"),
            HybridStation("Radio ZET", 107500, "https://zt01.cdn.eurozet.pl/zet-net.mp3", "https://upload.wikimedia.org/wikipedia/commons/thumb/5/53/Radio_ZET_logo.svg/512px-Radio_ZET_logo.svg.png"),
            HybridStation("Yanosik EDM", 101200, "https://stream.open.fm/166", "https://open.fm/favicon.ico"),
            HybridStation("Antyradio", 94000, "https://an01.cdn.eurozet.pl/ant-waw.mp3", "https://upload.wikimedia.org/wikipedia/commons/thumb/4/4e/Antyradio_logo.svg/512px-Antyradio_logo.svg.png"),
            HybridStation("Radio Eska", 105600, "https://ic1.smcdn.pl/2380-1.mp3", "https://upload.wikimedia.org/wikipedia/commons/thumb/8/87/Radio_Eska_logo.svg/512px-Radio_Eska_logo.svg.png"),
            HybridStation("RMF MAXX", 95800, "https://rs101-krk.rmfstream.pl/RMFMAXXX48", "https://upload.wikimedia.org/wikipedia/commons/thumb/c/c8/RMF_MAXX_logo.svg/512px-RMF_MAXX_logo.svg.png"),
            HybridStation("VOX FM", 104400, "https://ic1.smcdn.pl/3990-1.mp3", "https://upload.wikimedia.org/wikipedia/commons/thumb/4/45/VOX_FM_logo.svg/512px-VOX_FM_logo.svg.png"),
            HybridStation("Meloradio", 97800, "https://ml01.cdn.eurozet.pl/mel-net.mp3", "https://upload.wikimedia.org/wikipedia/commons/thumb/1/12/Meloradio_logo.svg/512px-Meloradio_logo.svg.png"),
            HybridStation("Radio Pogoda", 88400, "https://stream.rcs.revma.com/7889323273uv", "https://upload.wikimedia.org/wikipedia/commons/thumb/2/26/Radio_Pogoda_logo.svg/512px-Radio_Pogoda_logo.svg.png"),
            HybridStation("TOK FM", 97700, "https://radiostream.pl/tuba10-1.mp3", "https://upload.wikimedia.org/wikipedia/commons/thumb/e/e5/Tok_FM_logo.svg/512px-Tok_FM_logo.svg.png")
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

    var searchQuery by remember { mutableStateOf("") }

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
                trackOrRadioText = when {
                    !artist.isNullOrBlank() && !title.isNullOrBlank() -> "$artist - $title"
                    !title.isNullOrBlank() -> title
                    else -> stations.getOrNull(currentIndex)?.name ?: "Radio Internetowe"
                }
                mediaMetadata.artworkUri?.let { uri ->
                    currentCoverUrl = uri.toString()
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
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
        if (!isFmMode) {
            trackOrRadioText = "Łączenie: ${station.name}..."
            currentCoverUrl = station.logoUrl
            val item = MediaItem.fromUri(station.streamUrl)
            exoPlayer.setMediaItem(item)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        } else {
            exoPlayer.pause()
            trackOrRadioText = "Tuner FM: ${String.format(Locale.US, "%.1f", fmFreqSlider)} MHz"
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
        val locationListener = LocationListener { location ->
            try {
                @Suppress("DEPRECATION")
                val geocoder = Geocoder(context, Locale("pl", "PL"))
                @Suppress("DEPRECATION")
                val addresses = geocoder.getFromLocation(location.latitude, location.longitude, 1)
                if (!addresses.isNullOrEmpty()) {
                    val addr = addresses[0]
                    val street = addr.thoroughfare ?: addr.featureName ?: ""
                    val city = addr.locality ?: ""
                    fullStreetName = listOf(street, city).filter { it.isNotBlank() }.joinToString(", ")
                        .ifBlank { "Pozycja GPS aktywna" }
                }
            } catch (_: Exception) {
                fullStreetName = String.format(Locale.US, "%.4f, %.4f", location.latitude, location.longitude)
            }
        }

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            try {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 5000L, 10f, locationListener)
            } catch (_: Exception) {
            }
        }

        onDispose {
            try {
                locationManager.removeUpdates(locationListener)
            } catch (_: Exception) {
            }
            connectedBleGatts.forEach {
                try {
                    @SuppressLint("MissingPermission")
                    it.close()
                } catch (_: Exception) {
                }
            }
        }
    }

    val mibBg = Color(0xFF0A0D12)
    val mibCard = Color(0xFF151B24)
    val mibAccent = if (isAmbientOn) ambientColor else Color(0xFF00B0FF)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(mibBg)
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
            // Górny pasek statusu VW MIB
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .background(Color(0xFF0F141C))
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Navigation,
                        contentDescription = null,
                        tint = mibAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = fullStreetName,
                        color = Color.White,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 360.dp)
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = outsideTemp,
                        color = Color(0xFFB0BEC5),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.width(20.dp))
                    Text(
                        text = currentTime,
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Główna zawartość ekranu
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                when (currentScreen) {
                    AppScreen.RADIO -> {
                        val pagerState = rememberPagerState(
                            initialPage = currentIndex,
                            pageCount = { stations.size }
                        )

                        LaunchedEffect(pagerState.currentPage) {
                            if (currentIndex != pagerState.currentPage) {
                                currentIndex = pagerState.currentPage
                            }
                        }

                        LaunchedEffect(currentIndex) {
                            if (pagerState.currentPage != currentIndex) {
                                pagerState.animateScrollToPage(currentIndex)
                            }
                        }

                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            // Przełącznik trybu WEB / FM oraz opcje widoku
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    MibChipButton(
                                        label = "WEB STREAM",
                                        selected = !isFmMode,
                                        accentColor = mibAccent,
                                        onClick = { isFmMode = false }
                                    )
                                    MibChipButton(
                                        label = "TUNER FM",
                                        selected = isFmMode,
                                        accentColor = mibAccent,
                                        onClick = { isFmMode = true }
                                    )
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    MibChipButton(
                                        label = if (showCoverOnTile) "LOGO STACJI" else "OKŁADKA",
                                        selected = showCoverOnTile,
                                        accentColor = mibAccent,
                                        onClick = { showCoverOnTile = !showCoverOnTile }
                                    )
                                    MibChipButton(
                                        label = "SKALA FM",
                                        selected = showFmScaleBar,
                                        accentColor = mibAccent,
                                        onClick = { showFmScaleBar = !showFmScaleBar }
                                    )
                                }
                            }

                            // Karuzela kafelków stacji MIB
                            HorizontalPager(
                                state = pagerState,
                                contentPadding = PaddingValues(horizontal = 140.dp),
                                pageSpacing = 24.dp,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            ) { page ->
                                val station = stations[page]
                                val isSelected = page == currentIndex

                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight(0.86f)
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(if (isSelected) Color(0xFF1C2430) else mibCard)
                                        .border(
                                            width = if (isSelected) 2.5.dp else 1.dp,
                                            color = if (isSelected) mibAccent else Color(0xFF2A3444),
                                            shape = RoundedCornerShape(18.dp)
                                        )
                                        .combinedClickable(
                                            onClick = {
                                                currentIndex = page
                                                if (!isFmMode) {
                                                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                                }
                                            },
                                            onLongClick = {
                                                Toast.makeText(context, "Zapisano preset: ${station.name}", Toast.LENGTH_SHORT).show()
                                            }
                                        )
                                        .padding(18.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        val imageToShow = if (isSelected && showCoverOnTile && !currentCoverUrl.isNullOrBlank()) {
                                            currentCoverUrl
                                        } else {
                                            station.logoUrl
                                        }

                                        AsyncImage(
                                            model = ImageRequest.Builder(context)
                                                .data(imageToShow)
                                                .crossfade(true)
                                                .build(),
                                            contentDescription = station.name,
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier
                                                .size(110.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                        )

                                        Spacer(modifier = Modifier.height(14.dp))

                                        Text(
                                            text = station.name,
                                            color = Color.White,
                                            fontSize = 24.sp,
                                            fontWeight = FontWeight.Bold
                                        )

                                        Text(
                                            text = "${String.format(Locale.US, "%.1f", station.fmFrequencyKhz / 1000f)} MHz",
                                            color = mibAccent,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }

                            // Pasek RDS / tytuł utworu
                            Text(
                                text = trackOrRadioText,
                                color = Color(0xFFE0E6ED),
                                fontSize = 17.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )

                            // Opcjonalna skala częstotliwości FM
                            if (showFmScaleBar || isFmMode) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(mibCard, RoundedCornerShape(12.dp))
                                        .padding(horizontal = 16.dp, vertical = 6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("87.5 MHz", color = Color.Gray, fontSize = 12.sp)
                                        Text(
                                            "${String.format(Locale.US, "%.1f", fmFreqSlider)} MHz",
                                            color = mibAccent,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.sp
                                        )
                                        Text("108.0 MHz", color = Color.Gray, fontSize = 12.sp)
                                    }
                                    Slider(
                                        value = fmFreqSlider,
                                        onValueChange = {
                                            fmFreqSlider = it
                                            if (isFmMode) {
                                                trackOrRadioText = "Tuner FM: ${String.format(Locale.US, "%.1f", it)} MHz"
                                            }
                                        },
                                        valueRange = 87.5f..108.0f,
                                        colors = SliderDefaults.colors(
                                            thumbColor = mibAccent,
                                            activeTrackColor = mibAccent
                                        )
                                    )
                                }
                            }
                        }
                    }

                    AppScreen.MENU -> {
                        val tiles = listOf(
                            Triple("Radio", Icons.Default.Radio, AppScreen.RADIO),
                            Triple("Szukaj stacji", Icons.Default.Search, AppScreen.SEARCH),
                            Triple("Nawigacja", Icons.Default.Map, AppScreen.NAV),
                            Triple("Klimatyzacja", Icons.Default.AcUnit, AppScreen.CLIMATE),
                            Triple("Samochód (CAR)", Icons.Default.DirectionsCar, AppScreen.CAR),
                            Triple("Ambiente LED", Icons.Default.Lightbulb, AppScreen.AMBIENT)
                        )
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                tiles.take(3).forEach { (title, icon, target) ->
                                    MibMenuCard(
                                        title = title,
                                        icon = icon,
                                        accentColor = mibAccent,
                                        modifier = Modifier.weight(1f),
                                        onClick = { currentScreen = target }
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                tiles.drop(3).forEach { (title, icon, target) ->
                                    MibMenuCard(
                                        title = title,
                                        icon = icon,
                                        accentColor = mibAccent,
                                        modifier = Modifier.weight(1f),
                                        onClick = { currentScreen = target }
                                    )
                                }
                            }
                        }
                    }

                    AppScreen.SEARCH -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                label = { Text("Szukaj stacji radiowej...", color = Color.Gray) },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedBorderColor = mibAccent,
                                    unfocusedBorderColor = Color.DarkGray
                                )
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            val filtered = stations.filter {
                                it.name.contains(searchQuery, ignoreCase = true)
                            }
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(filtered) { st ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(mibCard)
                                            .clickable {
                                                val idx = stations.indexOf(st)
                                                if (idx >= 0) currentIndex = idx
                                                currentScreen = AppScreen.RADIO
                                            }
                                            .padding(14.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(st.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                                        Text("${st.fmFrequencyKhz / 1000f} MHz", color = mibAccent, fontSize = 15.sp)
                                    }
                                }
                            }
                        }
                    }

                    AppScreen.NAV -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(16.dp))
                                .background(mibCard)
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.Explore, contentDescription = null, tint = mibAccent, modifier = Modifier.size(64.dp))
                                Spacer(modifier = Modifier.height(12.dp))
                                Text("Pozycja GPS / Kompas MIB", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(fullStreetName, color = Color(0xFFB0BEC5), fontSize = 18.sp)
                            }
                        }
                    }

                    AppScreen.CLIMATE -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(16.dp))
                                .background(mibCard)
                                .padding(20.dp),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceAround,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Lewa strefa
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("KIEROWCA", color = Color.Gray, fontSize = 14.sp)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = {
                                            leftTemp = (leftTemp - 0.5f).coerceAtLeast(16.0f)
                                            if (isAcSync) rightTemp = leftTemp
                                        }) {
                                            Icon(Icons.Default.Remove, contentDescription = null, tint = Color.White)
                                        }
                                        Text(
                                            text = String.format(Locale.US, "%.1f°", leftTemp),
                                            color = Color.White,
                                            fontSize = 34.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        IconButton(onClick = {
                                            leftTemp = (leftTemp + 0.5f).coerceAtMost(28.0f)
                                            if (isAcSync) rightTemp = leftTemp
                                        }) {
                                            Icon(Icons.Default.Add, contentDescription = null, tint = Color.White)
                                        }
                                    }
                                    MibChipButton(
                                        label = "Fotel L: $leftSeatHeat/3",
                                        selected = leftSeatHeat > 0,
                                        accentColor = Color(0xFFFF5252),
                                        onClick = { leftSeatHeat = (leftSeatHeat + 1) % 4 }
                                    )
                                }

                                // Środek - nawiew i SYNC
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("NAWIEW: $fanSpeed / 7", color = Color.White, fontSize = 16.sp)
                                    Slider(
                                        value = fanSpeed.toFloat(),
                                        onValueChange = { fanSpeed = it.toInt() },
                                        valueRange = 0f..7f,
                                        steps = 6,
                                        modifier = Modifier.width(180.dp),
                                        colors = SliderDefaults.colors(thumbColor = mibAccent, activeTrackColor = mibAccent)
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        MibChipButton(
                                            label = "SYNC",
                                            selected = isAcSync,
                                            accentColor = mibAccent,
                                            onClick = {
                                                isAcSync = !isAcSync
                                                if (isAcSync) rightTemp = leftTemp
                                            }
                                        )
                                        MibChipButton(
                                            label = if (isAcOff) "A/C OFF" else "A/C ON",
                                            selected = !isAcOff,
                                            accentColor = mibAccent,
                                            onClick = { isAcOff = !isAcOff }
                                        )
                                    }
                                }

                                // Prawa strefa
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("PASAŻER", color = Color.Gray, fontSize = 14.sp)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = {
                                            isAcSync = false
                                            rightTemp = (rightTemp - 0.5f).coerceAtLeast(16.0f)
                                        }) {
                                            Icon(Icons.Default.Remove, contentDescription = null, tint = Color.White)
                                        }
                                        Text(
                                            text = String.format(Locale.US, "%.1f°", rightTemp),
                                            color = Color.White,
                                            fontSize = 34.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        IconButton(onClick = {
                                            isAcSync = false
                                            rightTemp = (rightTemp + 0.5f).coerceAtMost(28.0f)
                                        }) {
                                            Icon(Icons.Default.Add, contentDescription = null, tint = Color.White)
                                        }
                                    }
                                    MibChipButton(
                                        label = "Fotel P: $rightSeatHeat/3",
                                        selected = rightSeatHeat > 0,
                                        accentColor = Color(0xFFFF5252),
                                        onClick = { rightSeatHeat = (rightSeatHeat + 1) % 4 }
                                    )
                                }
                            }
                        }
                    }

                    AppScreen.CAR -> {
                        val rangeKm = ((fuelLiters / avgConsumption) * 100).toInt()
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(mibCard)
                                    .padding(20.dp),
                                verticalArrangement = Arrangement.SpaceEvenly
                            ) {
                                Text("DANE JAZDY (MIB CAR)", color = mibAccent, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                Text("Paliwo w zbiorniku: $fuelLiters L", color = Color.White, fontSize = 18.sp)
                                Text("Średnie spalanie: $avgConsumption L/100km", color = Color.White, fontSize = 18.sp)
                                Text("Szacowany zasięg: $rangeKm km", color = Color(0xFF00E676), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(mibCard)
                                    .padding(20.dp),
                                verticalArrangement = Arrangement.SpaceEvenly
                            ) {
                                Text("STATUS POJAZDU", color = mibAccent, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                Text("Napięcie akumulatora: $batteryVoltage", color = Color.White, fontSize = 18.sp)
                                Text("Temperatura zewn.: $outsideTemp", color = Color.White, fontSize = 18.sp)
                                Text("Nadwozie: $doorsStatus", color = Color.White, fontSize = 18.sp)
                            }
                        }
                    }

                    AppScreen.AMBIENT -> {
                        val presetColors = listOf(
                            Color(0xFF00E676),
                            Color(0xFF00B0FF),
                            Color(0xFFFF1744),
                            Color(0xFFFFEA00),
                            Color(0xFFD500F9),
                            Color(0xFFFFFFFF)
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(16.dp))
                                .background(mibCard)
                                .padding(20.dp),
                            verticalArrangement = Arrangement.SpaceEvenly
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("OŚWIETLENIE AMBIENTE (BLE)", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                Switch(
                                    checked = isAmbientOn,
                                    onCheckedChange = { isAmbientOn = it }
                                )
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
                                                width = if (ambientColor == color) 3.dp else 1.dp,
                                                color = Color.White,
                                                shape = CircleShape
                                            )
                                            .clickable {
                                                ambientColor = color
                                                isAmbientOn = true
                                            }
                                    )
                                }
                            }

                            Column {
                                Text("Jasność: ${(ambientBrightness * 100).toInt()}%", color = Color.White, fontSize = 16.sp)
                                Slider(
                                    value = ambientBrightness,
                                    onValueChange = { ambientBrightness = it },
                                    colors = SliderDefaults.colors(thumbColor = mibAccent, activeTrackColor = mibAccent)
                                )
                            }

                            Button(
                                onClick = {
                                    val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                                    val scanner = btManager?.adapter?.bluetoothLeScanner
                                    if (scanner != null && ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED) {
                                        Toast.makeText(context, "Skanowanie kontrolerów LED BLE...", Toast.LENGTH_SHORT).show()
                                        scope.launch {
                                            @SuppressLint("MissingPermission")
                                            val callback = object : ScanCallback() {
                                                override fun onScanResult(callbackType: Int, result: ScanResult) {
                                                    val name = result.device.name ?: ""
                                                    if (name.contains("LED", true) || name.contains("ELK", true) || name.contains("BLE", true)) {
                                                        @SuppressLint("MissingPermission")
                                                        val gatt = result.device.connectGatt(context, false, object : BluetoothGattCallback() {})
                                                        if (gatt != null && !connectedBleGatts.contains(gatt)) {
                                                            connectedBleGatts.add(gatt)
                                                        }
                                                    }
                                                }
                                            }
                                            @SuppressLint("MissingPermission")
                                            scanner.startScan(callback)
                                            delay(4000)
                                            @SuppressLint("MissingPermission")
                                            scanner.stopScan(callback)
                                        }
                                    } else {
                                        Toast.makeText(context, "Włącz Bluetooth i uprawnienia lokalizacji", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = mibAccent)
                            ) {
                                Text("Połącz z paskami LED (BLE)", color = Color.Black, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Dolny pasek nawigacji MIB (automatycznie chowany na ekranie radia)
            AnimatedVisibility(
                visible = controlsVisible || currentScreen != AppScreen.RADIO,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .background(Color(0xFF0F141C))
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MibBottomNavBtn(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Poprzednia") {
                        currentIndex = if (currentIndex > 0) currentIndex - 1 else stations.lastIndex
                    }
                    MibBottomNavBtn(Icons.Default.Radio, "Radio", currentScreen == AppScreen.RADIO, mibAccent) {
                        currentScreen = AppScreen.RADIO
                    }
                    MibBottomNavBtn(Icons.Default.GridView, "Menu", currentScreen == AppScreen.MENU, mibAccent) {
                        currentScreen = AppScreen.MENU
                    }
                    MibBottomNavBtn(Icons.AutoMirrored.Filled.List, "Lista", currentScreen == AppScreen.SEARCH, mibAccent) {
                        currentScreen = AppScreen.SEARCH
                    }
                    MibBottomNavBtn(Icons.Default.AcUnit, "Klima", currentScreen == AppScreen.CLIMATE, mibAccent) {
                        currentScreen = AppScreen.CLIMATE
                    }
                    MibBottomNavBtn(Icons.Default.DirectionsCar, "CAR", currentScreen == AppScreen.CAR, mibAccent) {
                        currentScreen = AppScreen.CAR
                    }
                    MibBottomNavBtn(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Następna") {
                        currentIndex = (currentIndex + 1) % stations.size
                    }
                }
            }
        }

        // Pływające powiadomienie z Yanosika (nakładka w stylu MIB)
        yanosikAlert?.let { alert ->
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 56.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xE61A1F29))
                    .border(2.dp, Color(0xFFFF1744), RoundedCornerShape(16.dp))
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Znak ograniczenia prędkości
                Canvas(modifier = Modifier.size(54.dp)) {
                    drawCircle(color = Color.White, radius = size.minDimension / 2)
                    drawCircle(
                        color = Color(0xFFD50000),
                        radius = size.minDimension / 2 - 4.dp.toPx(),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 6.dp.toPx())
                    )
                }
                Box(
                    modifier = Modifier
                        .offset(x = (-54).dp)
                        .size(54.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = alert.speedLimit,
                        color = Color.Black,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 20.sp
                    )
                }

                Column(modifier = Modifier.offset(x = (-38).dp)) {
                    Text(
                        text = alert.title,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                    Text(
                        text = alert.distance,
                        color = Color(0xFFFF8A80),
                        fontSize = 15.sp
                    )
                }

                IconButton(onClick = { YanosikAlertState.activeAlert.value = null }) {
                    Icon(Icons.Default.Close, contentDescription = "Zamknij", tint = Color.White)
                }
            }
        }
    }
}

@Composable
fun MibChipButton(
    label: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) accentColor.copy(alpha = 0.2f) else Color(0xFF151B24))
            .border(
                width = 1.5.dp,
                color = if (selected) accentColor else Color(0xFF2A3444),
                shape = RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            color = if (selected) accentColor else Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun MibMenuCard(
    title: String,
    icon: ImageVector,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .height(140.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF151B24))
            .border(1.5.dp, Color(0xFF2A3444), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = title, tint = accentColor, modifier = Modifier.size(44.dp))
        Spacer(modifier = Modifier.height(12.dp))
        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun MibBottomNavBtn(
    icon: ImageVector,
    label: String,
    selected: Boolean = false,
    accentColor: Color = Color(0xFF00B0FF),
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) accentColor else Color.White,
            modifier = Modifier.size(24.dp)
        )
        Text(
            text = label,
            color = if (selected) accentColor else Color.Gray,
            fontSize = 11.sp
        )
    }
}
