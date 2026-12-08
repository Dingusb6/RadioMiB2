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
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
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
import androidx.compose.ui.text.font.FontFamily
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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.*
import kotlin.coroutines.resume

data class HybridStation(
    val name: String,
    val fmFrequencyKhz: Int,
    val streamUrl: String,
    val logoUrl: String,
    val brandColorHex: Long = 0xFF0078D7,
    val category: String = "Ogólnopolskie",
    val rdsPty: String = "POP MUSIC",
    val replaioUrl: String = ""
)

enum class VwMibTheme(
    val label: String,
    val accent: Color,
    val accentDark: Color,
    val selectionBg: Color
) {
    VW_BLUE("VW Discover Blue", Color(0xFF1E88E5), Color(0xFF0D47A1), Color(0xFF1565C0)),
    GTI_RED("VW GTI Red", Color(0xFFE53935), Color(0xFF8E0000), Color(0xFFC62828)),
    GTE_CYAN("VW GTE / e-Golf", Color(0xFF00ACC1), Color(0xFF006064), Color(0xFF00838F)),
    R_LINE_AMBER("VW Amber Gold", Color(0xFFFFB300), Color(0xFF8D6E00), Color(0xFFEF6C00)),
    SKODA_GREEN("VAG Green", Color(0xFF43A047), Color(0xFF1B5E20), Color(0xFF2E7D32))
}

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

enum class AppScreen { RADIO, MENU, SEARCH, CAR, CLIMATE, AMBIENT, SETTINGS }

private fun getAllPolishStations(): List<HybridStation> = listOf(
    // --- YANOSIK & EDM (NAPRAWIONE STRUMIENIE + REPLAiO) ---
    HybridStation(
        name = "Radio Yanosik",
        fmFrequencyKhz = 99900,
        streamUrl = "https://stream.radioyanosik.pl/yanosik",
        logoUrl = "",
        brandColorHex = 0xFFFF3D00,
        category = "EDM / Yanosik",
        rdsPty = "AUTO / HITS",
        replaioUrl = "https://replaio.com/pl/radio/radio-yanosik-139288"
    ),
    HybridStation(
        name = "Radio Yanosik EDM",
        fmFrequencyKhz = 100100,
        streamUrl = "https://stream.radioyanosik.pl/edm",
        logoUrl = "",
        brandColorHex = 0xFF00E5FF,
        category = "EDM / Yanosik",
        rdsPty = "EDM / CLUB",
        replaioUrl = "https://replaio.com/pl/radio/radio-yanosik-edm-139291"
    ),
    HybridStation(
        name = "Radio Yanosik 80s",
        fmFrequencyKhz = 100300,
        streamUrl = "https://stream.radioyanosik.pl/80s",
        logoUrl = "",
        brandColorHex = 0xFFFF6D00,
        category = "EDM / Yanosik",
        rdsPty = "80S / RETRO",
        replaioUrl = "https://replaio.com/pl/radio/radio-yanosik-80s-139293"
    ),
    HybridStation(
        name = "RMF Dance",
        fmFrequencyKhz = 96100,
        streamUrl = "https://rs101-krk.rmfstream.pl/DANCE",
        logoUrl = "",
        brandColorHex = 0xFF0091EA,
        category = "EDM / Yanosik",
        rdsPty = "EDM / DANCE"
    ),
    HybridStation(
        name = "RMF Club",
        fmFrequencyKhz = 96300,
        streamUrl = "https://rs102-krk.rmfstream.pl/CLUB",
        logoUrl = "",
        brandColorHex = 0xFF6200EA,
        category = "EDM / Yanosik",
        rdsPty = "CLUB / HOUSE"
    ),
    HybridStation(
        name = "Eska Impreska",
        fmFrequencyKhz = 105800,
        streamUrl = "https://ic1.smcdn.pl/6140-1.mp3",
        logoUrl = "",
        brandColorHex = 0xFFFF6F00,
        category = "EDM / Yanosik",
        rdsPty = "PARTY / EDM"
    ),
    HybridStation(
        name = "Radio Party",
        fmFrequencyKhz = 102000,
        streamUrl = "https://s2.radioparty.pl:7000/stream",
        logoUrl = "",
        brandColorHex = 0xFFD500F9,
        category = "EDM / Yanosik",
        rdsPty = "CLUB / TRANCE"
    ),
    HybridStation(
        name = "Radio Party House",
        fmFrequencyKhz = 102200,
        streamUrl = "https://s2.radioparty.pl:8010/stream",
        logoUrl = "",
        brandColorHex = 0xFF00B8D4,
        category = "EDM / Yanosik",
        rdsPty = "DEEP / HOUSE"
    ),
    HybridStation(
        name = "Disco Party",
        fmFrequencyKhz = 103000,
        streamUrl = "https://s1.slotex.pl/shoutcast/7598/stream",
        logoUrl = "",
        brandColorHex = 0xFF6A1B9A,
        category = "EDM / Yanosik",
        rdsPty = "DISCO DANCE"
    ),
    HybridStation(
        name = "FTB Radio",
        fmFrequencyKhz = 106200,
        streamUrl = "https://play.radioftb.net:8000/stream",
        logoUrl = "",
        brandColorHex = 0xFF2962FF,
        category = "EDM / Yanosik",
        rdsPty = "HANDS UP / EDM"
    ),
    HybridStation(
        name = "Open.FM Impreza",
        fmFrequencyKhz = 101800,
        streamUrl = "https://stream.open.fm/2",
        logoUrl = "",
        brandColorHex = 0xFF00C853,
        category = "EDM / Yanosik",
        rdsPty = "DANCE / CLUB"
    ),
    HybridStation(
        name = "Open.FM Club 90",
        fmFrequencyKhz = 101900,
        streamUrl = "https://stream.open.fm/8",
        logoUrl = "",
        brandColorHex = 0xFFC51162,
        category = "EDM / Yanosik",
        rdsPty = "EURODANCE"
    ),
    HybridStation(
        name = "Muzyczne Radio DMC",
        fmFrequencyKhz = 105800,
        streamUrl = "https://stream3.nadaje.com:9001/stream",
        logoUrl = "",
        brandColorHex = 0xFF1565C0,
        category = "EDM / Yanosik",
        rdsPty = "DANCE MIX"
    ),

    // --- OGÓLNOPOLSKIE ---
    HybridStation("RMF FM", 98000, "https://rs6-krk2.rmfstream.pl/RMFFM48", "", 0xFFFFD600, "Ogólnopolskie", "POP / INFO"),
    HybridStation("Radio ZET", 107500, "https://zt02.cdn.eurozet.pl/zet-net.mp3", "", 0xFFD50000, "Ogólnopolskie", "POP MUSIC"),
    HybridStation("Radio Eska", 105600, "https://ic1.smcdn.pl/2380-1.mp3", "", 0xFFFF6D00, "Ogólnopolskie", "HITS / DANCE"),
    HybridStation("RMF MAXX", 95800, "https://rs9-krk2.rmfstream.pl/RMFMAXX48", "", 0xFF00B0FF, "Ogólnopolskie", "HOT HITS"),
    HybridStation("Antyradio", 94000, "https://an.cdn.eurozet.pl/ant-waw.mp3", "", 0xFF212121, "Ogólnopolskie", "ROCK MUSIC"),
    HybridStation("VOX FM", 104400, "https://ic1.smcdn.pl/3990-1.mp3", "", 0xFFAA00FF, "Ogólnopolskie", "DANCE / DISCO"),
    HybridStation("Meloradio", 97800, "https://ml.cdn.eurozet.pl/mel-net.mp3", "", 0xFFFF4081, "Ogólnopolskie", "EASY LISTENING"),
    HybridStation("TOK FM", 97700, "https://radiostream.pl/tuba10-1.mp3", "", 0xFF00C853, "Ogólnopolskie", "NEWS / TALK"),
    HybridStation("Radio 357", 99100, "https://stream.rcs.revma.com/ye5kghkgcm0uv", "", 0xFFFFAB00, "Ogólnopolskie", "VARIED / ROCK"),
    HybridStation("Nowy Świat", 100500, "https://stream.rcs.revma.com/ypqt40u0x1zuv", "", 0xFF1565C0, "Ogólnopolskie", "VARIED"),
    HybridStation("Radio Pogoda", 88400, "https://radiostream.pl/tuba38-1.mp3", "", 0xFF2E7D32, "Ogólnopolskie", "OLDIES"),
    HybridStation("Eska Rock", 93300, "https://ic1.smcdn.pl/5380-1.mp3", "", 0xFFB71C1C, "Ogólnopolskie", "ROCK"),
    HybridStation("Chillizet", 101500, "https://ch.cdn.eurozet.pl/chi-net.mp3", "", 0xFF00838F, "Ogólnopolskie", "CHILLOUT"),
    HybridStation("Radio Plus", 96500, "https://ic1.smcdn.pl/4010-1.mp3", "", 0xFFEF6C00, "Ogólnopolskie", "CLASSIC HITS"),
    HybridStation("Złote Przeboje", 100100, "https://radiostream.pl/tuba9-1.mp3", "", 0xFFF9A825, "Ogólnopolskie", "OLDIES / POP"),
    HybridStation("PR Jedynka", 92300, "https://mp3.polskieradio.pl:8900/", "", 0xFF0D47A1, "Ogólnopolskie", "INFO / POP"),
    HybridStation("PR Dwójka", 104900, "https://mp3.polskieradio.pl:8902/", "", 0xFF4527A0, "Ogólnopolskie", "CLASSICAL"),
    HybridStation("PR Trójka", 98800, "https://mp3.polskieradio.pl:8904/", "", 0xFFC62828, "Ogólnopolskie", "CULTURE / ROCK"),
    HybridStation("PR Czwórka", 102400, "https://mp3.polskieradio.pl:8906/", "", 0xFF00897B, "Ogólnopolskie", "ELECTRONIC"),
    HybridStation("Polskie Radio 24", 101000, "https://mp3.polskieradio.pl:8480/", "", 0xFF283593, "Ogólnopolskie", "NEWS"),
    HybridStation("Rock Radio", 103700, "https://radiostream.pl/tuba8-1.mp3", "", 0xFF37474F, "Ogólnopolskie", "CLASSIC ROCK"),
    HybridStation("Eska2", 89800, "https://ic1.smcdn.pl/1380-1.mp3", "", 0xFFD84315, "Ogólnopolskie", "POLISH HITS"),
    HybridStation("Radio Wnet", 87800, "https://audio.radiownet.pl:8000/stream64", "", 0xFF4E342E, "Ogólnopolskie", "TALK / FOLK"),

    // --- ŚWIĘTOKRZYSKIE ---
    HybridStation("Radio Kielce", 101400, "https://streaming.radio.kielce.pl:8000/rk1", "", 0xFF0277BD, "Świętokrzyskie", "REGIONAL / INFO"),
    HybridStation("Radio Ostrowiec", 95200, "https://stream.radioostrowiec.pl:8000/stream", "", 0xFFE65100, "Świętokrzyskie", "OSTROWIEC / POP"),
    HybridStation("Radio eM Kielce", 107900, "https://stream.emkielce.pl:8000/emkielce.mp3", "", 0xFF1976D2, "Świętokrzyskie", "REGIONAL"),
    HybridStation("Radio Rekord Św.", 100800, "https://stream4.nadaje.com:8300/rekordswietokrzyskie", "", 0xFFD32F2F, "Świętokrzyskie", "KIELCE / HITS"),
    HybridStation("Radio Fama Kielce", 100800, "https://stream2.nadaje.com:8076/", "", 0xFF7B1FA2, "Świętokrzyskie", "KIELCE / POP"),
    HybridStation("Eska Kielce", 103300, "https://ic1.smcdn.pl/2290-1.mp3", "", 0xFFFF6D00, "Świętokrzyskie", "KIELCE / HITS")
)

private fun getDefaultPresets(): List<HybridStation> {
    val all = getAllPolishStations()
    val preferred = listOf(
        "Radio Yanosik", "Radio Yanosik EDM", "RMF FM", "Radio ZET", "Radio Eska",
        "Radio Ostrowiec", "Radio Kielce", "RMF Dance", "RMF Club", "Radio Party",
        "RMF MAXX", "Antyradio", "VOX FM", "Radio Rekord Św.", "Radio 357"
    )
    return preferred.mapNotNull { name -> all.find { it.name == name } }
}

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
        obj.put("cat", st.category)
        obj.put("pty", st.rdsPty)
        obj.put("replaio", st.replaioUrl)
        arr.put(obj)
    }
    prefs.edit().putString("saved_stations_v4", arr.toString()).apply()
}

private fun loadStationsFromPrefs(context: Context): MutableList<HybridStation> {
    val prefs = context.getSharedPreferences("mib_radio_prefs", Context.MODE_PRIVATE)
    val raw = prefs.getString("saved_stations_v4", null) ?: return getDefaultPresets().toMutableList()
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
                    brandColorHex = o.optLong("color", 0xFF0078D7),
                    category = o.optString("cat", "Ogólnopolskie"),
                    rdsPty = o.optString("pty", "POP MUSIC"),
                    replaioUrl = o.optString("replaio", "")
                )
            )
        }
        if (out.isEmpty()) getDefaultPresets().toMutableList() else out
    } catch (_: Exception) {
        getDefaultPresets().toMutableList()
    }
}

private fun saveThemeToPrefs(context: Context, theme: VwMibTheme) {
    context.getSharedPreferences("mib_radio_prefs", Context.MODE_PRIVATE)
        .edit()
        .putString("vw_theme", theme.name)
        .apply()
}

private fun loadThemeFromPrefs(context: Context): VwMibTheme {
    val saved = context.getSharedPreferences("mib_radio_prefs", Context.MODE_PRIVATE)
        .getString("vw_theme", VwMibTheme.VW_BLUE.name)
    return try {
        VwMibTheme.valueOf(saved ?: VwMibTheme.VW_BLUE.name)
    } catch (_: Exception) {
        VwMibTheme.VW_BLUE
    }
}

@SuppressLint("MissingPermission")
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PassatMibCompleteApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasLocationPermission = (result[Manifest.permission.ACCESS_FINE_LOCATION] == true) ||
            (result[Manifest.permission.ACCESS_COARSE_LOCATION] == true)
    }

    LaunchedEffect(Unit) {
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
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

    var activeTheme by remember { mutableStateOf(loadThemeFromPrefs(context)) }
    var currentScreen by remember { mutableStateOf(AppScreen.RADIO) }
    var currentIndex by remember { mutableIntStateOf(0) }
    var isFmMode by remember { mutableStateOf(false) }
    var showFmScaleBar by remember { mutableStateOf(false) }
    var fmFreqSlider by remember { mutableFloatStateOf(98.0f) }

    var showCoverMode by remember { mutableStateOf(false) }
    var currentCoverUrl by remember { mutableStateOf<String?>(null) }
    var rdsRadioText by remember { mutableStateOf("Gotowy do odtwarzania") }
    var rdsArtist by remember { mutableStateOf("") }
    var rdsTitle by remember { mutableStateOf("") }
    var isPlaying by remember { mutableStateOf(false) }

    var currentTime by remember { mutableStateOf("08:43") }
    var currentStreetOnly by remember { mutableStateOf("Ustalanie ulicy...") }
    var gpsFixActive by remember { mutableStateOf(false) }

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

    fun playStationWithFallback(st: HybridStation, prefixLabel: String = "RDS") {
        isFmMode = false
        currentCoverUrl = null
        rdsArtist = ""
        rdsTitle = ""
        rdsRadioText = "$prefixLabel: ${st.name} (${st.category})..."

        scope.launch {
            val resolvedUrl = resolveWorkingStreamUrl(st)
            withContext(Dispatchers.Main) {
                if (!resolvedUrl.isNullOrBlank()) {
                    exoPlayer.setMediaItem(MediaItem.fromUri(resolvedUrl))
                    exoPlayer.prepare()
                    exoPlayer.play()
                } else {
                    rdsRadioText = "Brak strumienia dla: ${st.name} — użyj REPLAiO w wyszukiwarce"
                }
            }
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                rdsRadioText = "Błąd strumienia — sprawdź internet lub otwórz w REPLAiO"
            }

            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                val rawTitle = mediaMetadata.title?.toString()?.trim().orEmpty()
                val rawArtist = mediaMetadata.artist?.toString()?.trim().orEmpty()

                if (rawArtist.isNotBlank() && rawTitle.isNotBlank()) {
                    rdsArtist = rawArtist
                    rdsTitle = rawTitle
                    rdsRadioText = "$rawArtist - $rawTitle"
                } else if (rawTitle.contains(" - ")) {
                    val parts = rawTitle.split(" - ", limit = 2)
                    rdsArtist = parts[0].trim()
                    rdsTitle = parts[1].trim()
                    rdsRadioText = rawTitle
                } else if (rawTitle.isNotBlank()) {
                    rdsArtist = ""
                    rdsTitle = rawTitle
                    rdsRadioText = rawTitle
                }

                if (rdsRadioText.isNotBlank() && !rdsRadioText.startsWith("RDS:") && !rdsRadioText.startsWith("Błąd")) {
                    scope.launch {
                        currentCoverUrl = fetchItunesArtwork(rdsRadioText)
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
        if (!isFmMode && st.streamUrl.isNotBlank()) {
            playStationWithFallback(st, "RDS")
        } else {
            exoPlayer.pause()
            rdsRadioText = String.format(Locale.US, "%.1f MHz • FM STEREO", fmFreqSlider)
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            currentTime = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            delay(5000)
        }
    }

    // --- GPS: TYLKO NAZWA ULICY (BEZ MIASTA) ---
    DisposableEffect(context, hasLocationPermission) {
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

        suspend fun resolveStreetFromLocation(loc: Location) {
            gpsFixActive = true
            val streetOnly = reverseGeocodeStreetOnly(context, loc.latitude, loc.longitude)
            withContext(Dispatchers.Main) {
                currentStreetOnly = if (!streetOnly.isNullOrBlank()) {
                    streetOnly
                } else {
                    String.format(Locale.US, "%.4f, %.4f", loc.latitude, loc.longitude)
                }
            }
        }

        val locListener = object : LocationListener {
            override fun onLocationChanged(loc: Location) {
                scope.launch(Dispatchers.IO) {
                    resolveStreetFromLocation(loc)
                }
            }

            override fun onProviderDisabled(provider: String) {
                if (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) &&
                    !locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
                ) {
                    currentStreetOnly = "Brak GPS"
                    gpsFixActive = false
                }
            }
        }

        if (hasLocationPermission) {
            val providers = listOfNotNull(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) LocationManager.FUSED_PROVIDER else null,
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER
            ).filter {
                try {
                    locationManager.allProviders.contains(it)
                } catch (_: Exception) {
                    false
                }
            }

            val lastBest = providers.mapNotNull { p ->
                try { locationManager.getLastKnownLocation(p) } catch (_: Exception) { null }
            }.maxByOrNull { it.time }

            if (lastBest != null) {
                scope.launch(Dispatchers.IO) {
                    resolveStreetFromLocation(lastBest)
                }
            } else {
                currentStreetOnly = "Szukanie ulicy..."
            }

            providers.forEach { provider ->
                try {
                    locationManager.requestLocationUpdates(provider, 5000L, 10f, locListener)
                } catch (_: Exception) { }
            }
        } else {
            currentStreetOnly = "Brak GPS"
            gpsFixActive = false
        }

        onDispose {
            try {
                locationManager.removeUpdates(locListener)
            } catch (_: Exception) { }
        }
    }

    val mibBgDark = Color(0xFF0D1015)
    val mibAccent = activeTheme.accent

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(mibBgDark)
    ) {
        when (currentScreen) {
            AppScreen.RADIO -> {
                val activeStation = stations.getOrNull(currentIndex.coerceIn(0, (stations.size - 1).coerceAtLeast(0)))

                Column(modifier = Modifier.fillMaxSize()) {
                    // GÓRNY PASEK STATUSU W STYLU ORYGINALNEGO VW MIB (ZEGAR PO LEWEJ, ULICA PO PRAWEJ ZAMIAST GATUNKU)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xFF1A2029), Color(0xFF0B0E13))
                                )
                            )
                            .border(0.5.dp, Color(0xFF2A3342))
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        // LEWA STRONA: ORYGINALNY ZEGAR MIB + PASMO
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = currentTime,
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.SansSerif,
                                letterSpacing = 0.5.sp
                            )
                            Spacer(Modifier.width(12.dp))
                            Box(
                                modifier = Modifier
                                    .background(Color(0xFF12171F), RoundedCornerShape(2.dp))
                                    .border(0.5.dp, mibAccent.copy(alpha = 0.65f), RoundedCornerShape(2.dp))
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = if (isFmMode) "FM" else "WEB",
                                    color = mibAccent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // ŚRODEK: STATUS ODTWARZANIA
                        Text(
                            text = if (isPlaying) "STEREO" else "PAUZA",
                            color = if (isPlaying) Color(0xFF81C784) else Color(0xFF90A4AE),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.8.sp
                        )

                        // PRAWA STRONA: AKTUALNA ULICA (ZAMIAST GATUNKU)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.End,
                            modifier = Modifier.widthIn(max = 260.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Navigation,
                                contentDescription = null,
                                tint = if (gpsFixActive) mibAccent else Color.Gray,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = currentStreetOnly,
                                color = Color(0xFFECEFF1),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.End
                            )
                        }
                    }

                    // ŚRODKOWY PANEL AKTYWNEJ STACJI + ROZBUDOWANY RDS MIB2
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xFF141922), Color(0xFF0D1015))
                                )
                            )
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color(0xFF28313E), Color(0xFF181E26))
                                    )
                                )
                                .border(1.dp, Color(0xFF3E4B5B), RoundedCornerShape(4.dp))
                                .clickable {
                                    if (stations.isNotEmpty()) {
                                        currentIndex = if (currentIndex - 1 < 0) stations.lastIndex else currentIndex - 1
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Poprzednia", tint = Color.White, modifier = Modifier.size(34.dp))
                        }

                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (activeStation != null) {
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color(activeStation.brandColorHex))
                                        .border(1.dp, Color(0xFF455A64), RoundedCornerShape(4.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (showCoverMode && !currentCoverUrl.isNullOrBlank()) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context).data(currentCoverUrl).crossfade(true).build(),
                                            contentDescription = "Okładka",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else if (activeStation.logoUrl.isNotBlank()) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context).data(activeStation.logoUrl).crossfade(true).build(),
                                            contentDescription = activeStation.name,
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.fillMaxSize().padding(6.dp)
                                        )
                                    } else {
                                        val txtColor = if (activeStation.brandColorHex == 0xFFFFD600 || activeStation.brandColorHex == 0xFFFFAB00 || activeStation.brandColorHex == 0xFFF9A825 || activeStation.brandColorHex == 0xFF00E5FF) Color.Black else Color.White
                                        Text(
                                            text = activeStation.name.uppercase(),
                                            color = txtColor,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 11.sp,
                                            textAlign = TextAlign.Center,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(4.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.width(14.dp))
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = activeStation?.name ?: "Brak stacji",
                                        color = Color.White,
                                        fontSize = 24.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (activeStation != null) {
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            text = String.format(Locale.US, "%.1f MHz", activeStation.fmFrequencyKhz / 1000f),
                                            color = mibAccent,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                Spacer(Modifier.height(3.dp))

                                if (rdsArtist.isNotBlank() && rdsTitle.isNotBlank()) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Person, contentDescription = null, tint = mibAccent, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = rdsArtist,
                                            color = Color.White,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Icon(Icons.Default.MusicNote, contentDescription = null, tint = Color(0xFF90A4AE), modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = rdsTitle,
                                            color = Color(0xFFCFD8DC),
                                            fontSize = 14.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                } else {
                                    Text(
                                        text = rdsRadioText,
                                        color = Color(0xFFB0BEC5),
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color(0xFF28313E), Color(0xFF181E26))
                                    )
                                )
                                .border(1.dp, Color(0xFF3E4B5B), RoundedCornerShape(4.dp))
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

                    // WYSUWANA SKALA FM
                    AnimatedVisibility(visible = showFmScaleBar) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 4.dp)
                                .background(Color(0xFF151A22), RoundedCornerShape(4.dp))
                                .border(1.dp, Color(0xFF2C3645), RoundedCornerShape(4.dp))
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("87.5 MHz", color = Color.Gray, fontSize = 12.sp)
                                Text(String.format(Locale.US, "FM %.1f MHz", fmFreqSlider), color = mibAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text("108.0 MHz", color = Color.Gray, fontSize = 12.sp)
                            }
                            Slider(
                                value = fmFreqSlider,
                                onValueChange = {
                                    fmFreqSlider = it
                                    if (isFmMode) {
                                        rdsRadioText = String.format(Locale.US, "%.1f MHz • Strojenie ręczne FM", it)
                                    }
                                },
                                valueRange = 87.5f..108.0f,
                                colors = SliderDefaults.colors(thumbColor = mibAccent, activeTrackColor = mibAccent)
                            )
                        }
                    }

                    // KARUZELA 5 KAFELKÓW PRESETÓW MIB2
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
                                                .height(148.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .border(
                                                    width = if (isSelected) 3.dp else 1.dp,
                                                    color = if (isSelected) mibAccent else Color(0xFF37474F),
                                                    shape = RoundedCornerShape(4.dp)
                                                )
                                                .combinedClickable(
                                                    onClick = { currentIndex = idx },
                                                    onLongClick = {
                                                        val currentSt = stations.getOrNull(currentIndex)
                                                        if (currentSt != null && idx != currentIndex) {
                                                            stations[idx] = currentSt
                                                            saveStationsToPrefs(context, stations)
                                                            Toast.makeText(context, "Zapisano ${currentSt.name} na pozycji ${idx + 1}", Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                )
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxWidth()
                                                    .background(Color(0xFFECEFF1)),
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
                                                    val textColor = if (st.brandColorHex == 0xFFFFD600 || st.brandColorHex == 0xFFFFAB00 || st.brandColorHex == 0xFFF9A825 || st.brandColorHex == 0xFF00E5FF) Color.Black else Color.White
                                                    Box(
                                                        modifier = Modifier
                                                            .padding(7.dp)
                                                            .fillMaxSize()
                                                            .clip(RoundedCornerShape(5.dp))
                                                            .background(badgeColor),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Text(
                                                            text = st.name.uppercase(),
                                                            color = textColor,
                                                            fontWeight = FontWeight.ExtraBold,
                                                            fontSize = 14.sp,
                                                            textAlign = TextAlign.Center,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.padding(4.dp)
                                                        )
                                                    }
                                                }

                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.TopStart)
                                                        .background(Color(0xCC10141A), RoundedCornerShape(bottomEnd = 4.dp))
                                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                                ) {
                                                    Text(
                                                        text = "${idx + 1}",
                                                        color = Color.White,
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                            }

                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .background(if (isSelected) activeTheme.selectionBg else Color(0xFF212934))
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
                                                .height(148.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color(0xFF141920))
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

                    // WSKAŹNIK STRON PRESETÓW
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
                                    .background(if (pagerState.currentPage == p) mibAccent else Color.Gray)
                            )
                        }
                    }

                    // DOLNY PASEK FUNKCYJNY VW DISCOVER MEDIA / MIB2
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(62.dp)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xFF1D232D), Color(0xFF10141B))
                                )
                            )
                            .border(1.dp, Color(0xFF2E3746)),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MibBottomTab(
                            title = "Pasmo",
                            subtitle = if (isFmMode) "FM" else "ONLINE",
                            accent = mibAccent,
                            modifier = Modifier.weight(1f)
                        ) {
                            isFmMode = !isFmMode
                        }
                        VerticalDivider(color = Color(0xFF2E3744), modifier = Modifier.height(36.dp))

                        MibBottomTab(
                            title = "Lista stacji",
                            icon = Icons.AutoMirrored.Filled.List,
                            accent = mibAccent,
                            modifier = Modifier.weight(1f)
                        ) {
                            currentScreen = AppScreen.SEARCH
                        }
                        VerticalDivider(color = Color(0xFF2E3744), modifier = Modifier.height(36.dp))

                        MibBottomTab(
                            title = "Ręcznie",
                            icon = Icons.Default.Tune,
                            active = showFmScaleBar,
                            accent = mibAccent,
                            modifier = Modifier.weight(1f)
                        ) {
                            showFmScaleBar = !showFmScaleBar
                        }
                        VerticalDivider(color = Color(0xFF2E3744), modifier = Modifier.height(36.dp))

                        MibBottomTab(
                            title = "Widok",
                            subtitle = if (showCoverMode) "OKŁADKA" else "LOGO",
                            active = showCoverMode,
                            accent = mibAccent,
                            modifier = Modifier.weight(1f)
                        ) {
                            showCoverMode = !showCoverMode
                        }
                        VerticalDivider(color = Color(0xFF2E3744), modifier = Modifier.height(36.dp))

                        MibBottomTab(
                            title = "Menu",
                            icon = Icons.Default.Apps,
                            accent = mibAccent,
                            modifier = Modifier.weight(1f)
                        ) {
                            currentScreen = AppScreen.MENU
                        }
                    }
                }
            }

            AppScreen.MENU -> {
                MibGridMenuScreen(
                    activeTheme = activeTheme,
                    onSelectScreen = { screen -> currentScreen = screen },
                    onBackToRadio = { currentScreen = AppScreen.RADIO }
                )
            }

            AppScreen.SEARCH -> {
                PolishStationSearchScreen(
                    activeTheme = activeTheme,
                    savedStations = stations,
                    onPlayTemp = { st ->
                        playStationWithFallback(st, "Podgląd PL")
                    },
                    onOpenReplaio = { st ->
                        openStationInReplaio(context, st)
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
                    activeTheme = activeTheme,
                    onOpenClimate = { currentScreen = AppScreen.CLIMATE },
                    onBack = { currentScreen = AppScreen.MENU }
                )
            }

            AppScreen.CLIMATE -> {
                MibClimateScreen(
                    activeTheme = activeTheme,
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
                    activeTheme = activeTheme,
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

            AppScreen.SETTINGS -> {
                MibSettingsScreen(
                    activeTheme = activeTheme,
                    savedStations = stations,
                    currentIndex = currentIndex,
                    onSelectTheme = { newTheme ->
                        activeTheme = newTheme
                        saveThemeToPrefs(context, newTheme)
                    },
                    onSaveCustomLogo = { slotIdx, customLogoUrl ->
                        if (slotIdx in stations.indices) {
                            stations[slotIdx] = stations[slotIdx].copy(logoUrl = customLogoUrl.trim())
                            saveStationsToPrefs(context, stations)
                            Toast.makeText(context, "Zapisano własne logo dla: ${stations[slotIdx].name}", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onResetStations = {
                        stations.clear()
                        stations.addAll(getDefaultPresets())
                        saveStationsToPrefs(context, stations)
                        currentIndex = 0
                        Toast.makeText(context, "Przywrócono domyślną listę 15 polskich stacji", Toast.LENGTH_SHORT).show()
                    },
                    onBack = { currentScreen = AppScreen.MENU }
                )
            }
        }

        if (stationToAssign != null) {
            val st = stationToAssign!!
            AlertDialog(
                onDismissRequest = { stationToAssign = null },
                containerColor = Color(0xFF181D26),
                titleContentColor = Color.White,
                textContentColor = Color.LightGray,
                title = { Text("Zapisz stację: ${st.name}") },
                text = {
                    Column {
                        Text("Wybierz numer kafelka (1–15), pod którym zapisać polską stację:")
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
                                    Text("Kafelek ${slotIdx + 1}", color = mibAccent, fontWeight = FontWeight.Bold)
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
    accent: Color = Color(0xFF1E88E5),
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
            color = if (active) accent else Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
        Spacer(Modifier.height(2.dp))
        if (subtitle != null) {
            Text(
                text = subtitle,
                color = if (active) accent else Color(0xFFB0BEC5),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        } else if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = if (active) accent else Color.LightGray,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun MibGridMenuScreen(
    activeTheme: VwMibTheme,
    onSelectScreen: (AppScreen) -> Unit,
    onBackToRadio: () -> Unit
) {
    val context = LocalContext.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0D12))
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
                    color = activeTheme.accent.copy(alpha = 0.16f),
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
                Text("VW DISCOVER MEDIA — MENU", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = onBackToRadio) {
                    Text("Wróć do Radia", color = activeTheme.accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                MibMenuTile("Radio", Icons.Default.Radio, activeTheme.accent, Modifier.weight(1f)) {
                    onSelectScreen(AppScreen.RADIO)
                }
                MibMenuTile("Stacje PL", Icons.Default.MusicNote, Color(0xFF00ACC1), Modifier.weight(1f)) {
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
                MibMenuTile("Klimatyzacja", Icons.Default.AcUnit, Color(0xFF039BE5), Modifier.weight(1f)) {
                    onSelectScreen(AppScreen.CLIMATE)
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
                MibMenuTile("Samochód", Icons.Default.DirectionsCar, Color(0xFF78909C), Modifier.weight(1f)) {
                    onSelectScreen(AppScreen.CAR)
                }
                MibMenuTile("Ambient LED", Icons.Default.Lightbulb, Color(0xFF8E24AA), Modifier.weight(1f)) {
                    onSelectScreen(AppScreen.AMBIENT)
                }
                MibMenuTile("Loga / Motywy", Icons.Default.Palette, activeTheme.accent, Modifier.weight(1f)) {
                    onSelectScreen(AppScreen.SETTINGS)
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
fun PolishStationSearchScreen(
    activeTheme: VwMibTheme,
    savedStations: List<HybridStation>,
    onPlayTemp: (HybridStation) -> Unit,
    onOpenReplaio: (HybridStation) -> Unit,
    onRequestAssign: (HybridStation) -> Unit,
    onSelectSaved: (Int) -> Unit,
    onClose: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val allBuiltInPolish = remember { getAllPolishStations() }
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("Wszystkie") }
    var isSearchingOnline by remember { mutableStateOf(false) }
    var onlinePolishResults by remember { mutableStateOf<List<HybridStation>>(emptyList()) }

    val categories = listOf("Wszystkie", "EDM / Yanosik", "Ogólnopolskie", "Świętokrzyskie", "Zapisane (1-15)")

    val filteredBuiltIn = remember(query, selectedCategory) {
        allBuiltInPolish.filter { st ->
            val matchesCat = when (selectedCategory) {
                "Wszystkie", "Zapisane (1-15)" -> true
                else -> st.category == selectedCategory
            }
            val q = query.trim().lowercase()
            val matchesQuery = q.isEmpty() ||
                st.name.lowercase().contains(q) ||
                st.category.lowercase().contains(q) ||
                st.rdsPty.lowercase().contains(q)
            matchesCat && matchesQuery
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0D1015))
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Polska Baza Stacji (${allBuiltInPolish.size} wbudowanych + PL Online / REPLAiO)", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Button(
                onClick = onClose,
                colors = ButtonDefaults.buttonColors(containerColor = activeTheme.accent)
            ) {
                Text("Zamknij")
            }
        }

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            categories.forEach { cat ->
                val active = selectedCategory == cat
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (active) activeTheme.accent else Color(0xFF1A2029))
                        .border(1.dp, if (active) activeTheme.accent else Color(0xFF333D4D), RoundedCornerShape(4.dp))
                        .clickable {
                            selectedCategory = cat
                            onlinePolishResults = emptyList()
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(cat, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Szukaj tylko w PL: np. Yanosik EDM, Ostrowiec, Kielce, RMF...", color = Color.Gray) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = activeTheme.accent,
                    unfocusedBorderColor = Color.Gray
                )
            )
            Spacer(Modifier.width(10.dp))
            Button(
                onClick = {
                    if (query.isNotBlank()) {
                        isSearchingOnline = true
                        scope.launch {
                            onlinePolishResults = searchPolishRadioBrowserOnly(query.trim())
                            isSearchingOnline = false
                        }
                    }
                },
                modifier = Modifier.height(54.dp),
                colors = ButtonDefaults.buttonColors(containerColor = activeTheme.accent)
            ) {
                Icon(Icons.Default.Search, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Szukaj w PL")
            }
        }

        Spacer(Modifier.height(10.dp))

        if (selectedCategory == "Zapisane (1-15)") {
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(savedStations.size) { idx ->
                    val st = savedStations[idx]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .background(Color(0xFF181D26), RoundedCornerShape(5.dp))
                            .clickable { onSelectSaved(idx) }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("${idx + 1}. ${st.name}", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text("${st.category} • ${st.rdsPty}", color = Color.Gray, fontSize = 12.sp)
                        }
                        Text(String.format(Locale.US, "%.1f MHz", st.fmFrequencyKhz / 1000f), color = activeTheme.accent, fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            val combinedList = remember(filteredBuiltIn, onlinePolishResults) {
                val seenNames = filteredBuiltIn.map { it.name.lowercase() }.toSet()
                filteredBuiltIn + onlinePolishResults.filter { it.name.lowercase() !in seenNames }
            }

            if (isSearchingOnline) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = activeTheme.accent)
                }
            } else {
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(combinedList) { st ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .background(Color(0xFF171C24), RoundedCornerShape(5.dp))
                                .border(0.5.dp, Color(0xFF283140), RoundedCornerShape(5.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(st.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = "${st.category} • ${String.format(Locale.US, "%.1f MHz", st.fmFrequencyKhz / 1000f)} • ${st.rdsPty}",
                                    color = activeTheme.accent,
                                    fontSize = 12.sp,
                                    maxLines = 1
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(onClick = { onPlayTemp(st) }) {
                                    Text("Graj", color = Color.White, fontSize = 12.sp)
                                }
                                OutlinedButton(onClick = { onOpenReplaio(st) }) {
                                    Text("REPLAiO", color = Color(0xFF4FC3F7), fontSize = 12.sp)
                                }
                                Button(
                                    onClick = { onRequestAssign(st) },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32))
                                ) {
                                    Text("Zapisz", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MibSettingsScreen(
    activeTheme: VwMibTheme,
    savedStations: List<HybridStation>,
    currentIndex: Int,
    onSelectTheme: (VwMibTheme) -> Unit,
    onSaveCustomLogo: (Int, String) -> Unit,
    onResetStations: () -> Unit,
    onBack: () -> Unit
) {
    var selectedSlot by remember { mutableIntStateOf(currentIndex.coerceIn(0, (savedStations.size - 1).coerceAtLeast(0))) }
    var customLogoInput by remember(selectedSlot, savedStations.size) {
        mutableStateOf(savedStations.getOrNull(selectedSlot)?.logoUrl ?: "")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0D1015))
            .padding(18.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("USTAWIENIA MIB2 — MOTYWY VW I WŁASNE LOGO STACJI", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Button(onClick = onBack, colors = ButtonDefaults.buttonColors(containerColor = activeTheme.accent)) {
                Text("Powrót")
            }
        }

        Column {
            Text("Motyw kolorystyczny VW:", color = Color.LightGray, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VwMibTheme.entries.forEach { theme ->
                    val selected = theme == activeTheme
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (selected) Color(0xFF1F2733) else Color(0xFF151921))
                            .border(if (selected) 2.dp else 1.dp, if (selected) theme.accent else Color(0xFF333E4F), RoundedCornerShape(5.dp))
                            .clickable { onSelectTheme(theme) }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(theme.accent)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(theme.label.removePrefix("VW "), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF151A22), RoundedCornerShape(6.dp))
                .border(1.dp, Color(0xFF2B3545), RoundedCornerShape(6.dp))
                .padding(12.dp)
        ) {
            Text("Wklej własne logo stacji (URL https://... lub ścieżka pliku lokalnego):", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))

            LazyColumn(modifier = Modifier.height(64.dp)) {
                items(savedStations.size) { idx ->
                    val st = savedStations[idx]
                    val isPicked = idx == selectedSlot
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (isPicked) activeTheme.selectionBg else Color(0xFF1C232E))
                            .clickable {
                                selectedSlot = idx
                                customLogoInput = st.logoUrl
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("${idx + 1}. ${st.name}", color = Color.White, fontSize = 12.sp, fontWeight = if (isPicked) FontWeight.Bold else FontWeight.Normal)
                        Text(if (st.logoUrl.isBlank()) "Domyślny badge" else "Własne logo", color = if (st.logoUrl.isBlank()) Color.Gray else Color(0xFF66BB6A), fontSize = 11.sp)
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = customLogoInput,
                    onValueChange = { customLogoInput = it },
                    placeholder = { Text("Wklej link do obrazka PNG/JPG lub /sdcard/...", color = Color.Gray, fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = activeTheme.accent,
                        unfocusedBorderColor = Color.Gray
                    )
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = { onSaveCustomLogo(selectedSlot, customLogoInput) },
                    modifier = Modifier.height(50.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32))
                ) {
                    Text("Zapisz logo")
                }
                Spacer(Modifier.width(6.dp))
                OutlinedButton(
                    onClick = {
                        customLogoInput = ""
                        onSaveCustomLogo(selectedSlot, "")
                    },
                    modifier = Modifier.height(50.dp)
                ) {
                    Text("Wyczyść", color = Color.LightGray)
                }
            }
        }

        Button(
            onClick = onResetStations,
            modifier = Modifier.fillMaxWidth().height(42.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF37474F))
        ) {
            Text("Przywróć fabryczną listę 15 polskich stacji na kafelkach", fontSize = 13.sp)
        }
    }
}

@Composable
fun MibCarStatusScreen(activeTheme: VwMibTheme, onOpenClimate: () -> Unit, onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0D1015))
            .padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("STATUS POJAZDU — VW PASSAT B6", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Button(onClick = onBack, colors = ButtonDefaults.buttonColors(containerColor = activeTheme.accent)) {
                Text("Powrót")
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            CarStatCard("Średnie spalanie", "6.2 l/100km", activeTheme.accent, Modifier.weight(1f))
            CarStatCard("Zasięg paliwa", "680 km", activeTheme.accent, Modifier.weight(1f))
            CarStatCard("Napięcie aku.", "14.2 V", activeTheme.accent, Modifier.weight(1f))
            CarStatCard("Status drzwi", "Zamknięte", activeTheme.accent, Modifier.weight(1f))
        }

        Button(
            onClick = onOpenClimate,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = activeTheme.accent)
        ) {
            Text("Otwórz panel Klimatyzacji Climatronic", fontSize = 16.sp)
        }
    }
}

@Composable
fun CarStatCard(title: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .background(Color(0xFF181E27), RoundedCornerShape(6.dp))
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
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
    activeTheme: VwMibTheme,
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
            .background(Color(0xFF0D1015))
            .padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("CLIMATRONIC", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Button(onClick = onBack, colors = ButtonDefaults.buttonColors(containerColor = activeTheme.accent)) {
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
                    colors = ButtonDefaults.buttonColors(containerColor = if (isSync) activeTheme.accent else Color.DarkGray)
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
    activeTheme: VwMibTheme,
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
            .background(Color(0xFF0D1015))
            .padding(20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("OŚWIETLENIE AMBIENTE (Połączono: $connectedCount)", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Button(onClick = onBack, colors = ButtonDefaults.buttonColors(containerColor = activeTheme.accent)) {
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

private fun openStationInReplaio(context: Context, st: HybridStation) {
    val targetUrl = st.replaioUrl.ifBlank {
        val q = URLEncoder.encode(st.name, "UTF-8")
        "https://replaio.com/pl/search?q=$q"
    }
    val replaioPackage = "com.replaio.radio"
    val appIntent = context.packageManager.getLaunchIntentForPackage(replaioPackage)
    try {
        if (appIntent != null) {
            val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                setPackage(replaioPackage)
            }
            context.startActivity(viewIntent)
        } else {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)))
        }
    } catch (_: Exception) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)))
        } catch (_: Exception) {
            Toast.makeText(context, "Nie udało się otworzyć REPLAiO", Toast.LENGTH_SHORT).show()
        }
    }
}

private suspend fun resolveWorkingStreamUrl(st: HybridStation): String? = withContext(Dispatchers.IO) {
    val candidates = mutableListOf<String>()
    if (st.streamUrl.isNotBlank()) candidates.add(st.streamUrl)

    when {
        st.name.equals("Radio Yanosik EDM", true) -> {
            candidates.addAll(
                listOf(
                    "https://stream.radioyanosik.pl/edm",
                    "https://s1.radioyanosik.pl/edm",
                    "https://stream.radioyanosik.pl/yanosik"
                )
            )
        }
        st.name.equals("Radio Yanosik", true) -> {
            candidates.addAll(
                listOf(
                    "https://stream.radioyanosik.pl/yanosik",
                    "https://s1.radioyanosik.pl/yanosik",
                    "https://stream.radioyanosik.pl/edm"
                )
            )
        }
    }

    for (url in candidates.distinct()) {
        if (isStreamReachable(url)) return@withContext url
    }

    val fallback = searchPolishRadioBrowserOnly(st.name).firstOrNull()?.streamUrl
    fallback ?: candidates.firstOrNull()
}

private fun isStreamReachable(streamUrl: String): Boolean {
    return try {
        val conn = (URL(streamUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Icy-MetaData", "1")
            connectTimeout = 3500
            readTimeout = 3500
            instanceFollowRedirects = true
        }
        conn.connect()
        val code = conn.responseCode
        conn.disconnect()
        code in 200..299 || code == 302
    } catch (_: Exception) {
        false
    }
}

private suspend fun reverseGeocodeStreetOnly(context: Context, lat: Double, lon: Double): String? {
    return try {
        val geocoder = Geocoder(context, Locale("pl", "PL"))
        val address: Address? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            suspendCancellableCoroutine { cont ->
                geocoder.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) {
                        if (cont.isActive) cont.resume(addresses.firstOrNull())
                    }

                    override fun onError(errorMessage: String?) {
                        if (cont.isActive) cont.resume(null)
                    }
                })
            }
        } else {
            @Suppress("DEPRECATION")
            geocoder.getFromLocation(lat, lon, 1)?.firstOrNull()
        }

        val street = address?.thoroughfare?.trim()
        val number = address?.subThoroughfare?.trim()
        when {
            !street.isNullOrBlank() && !number.isNullOrBlank() -> "$street $number"
            !street.isNullOrBlank() -> street
            else -> null
        }
    } catch (_: Exception) {
        null
    }
}

private suspend fun searchPolishRadioBrowserOnly(query: String): List<HybridStation> = withContext(Dispatchers.IO) {
    try {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = "https://de1.api.radio-browser.info/json/stations/search?name=$encoded&countrycode=PL&limit=30&hidebroken=true&order=votes&reverse=true"
        val jsonStr = URL(url).readText()
        val arr = JSONArray(jsonStr)
        val results = mutableListOf<HybridStation>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val stream = o.optString("url_resolved").ifBlank { o.optString("url") }
            if (stream.isNotBlank()) {
                val stationName = o.optString("name", "Polskie Radio").trim()
                val tags = o.optString("tags", "POLSKA").uppercase().take(22).ifBlank { "POLSKA" }
                results.add(
                    HybridStation(
                        name = stationName,
                        fmFrequencyKhz = 98000,
                        streamUrl = stream,
                        logoUrl = o.optString("favicon", ""),
                        brandColorHex = 0xFF1565C0,
                        category = "Online PL",
                        rdsPty = tags,
                        replaioUrl = "https://replaio.com/pl/search?q=${URLEncoder.encode(stationName, "UTF-8")}"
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
