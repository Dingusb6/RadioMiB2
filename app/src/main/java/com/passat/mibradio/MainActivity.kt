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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
    val logoUrl: String,
    val brandColorHex: Long = 0xFF0078D7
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

enum class AppScreen { RADIO, MENU, SEARCH, CAR, CLIMATE, AMBIENT }

private fun getDefaultStations(): List<HybridStation> = listOf(
    HybridStation("RMF FM", 98000, "https://rs6-krk2.rmfstream.pl/RMFFM48", "", 0xFFFFD600),
    HybridStation("Radio ZET", 107500, "https://zt02.cdn.eurozet.pl/zet-net.mp3", "", 0xFFD50000),
    HybridStation("Radio Eska", 105600, "https://ic1.smcdn.pl/2380-1.mp3", "", 0xFFFF6D00),
    HybridStation("Antyradio", 94000, "https://an.cdn.eurozet.pl/ant-waw.mp3", "", 0xFF212121),
    HybridStation("RMF MAXX", 95800, "https://rs9-krk2.rmfstream.pl/RMFMAXX48", "", 0xFF00B0FF),
    HybridStation("VOX FM", 104400, "https://ic1.smcdn.pl/3990-1.mp3", "", 0xFFAA00FF),
    HybridStation("Meloradio", 97800, "https://ml.cdn.eurozet.pl/mel-net.mp3", "", 0xFFFF4081),
    HybridStation("TOK FM", 97700, "https://radiostream.pl/tuba10-1.mp3", "", 0xFF00C853),
    HybridStation("Radio 357", 99100, "https://stream.rcs.revma.com/ye5kghkgcm0uv", "", 0xFFFFAB00),
    HybridStation("Nowy Świat", 100500, "https://stream.rcs.revma.com/ypqt40u0x1zuv", "", 0xFF1565C0),
    HybridStation("Radio Pogoda", 88400, "https://radiostream.pl/tuba38-1.mp3", "", 0xFF2E7D32),
    HybridStation("Eska Rock", 93300, "https://ic1.smcdn.pl/5380-1.mp3", "", 0xFFB71C1C),
    HybridStation("Chillizet", 101500, "https://ch.cdn.eurozet.pl/chi-net.mp3", "", 0xFF00838F),
    HybridStation("Radio Plus", 96500, "https://ic1.smcdn.pl/4010-1.mp3", "", 0xFFEF6C00),
    HybridStation("Disco Party", 103000, "https://s1.slotex.pl/shoutcast/7598/stream", "", 0xFF6A1B9A)
)

private fun saveStationsToPrefs(context: Context, list: List<HybridStation>) {
    val prefs = context.getSharedPreferences("mib_radio_prefs", Context.MODE_PRIVATE)
    val arr = JSONArray()
    list.forEach { st ->
        val obj = JSONObject()
        obj.put("name", st.name)
        obj.put("fm", st.fmFrequencyKhz)
        obj.put("url", st.streamUrl)
        obj.put("logo", st.logoUrl)
        obj.put("color", st.brandColorHex)
        arr.put(obj)
    }
    prefs.edit().putString("saved_stations_v2", arr.toString()).apply()
}

private fun loadStationsFromPrefs(context: Context): MutableList<HybridStation> {
    val prefs = context.getSharedPreferences("mib_radio_prefs", Context.MODE_PRIVATE)
    val raw = prefs.getString("saved_stations_v2", null) ?: return getDefaultStations().toMutableList()
    return try {
        val arr = JSONArray(raw)
        val out = mutableListOf<HybridStation>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                HybridStation(
                    name = o.optString("name", "Stacja ${i + 1}"),
                    fmFrequencyKhz = o.optInt("fm", 98000),
                    streamUrl = o.optString("url", ""),
                    logoUrl = o.optString("logo", ""),
                    brandColorHex = o.optLong("color", 0xFF0078D7)
                )
            )
        }
        if (out.isEmpty()) getDefaultStations().toMutableList() else out
    } catch (e: Exception) {
        getDefaultStations().toMutableList()
    }
}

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
        mutableStateListOf<HybridStation>().apply {
            addAll(loadStationsFromPrefs(context))
        }
    }

    var currentScreen by remember { mutableStateOf(AppScreen.RADIO) }
    var currentIndex by remember { mutableIntStateOf(0) }
    var isFmMode by remember { mutableStateOf(false) }
    var showFmScaleBar by remember { mutableStateOf(false) }
    var fmFreqSlider by remember { mutableFloatStateOf(98.0f) }

    var showCoverMode by remember { mutableStateOf(false) }
    var currentCoverUrl by remember { mutableStateOf<String?>(null) }
    var trackOrRadioText by remember { mutableStateOf("Gotowy do odtwarzania") }
    var isPlaying by remember { mutableStateOf(false) }

    var currentTime by remember { mutableStateOf("10:05") }
    var fullStreetName by remember { mutableStateOf("GPS: Aktywny") }

    val yanosikAlert by YanosikAlertState.activeAlert.collectAsState()

    var stationToAssign by remember { mutableStateOf<HybridStation?>(null) }

    var leftTemp by remember { mutableFloatStateOf(20.5f) }
    var rightTemp by remember { mutableFloatStateOf(20.5f) }
    var fanSpeed by remember { mutableIntStateOf(3) }
    var isAcSync by remember { mutableStateOf(true) }
    var leftSeatHeat by remember { mutableIntStateOf(0) }
    var rightSeatHeat by remember { mutableIntStateOf(0) }

    var isAmbientOn by remember { mutableStateOf(true) }
    var ambientColor by remember { mutableStateOf(Color(0xFF0091EA)) }
    var ambientBrightness by remember { mutableFloatStateOf(0.85f) }
    val connectedBleGatts = remember { mutableStateListOf<BluetoothGatt>() }

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                val title = mediaMetadata.title?.toString()
                val artist = mediaMetadata.artist?.toString()
                val full = listOfNotNull(artist, title).filter { it.isNotBlank() }.joinToString(" - ")
                if (full.isNotBlank()) {
                    trackOrRadioText = full
                    scope.launch {
                        currentCoverUrl = fetchItunesArtwork(full)
                    }
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(currentIndex, isFmMode, stations.size) {
        if (stations.isEmpty()) return@LaunchedEffect
        val safeIdx = currentIndex.coerceIn(0, stations.lastIndex)
        val st = stations[safeIdx]
        fmFreqSlider = (st.fmFrequencyKhz / 1000f).coerceIn(87.5f, 108.0f)
        currentCoverUrl = null
        if (!isFmMode && st.streamUrl.isNotBlank()) {
            trackOrRadioText = "Łączenie: ${st.name}..."
            exoPlayer.setMediaItem(MediaItem.fromUri(st.streamUrl))
            exoPlayer.prepare()
            exoPlayer.play()
        } else {
            exoPlayer.pause()
            trackOrRadioText = String.format(Locale.US, "%.1f MHz • FM RDS", fmFreqSlider)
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
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val locListener = LocationListener { loc ->
            scope.launch(Dispatchers.IO) {
                try {
                    @Suppress("DEPRECATION")
                    val addresses = Geocoder(context, Locale("pl", "PL")).getFromLocation(loc.latitude, loc.longitude, 1)
                    val street = addresses?.firstOrNull()?.thoroughfare ?: addresses?.firstOrNull()?.locality
                    if (!street.isNullOrBlank()) {
                        withContext(Dispatchers.Main) {
                            fullStreetName = street
                        }
                    }
                } catch (_: Exception) { }
            }
        }

        if (hasPerm) {
            try {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 8000L, 15f, locListener)
            } catch (_: Exception) { }
        } else {
            fullStreetName = "Brak uprawnień GPS"
        }

        onDispose {
            try {
                locationManager.removeUpdates(locListener)
            } catch (_: Exception) { }
        }
    }

    val mibBgDark = Color(0xFF101318)
    val mibBlueAccent = Color(0xFF1E88E5)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(mibBgDark)
    ) {
        when (currentScreen) {
            AppScreen.RADIO -> {
                val activeStation = stations.getOrNull(currentIndex.coerceIn(0, (stations.size - 1).coerceAtLeast(0)))

                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF0B0D11))
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AccessTime, contentDescription = null, tint = Color.LightGray, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(currentTime, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Navigation, contentDescription = null, tint = mibBlueAccent, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(fullStreetName, color = Color.LightGray, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }

                        Text(
                            text = if (isFmMode) "FM" else "ONLINE",
                            color = mibBlueAccent,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xFF1C222B))
                                .border(1.dp, Color(0xFF364152), RoundedCornerShape(4.dp))
                                .clickable {
                                    if (stations.isNotEmpty()) {
                                        currentIndex = if (currentIndex - 1 < 0) stations.lastIndex else currentIndex - 1
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Poprzednia", tint = Color.White, modifier = Modifier.size(34.dp))
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = activeStation?.name ?: "Brak stacji",
                                color = Color.White,
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = trackOrRadioText,
                                color = Color(0xFFB0BEC5),
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xFF1C222B))
                                .border(1.dp, Color(0xFF364152), RoundedCornerShape(4.dp))
                                .clickable {
                                    if (stations.isNotEmpty()) {
                                        currentIndex = (currentIndex + 1) % stations.size
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Następna", tint = Color.White, modifier = Modifier.size(34.dp))
                        }
                    }

                    AnimatedVisibility(visible = showFmScaleBar) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 4.dp)
                                .background(Color(0xFF171C24), RoundedCornerShape(6.dp))
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("87.5 MHz", color = Color.Gray, fontSize = 12.sp)
                                Text(String.format(Locale.US, "%.1f MHz", fmFreqSlider), color = mibBlueAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text("108.0 MHz", color = Color.Gray, fontSize = 12.sp)
                            }
                            Slider(
                                value = fmFreqSlider,
                                onValueChange = {
                                    fmFreqSlider = it
                                    if (isFmMode) {
                                        trackOrRadioText = String.format(Locale.US, "%.1f MHz • Strojenie ręczne", it)
                                    }
                                },
                                valueRange = 87.5f..108.0f,
                                colors = SliderDefaults.colors(thumbColor = mibBlueAccent, activeTrackColor = mibBlueAccent)
                            )
                        }
                    }

                    val pageCount = ((stations.size + 4) / 5).coerceAtLeast(1)
                    val pagerState = rememberPagerState(pageCount = { pageCount })

                    LaunchedEffect(currentIndex) {
                        val targetPage = (currentIndex / 5).coerceIn(0, pageCount - 1)
                        if (pagerState.currentPage != targetPage) {
                            pagerState.animateScrollToPage(targetPage)
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        HorizontalPager(
                            state = pagerState,
                            modifier = Modifier.fillMaxWidth()
                        ) { page ->
                            val startIdx = page * 5
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                for (slot in 0 until 5) {
                                    val idx = startIdx + slot
                                    val st = stations.getOrNull(idx)
                                    val isSelected = idx == currentIndex && st != null

                                    if (st != null) {
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(145.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .border(
                                                    width = if (isSelected) 3.dp else 1.dp,
                                                    color = if (isSelected) mibBlueAccent else Color(0xFF37474F),
                                                    shape = RoundedCornerShape(4.dp)
                                                )
                                                .combinedClickable(
                                                    onClick = { currentIndex = idx },
                                                    onLongClick = {
                                                        val currentSt = stations.getOrNull(currentIndex)
                                                        if (currentSt != null && idx != currentIndex) {
                                                            stations[idx] = currentSt
                                                            saveStationsToPrefs(context, stations)
                                                            Toast.makeText(context, "Zapisano ${currentSt.name} na kafelku ${idx + 1}", Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                )
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxWidth()
                                                    .background(Color(0xFFF2F4F7)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                val displayCover = isSelected && showCoverMode && !currentCoverUrl.isNullOrBlank()
                                                if (displayCover) {
                                                    AsyncImage(
                                                        model = ImageRequest.Builder(context)
                                                            .data(currentCoverUrl)
                                                            .crossfade(true)
                                                            .build(),
                                                        contentDescription = "Okładka",
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                } else if (st.logoUrl.isNotBlank()) {
                                                    AsyncImage(
                                                        model = ImageRequest.Builder(context)
                                                            .data(st.logoUrl)
                                                            .crossfade(true)
                                                            .build(),
                                                        contentDescription = st.name,
                                                        contentScale = ContentScale.Fit,
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .padding(8.dp)
                                                    )
                                                } else {
                                                    val badgeColor = Color(st.brandColorHex)
                                                    val textColor = if (st.brandColorHex == 0xFFFFD600 || st.brandColorHex == 0xFFFFAB00) Color.Black else Color.White
                                                    Box(
                                                        modifier = Modifier
                                                            .padding(8.dp)
                                                            .fillMaxSize()
                                                            .clip(RoundedCornerShape(6.dp))
                                                            .background(badgeColor),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Text(
                                                            text = st.name.uppercase(),
                                                            color = textColor,
                                                            fontWeight = FontWeight.ExtraBold,
                                                            fontSize = 15.sp,
                                                            textAlign = TextAlign.Center,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.padding(4.dp)
                                                        )
                                                    }
                                                }
                                            }

                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .background(if (isSelected) Color(0xFF1565C0) else Color(0xFF263238))
                                                    .padding(vertical = 5.dp, horizontal = 4.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = st.name,
                                                    color = Color.White,
                                                    fontSize = 12.sp,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(145.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color(0xFF161B22))
                                                .border(1.dp, Color(0xFF263238), RoundedCornerShape(4.dp)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("Wolny", color = Color.DarkGray, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        repeat(pageCount) { p ->
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 4.dp)
                                    .size(if (pagerState.currentPage == p) 8.dp else 6.dp)
                                    .clip(CircleShape)
                                    .background(if (pagerState.currentPage == p) mibBlueAccent else Color.Gray)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(62.dp)
                            .background(Color(0xFF151921))
                            .border(1.dp, Color(0xFF2B323E)),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MibBottomTab(
                            title = "Pasmo",
                            subtitle = if (isFmMode) "FM" else "ONLINE",
                            modifier = Modifier.weight(1f)
                        ) {
                            isFmMode = !isFmMode
                        }
                        VerticalDivider(color = Color(0xFF2E3744), modifier = Modifier.height(36.dp))

                        MibBottomTab(
                            title = "Lista stacji",
                            icon = Icons.AutoMirrored.Filled.List,
                            modifier = Modifier.weight(1f)
                        ) {
                            currentScreen = AppScreen.SEARCH
                        }
                        VerticalDivider(color = Color(0xFF2E3744), modifier = Modifier.height(36.dp))

                        MibBottomTab(
                            title = "Ręcznie",
                            icon = Icons.Default.Tune,
                            active = showFmScaleBar,
                            modifier = Modifier.weight(1f)
                        ) {
                            showFmScaleBar = !showFmScaleBar
                        }
                        VerticalDivider(color = Color(0xFF2E3744), modifier = Modifier.height(36.dp))

                        MibBottomTab(
                            title = "Widok",
                            subtitle = if (showCoverMode) "OKŁADKA" else "LOGO",
                            active = showCoverMode,
                            modifier = Modifier.weight(1f)
                        ) {
                            showCoverMode = !showCoverMode
                        }
                        VerticalDivider(color = Color(0xFF2E3744), modifier = Modifier.height(36.dp))

                        MibBottomTab(
                            title = "Ustawien.",
                            icon = Icons.Default.Settings,
                            modifier = Modifier.weight(1f)
                        ) {
                            currentScreen = AppScreen.MENU
                        }
                    }
                }
            }

            AppScreen.MENU -> {
                MibGridMenuScreen(
                    onSelectScreen = { screen -> currentScreen = screen },
                    onBackToRadio = { currentScreen = AppScreen.RADIO }
                )
            }

            AppScreen.SEARCH -> {
                StationSearchAndSaveScreen(
                    savedStations = stations,
                    onPlayTemp = { st ->
                        isFmMode = false
                        trackOrRadioText = "Podgląd: ${st.name}"
                        exoPlayer.setMediaItem(MediaItem.fromUri(st.streamUrl))
                        exoPlayer.prepare()
                        exoPlayer.play()
                    },
                    onRequestAssign = { st ->
                        stationToAssign = st
                    },
                    onSelectSaved = { idx ->
                        currentIndex = idx
                        currentScreen = AppScreen.RADIO
                    },
                    onClose = { currentScreen = AppScreen.RADIO }
                )
            }

            AppScreen.CAR -> {
                MibCarStatusScreen(
                    onOpenClimate = { currentScreen = AppScreen.CLIMATE },
                    onBack = { currentScreen = AppScreen.MENU }
                )
            }

            AppScreen.CLIMATE -> {
                MibClimateScreen(
                    leftTemp = leftTemp,
                    rightTemp = rightTemp,
                    fanSpeed = fanSpeed,
                    isSync = isAcSync,
                    leftHeat = leftSeatHeat,
                    rightHeat = rightSeatHeat,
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
                    onLeftHeat = { leftSeatHeat = (leftSeatHeat + 1) % 4 },
                    onRightHeat = { rightSeatHeat = (rightSeatHeat + 1) % 4 },
                    onBack = { currentScreen = AppScreen.MENU }
                )
            }

            AppScreen.AMBIENT -> {
                MibAmbientScreen(
                    isOn = isAmbientOn,
                    selectedColor = ambientColor,
                    brightness = ambientBrightness,
                    connectedCount = connectedBleGatts.size,
                    onToggleOn = { isAmbientOn = !isAmbientOn },
                    onColorSelect = { ambientColor = it },
                    onBrightnessChange = { ambientBrightness = it },
                    onScanBle = {
                        scanAndConnectBle(context, connectedBleGatts)
                    },
                    onBack = { currentScreen = AppScreen.MENU }
                )
            }
        }

        if (stationToAssign != null) {
            val st = stationToAssign!!
            AlertDialog(
                onDismissRequest = { stationToAssign = null },
                containerColor = Color(0xFF1A1F29),
                titleContentColor = Color.White,
                textContentColor = Color.LightGray,
                title = { Text("Zapisz stację: ${st.name}") },
                text = {
                    Column {
                        Text("Wybierz numer kafelka (1–15), pod którym ma zostać zapisana stacja:")
                        Spacer(Modifier.height(10.dp))
                        LazyColumn(modifier = Modifier.height(220.dp)) {
                            items(15) { slotIdx ->
                                val existingName = stations.getOrNull(slotIdx)?.name ?: "Wolny slot"
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            while (stations.size <= slotIdx) {
                                                stations.add(HybridStation("Wolny", 98000, "", ""))
                                            }
                                            stations[slotIdx] = st
                                            saveStationsToPrefs(context, stations)
                                            currentIndex = slotIdx
                                            stationToAssign = null
                                            currentScreen = AppScreen.RADIO
                                            Toast.makeText(context, "Zapisano na pozycji ${slotIdx + 1}", Toast.LENGTH_SHORT).show()
                                        }
                                        .padding(vertical = 8.dp, horizontal = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Kafelek ${slotIdx + 1}", color = Color(0xFF42A5F5), fontWeight = FontWeight.Bold)
                                    Text(existingName, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                HorizontalDivider(color = Color(0xFF2C3442))
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { stationToAssign = null }) {
                        Text("Anuluj", color = Color.LightGray)
                    }
                }
            )
        }

        if (yanosikAlert != null) {
            val alert = yanosikAlert!!
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xE6141820))
                    .border(2.dp, Color(0xFFFF3D00), RoundedCornerShape(12.dp))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .border(4.dp, Color.Red, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(alert.speedLimit, color = Color.Black, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(alert.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(alert.distance, color = Color(0xFFFFAB40), fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
fun MibBottomTab(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    active: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = title,
            color = if (active) Color(0xFF42A5F5) else Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
        Spacer(Modifier.height(2.dp))
        if (subtitle != null) {
            Text(
                text = subtitle,
                color = if (active) Color(0xFF42A5F5) else Color(0xFFB0BEC5),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        } else if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = if (active) Color(0xFF42A5F5) else Color.LightGray,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun MibGridMenuScreen(
    onSelectScreen: (AppScreen) -> Unit,
    onBackToRadio: () -> Unit
) {
    val context = LocalContext.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0C0F14))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val horizonY = h * 0.42f
            val lineCount = 26
            for (i in -lineCount..lineCount) {
                val topX = w / 2f + i * (w / 32f)
                val bottomX = w / 2f + i * (w / 9f)
                drawLine(
                    color = Color(0xFF1E2633),
                    start = Offset(topX, horizonY),
                    end = Offset(bottomX, h),
                    strokeWidth = 2f
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("MENU GŁÓWNE VW MIB", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = onBackToRadio) {
                    Text("Wróć do Radia", color = Color(0xFF42A5F5), fontSize = 15.sp)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                MibMenuTile("Radio", Icons.Default.Radio, Color(0xFF1E88E5), Modifier.weight(1f)) {
                    onSelectScreen(AppScreen.RADIO)
                }
                MibMenuTile("Media", Icons.Default.MusicNote, Color(0xFF00ACC1), Modifier.weight(1f)) {
                    onSelectScreen(AppScreen.SEARCH)
                }
                MibMenuTile("Nawigacja", Icons.Default.Explore, Color(0xFF43A047), Modifier.weight(1f)) {
                    val launch = context.packageManager.getLaunchIntentForPackage("pl.neptis.yanosik.mobi.android")
                        ?: context.packageManager.getLaunchIntentForPackage("com.google.android.apps.maps")
                    if (launch != null) {
                        context.startActivity(launch)
                    } else {
                        Toast.makeText(context, "Nie znaleziono Yanosik / Google Maps", Toast.LENGTH_SHORT).show()
                    }
                }
                MibMenuTile("Ruch drogowy", Icons.Default.Traffic, Color(0xFFFB8C00), Modifier.weight(1f)) {
                    Toast.makeText(context, "Nasłuch alertów Yanosik aktywny", Toast.LENGTH_SHORT).show()
                    onSelectScreen(AppScreen.RADIO)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                MibMenuTile("Telefon", Icons.Default.Call, Color(0xFF2E7D32), Modifier.weight(1f)) {
                    val dial = Intent(Intent.ACTION_DIAL)
                    try { context.startActivity(dial) } catch (_: Exception) { }
                }
                MibMenuTile("Samochód", Icons.Default.DirectionsCar, Color(0xFF546E7A), Modifier.weight(1f)) {
                    onSelectScreen(AppScreen.CAR)
                }
                MibMenuTile("Ambient LED", Icons.Default.Lightbulb, Color(0xFF8E24AA), Modifier.weight(1f)) {
                    onSelectScreen(AppScreen.AMBIENT)
                }
                MibMenuTile("Klimatyzacja", Icons.Default.AcUnit, Color(0xFF039BE5), Modifier.weight(1f)) {
                    onSelectScreen(AppScreen.CLIMATE)
                }
            }

            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
fun MibMenuTile(
    label: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF2B3442), Color(0xFF181E27))
                    )
                )
                .border(1.dp, Color(0xFF455A64), RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = accent,
                modifier = Modifier.size(44.dp)
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
fun StationSearchAndSaveScreen(
    savedStations: List<HybridStation>,
    onPlayTemp: (HybridStation) -> Unit,
    onRequestAssign: (HybridStation) -> Unit,
    onSelectSaved: (Int) -> Unit,
    onClose: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf<List<HybridStation>>(emptyList()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF101318))
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Lista stacji i wyszukiwarka Online", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Button(
                onClick = onClose,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E88E5))
            ) {
                Text("Zamknij")
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Wpisz np. EDM, Yanosik, RMF, Trance...", color = Color.Gray) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = Color(0xFF1E88E5),
                    unfocusedBorderColor = Color.Gray
                )
            )
            Spacer(Modifier.width(10.dp))
            Button(
                onClick = {
                    if (query.isNotBlank()) {
                        isSearching = true
                        scope.launch {
                            searchResults = searchRadioBrowser(query.trim())
                            isSearching = false
                        }
                    }
                },
                modifier = Modifier.height(54.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E88E5))
            ) {
                Icon(Icons.Default.Search, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Szukaj")
            }
        }

        Spacer(Modifier.height(12.dp))

        if (isSearching) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color(0xFF1E88E5))
            }
        } else if (searchResults.isNotEmpty()) {
            Text("Wyniki wyszukiwania (${searchResults.size}):", color = Color(0xFF42A5F5), fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(searchResults) { st ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .background(Color(0xFF1A202A), RoundedCornerShape(6.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(st.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(st.streamUrl, color = Color.Gray, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row {
                            OutlinedButton(onClick = { onPlayTemp(st) }) {
                                Text("Odsłuchaj", color = Color.White)
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = { onRequestAssign(st) },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32))
                            ) {
                                Text("Zapisz w...")
                            }
                        }
                    }
                }
            }
        } else {
            Text("Twoje zapisane kafelki (kliknij, aby włączyć):", color = Color.LightGray, fontSize = 14.sp)
            Spacer(Modifier.height(6.dp))
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(savedStations.size) { idx ->
                    val st = savedStations[idx]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .background(Color(0xFF181D26), RoundedCornerShape(6.dp))
                            .clickable { onSelectSaved(idx) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("${idx + 1}. ${st.name}", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Text(String.format(Locale.US, "%.1f MHz", st.fmFrequencyKhz / 1000f), color = Color(0xFF42A5F5))
                    }
                }
            }
        }
    }
}

@Composable
fun MibCarStatusScreen(onOpenClimate: () -> Unit, onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF101318))
            .padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("STATUS POJAZDU — VW PASSAT", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Button(onClick = onBack, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E88E5))) {
                Text("Powrót")
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            CarStatCard("Średnie spalanie", "6.4 l/100km", Modifier.weight(1f))
            CarStatCard("Zasięg paliwa", "640 km", Modifier.weight(1f))
            CarStatCard("Napięcie aku.", "14.2 V", Modifier.weight(1f))
            CarStatCard("Status drzwi", "Zamknięte", Modifier.weight(1f))
        }

        Button(
            onClick = onOpenClimate,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0277BD))
        ) {
            Text("Otwórz panel Klimatyzacji Climatronic", fontSize = 16.sp)
        }
    }
}

@Composable
fun CarStatCard(title: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .background(Color(0xFF181E27), RoundedCornerShape(8.dp))
            .border(1.dp, Color(0xFF2E3846), RoundedCornerShape(8.dp))
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, color = Color.Gray, fontSize = 14.sp)
        Spacer(Modifier.height(8.dp))
        Text(value, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun MibClimateScreen(
    leftTemp: Float,
    rightTemp: Float,
    fanSpeed: Int,
    isSync: Boolean,
    leftHeat: Int,
    rightHeat: Int,
    onLeftTempChange: (Float) -> Unit,
    onRightTempChange: (Float) -> Unit,
    onFanChange: (Int) -> Unit,
    onToggleSync: () -> Unit,
    onLeftHeat: () -> Unit,
    onRightHeat: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF101318))
            .padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("CLIMATRONIC", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Button(onClick = onBack, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E88E5))) {
                Text("Powrót")
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("KIEROWCA", color = Color.Gray)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { onLeftTempChange((leftTemp - 0.5f).coerceAtLeast(16f)) }) {
                        Icon(Icons.Default.Remove, null, tint = Color(0xFF42A5F5))
                    }
                    Text(String.format(Locale.US, "%.1f°C", leftTemp), color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    IconButton(onClick = { onLeftTempChange((leftTemp + 0.5f).coerceAtMost(28f)) }) {
                        Icon(Icons.Default.Add, null, tint = Color(0xFFEF5350))
                    }
                }
                Button(onClick = onLeftHeat) { Text("Grzanie fotela: $leftHeat/3") }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("NAWIEW: $fanSpeed", color = Color.White, fontWeight = FontWeight.Bold)
                Row {
                    IconButton(onClick = { onFanChange((fanSpeed - 1).coerceAtLeast(1)) }) {
                        Icon(Icons.Default.Remove, null, tint = Color.White)
                    }
                    IconButton(onClick = { onFanChange((fanSpeed + 1).coerceAtMost(7)) }) {
                        Icon(Icons.Default.Add, null, tint = Color.White)
                    }
                }
                Button(
                    onClick = onToggleSync,
                    colors = ButtonDefaults.buttonColors(containerColor = if (isSync) Color(0xFF1E88E5) else Color.DarkGray)
                ) {
                    Text("SYNC")
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("PASAŻER", color = Color.Gray)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { onRightTempChange((rightTemp - 0.5f).coerceAtLeast(16f)) }) {
                        Icon(Icons.Default.Remove, null, tint = Color(0xFF42A5F5))
                    }
                    Text(String.format(Locale.US, "%.1f°C", rightTemp), color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    IconButton(onClick = { onRightTempChange((rightTemp + 0.5f).coerceAtMost(28f)) }) {
                        Icon(Icons.Default.Add, null, tint = Color(0xFFEF5350))
                    }
                }
                Button(onClick = onRightHeat) { Text("Grzanie fotela: $rightHeat/3") }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
fun MibAmbientScreen(
    isOn: Boolean,
    selectedColor: Color,
    brightness: Float,
    connectedCount: Int,
    onToggleOn: () -> Unit,
    onColorSelect: (Color) -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onScanBle: () -> Unit,
    onBack: () -> Unit
) {
    val colorsList = listOf(
        Color(0xFF0091EA),
        Color(0xFF00E676),
        Color(0xFFFF1744),
        Color(0xFFFFEA00),
        Color(0xFFD500F9),
        Color.White
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF101318))
            .padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("OŚWIETLENIE AMBIENTE (Połączono: $connectedCount)", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Button(onClick = onBack, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E88E5))) {
                Text("Powrót")
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            colorsList.forEach { c ->
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(c)
                        .border(if (c == selectedColor) 4.dp else 1.dp, Color.White, CircleShape)
                        .clickable { onColorSelect(c) }
                )
            }
        }

        Column {
            Text("Jasność: ${(brightness * 100).toInt()}%", color = Color.White)
            Slider(value = brightness, onValueChange = onBrightnessChange)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onToggleOn, modifier = Modifier.weight(1f)) {
                Text(if (isOn) "Wyłącz LED" else "Włącz LED")
            }
            Button(onClick = onScanBle, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32))) {
                Text("Szukaj modułów BLE")
            }
        }
    }
}

@SuppressLint("MissingPermission")
private fun scanAndConnectBle(context: Context, gatts: MutableList<BluetoothGatt>) {
    val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return
    val scanner = bm.adapter?.bluetoothLeScanner ?: return
    Toast.makeText(context, "Skanowanie modułów Ambiente BLE...", Toast.LENGTH_SHORT).show()
    scanner.startScan(object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.device.name ?: return
            if (name.contains("LED", true) || name.contains("ELK", true) || name.contains("TRIONES", true)) {
                result.device.connectGatt(context, false, object : BluetoothGattCallback() {
                    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                        if (newState == BluetoothGatt.STATE_CONNECTED && !gatts.contains(gatt)) {
                            gatts.add(gatt)
                        }
                    }
                })
            }
        }
    })
}

private suspend fun searchRadioBrowser(query: String): List<HybridStation> = withContext(Dispatchers.IO) {
    try {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://de1.api.radio-browser.info/json/stations/byname/$encoded?limit=25&hidebroken=true"
        val jsonStr = URL(url).readText()
        val arr = JSONArray(jsonStr)
        val results = mutableListOf<HybridStation>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val stream = o.optString("url_resolved").ifBlank { o.optString("url") }
            if (stream.isNotBlank()) {
                results.add(
                    HybridStation(
                        name = o.optString("name", "Radio").trim(),
                        fmFrequencyKhz = 98000,
                        streamUrl = stream,
                        logoUrl = o.optString("favicon", ""),
                        brandColorHex = 0xFF1565C0
                    )
                )
            }
        }
        results
    } catch (_: Exception) {
        emptyList()
    }
}

private suspend fun fetchItunesArtwork(term: String): String? = withContext(Dispatchers.IO) {
    try {
        val encoded = URLEncoder.encode(term, "UTF-8")
        val jsonStr = URL("https://itunes.apple.com/search?term=$encoded&entity=song&limit=1").readText()
        val results = JSONObject(jsonStr).getJSONArray("results")
        if (results.length() > 0) {
            results.getJSONObject(0).optString("artworkUrl100").replace("100x100", "600x600")
        } else null
    } catch (_: Exception) {
        null
    }
}
