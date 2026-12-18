package app.nimbus

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlin.coroutines.resume
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

private val Bg = Color(0xFF0E1420)
private val CardBg = Color(0xFF182131)
private val Muted = Color(0xFF8A96A8)
private val Accent = Color(0xFF4FA3F7)
private const val REFRESH_MS = 10 * 60 * 1000L

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        val layoutInfo = WindowInfoTracker.getOrCreate(this).windowLayoutInfo(this)
        setContent {
            val fold by remember { layoutInfo }.collectAsState(null)
            MaterialTheme(colorScheme = darkColorScheme(background = Bg, surface = CardBg, primary = Accent)) {
                App(fold?.displayFeatures?.filterIsInstance<FoldingFeature>()?.firstOrNull())
            }
        }
    }
}

internal fun Context.savedPlace(): Place? = getSharedPreferences("nimbus", 0).run {
    val name = getString("name", null) ?: return null
    Place(name, getFloat("lat", 0f).toDouble(), getFloat("lon", 0f).toDouble())
}

private fun Context.savePlace(p: Place) = getSharedPreferences("nimbus", 0).edit()
    .putString("name", p.name).putFloat("lat", p.lat.toFloat()).putFloat("lon", p.lon.toFloat()).apply()

private fun Context.savedPlaces(): List<Place> = getSharedPreferences("nimbus", 0).getString("places", null)
    ?.let { json -> org.json.JSONArray(json).let { a -> List(a.length()) { a.getJSONObject(it) } } }
    ?.map { Place(it.getString("name"), it.getDouble("lat"), it.getDouble("lon")) }
    ?: listOfNotNull(savedPlace()?.takeIf { it.name != "Current location" }) // first run after update: keep the old single place

private fun Context.savePlaces(list: List<Place>) = getSharedPreferences("nimbus", 0).edit().putString("places",
    org.json.JSONArray(list.map { org.json.JSONObject().put("name", it.name).put("lat", it.lat).put("lon", it.lon) }).toString()).apply()

@SuppressLint("MissingPermission") // only called after the permission is granted
private suspend fun Context.findLocation(): Place? {
    val lm = getSystemService(LocationManager::class.java)
    val enabled = lm.getProviders(true)
    val lastKnown = enabled.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
    val loc = lastKnown?.takeIf { System.currentTimeMillis() - it.time < 10 * 60_000 }
        // no recent fix: ask for a fresh one, network first (fast indoors), then GPS
        ?: listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).filter { it in enabled }
            .firstNotNullOfOrNull { provider -> fresh(lm, provider) }
        ?: lastKnown // stale beats nothing
    return loc?.let { Place(getString(R.string.current_location), it.latitude, it.longitude) }
}

@SuppressLint("MissingPermission")
private suspend fun Context.fresh(lm: LocationManager, provider: String): android.location.Location? =
    withTimeoutOrNull(15_000) {
        suspendCancellableCoroutine { cont ->
            val signal = android.os.CancellationSignal()
            cont.invokeOnCancellation { signal.cancel() }
            try {
                LocationManagerCompat.getCurrentLocation(lm, provider, signal, ContextCompat.getMainExecutor(this@fresh)) { cont.resume(it) }
            } catch (e: SecurityException) { cont.resume(null) } // e.g. GPS with coarse-only permission on old Android
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(fold: FoldingFeature?) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var place by remember { mutableStateOf(ctx.savedPlace()) }
    var forecast by remember { mutableStateOf<Forecast?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) } // the saved places list
    var places by remember { mutableStateOf(ctx.savedPlaces()) }
    var metric by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(Metric.Temp) } // shared by every timeline

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) { searching = true; return@rememberLauncherForActivityResult }
        scope.launch {
            locating = true
            val here = ctx.findLocation()
            locating = false
            if (here != null) place = here else searching = true
        }
    }
    LaunchedEffect(Unit) { if (place == null) permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }

    var refreshing by remember { mutableStateOf(false) }
    var loadedAt by remember { mutableLongStateOf(0L) } // time of the last load attempt
    fun load() {
        val p = place ?: return
        error = null
        refreshing = forecast != null // first load shows its own spinner instead
        loadedAt = System.currentTimeMillis()
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { fetchForecast(p) } }
                .onSuccess { if (p == place) forecast = it } // drop answers for a place we already left
                .onFailure { if (p == place) error = ctx.getString(R.string.load_error) }
            refreshing = false
        }
    }
    // load on place change, then every 10 min while on screen, and on return if the data is stale
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(place) {
        forecast = null; loadedAt = 0L
        if (place == null) return@LaunchedEffect // load() would return at once and this loop would spin forever
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val wait = loadedAt + REFRESH_MS - System.currentTimeMillis()
                if (wait <= 0) load() else delay(wait)
            }
        }
    }

    val header: LazyListScope.() -> Unit = {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (locating) stringResource(R.string.locating) else place?.name ?: stringResource(R.string.choose_location), Modifier.weight(1f).clickable { choosing = true },
                    fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                TextButton(onClick = { choosing = true }) { Text(stringResource(R.string.places)) }
                TextButton(onClick = { permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }) { Text(stringResource(R.string.locate)) }
            }
        }
        if (error != null) item {
            Column { Text(error!!, color = Muted); TextButton(onClick = ::load) { Text(stringResource(R.string.retry)) } }
        }
        if (forecast == null && error == null && place != null) item {
            Box(Modifier.fillMaxWidth().padding(48.dp), Alignment.Center) { CircularProgressIndicator() }
        }
    }
    val f = forecast
    val current: LazyListScope.() -> Unit = { if (f != null) item { Current(f) } }
    val precip: LazyListScope.() -> Unit = { if (f != null) item { Card(stringResource(R.string.next_2_hours)) { PrecipChart(f.precip15); RainAlertSwitch() } } }
    val now: LazyListScope.() -> Unit = { current(); precip() }
    val later: LazyListScope.() -> Unit = {
        if (f != null) {
            item { Card(stringResource(R.string.next_24_hours)) { MetricChips(metric) { metric = it }; Timeline(f.hours, metric) } }
            item { Card(stringResource(R.string.this_week)) { Week(f.days, f.allHours, metric) { metric = it } } }
            item { Text(stringResource(R.string.data_credit, f.source), color = Muted, fontSize = 11.sp) }
        }
    }

    val density = LocalDensity.current
    val halfOpen = fold?.state == FoldingFeature.State.HALF_OPENED
    val bars = WindowInsets.systemBars
    val pull = rememberPullToRefreshState()
    PullToRefreshBox(refreshing, ::load, Modifier.fillMaxSize().background(Bg), state = pull, indicator = {
        PullToRefreshDefaults.Indicator(state = pull, isRefreshing = refreshing,
            modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars))
    }) {
        when {
            // tabletop: hinge across the screen, top half shows now, bottom half the details
            halfOpen && fold!!.orientation == FoldingFeature.Orientation.HORIZONTAL -> Column {
                val b = fold.bounds
                Pane(Modifier.height(with(density) { b.top.toDp() }), bars.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)) { header(); current() }
                Spacer(Modifier.height(with(density) { b.height().toDp() }))
                Pane(Modifier.weight(1f), bars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)) { precip(); later() }
            }
            // book posture, unfolded flat or any wide window: two panes, split at the hinge when there is one
            (fold != null && fold.orientation == FoldingFeature.Orientation.VERTICAL) || LocalConfiguration.current.screenWidthDp >= 600 -> Row {
                // only a vertical hinge can split left from right; a flat horizontal one is ignored here
                val hinge = fold?.takeIf { it.isSeparating && it.orientation == FoldingFeature.Orientation.VERTICAL }?.bounds
                val left = if (hinge != null) Modifier.width(with(density) { hinge.left.toDp() }) else Modifier.weight(1f)
                Pane(left, bars.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)) { header(); now() }
                Spacer(Modifier.width(if (hinge != null) with(density) { hinge.width().toDp() } else 0.dp))
                Pane(Modifier.weight(1f), bars.only(WindowInsetsSides.Vertical + WindowInsetsSides.End), later)
            }
            else -> Pane(Modifier.fillMaxSize(), bars) { header(); now(); later() }
        }
        // scrim keeps the status bar readable over scrolled content
        Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(Bg.copy(alpha = .9f)))
    }

    if (choosing) PlacesDialog(places, place,
        onDismiss = { choosing = false },
        onPick = { ctx.savePlace(it); place = it; choosing = false },
        onRemove = { places = places - it; ctx.savePlaces(places) },
        onAdd = { choosing = false; searching = true })
    if (searching) SearchDialog(onDismiss = { searching = false }) {
        if (it !in places) { places = places + it; ctx.savePlaces(places) }
        ctx.savePlace(it); place = it; searching = false
    }
}

/** Resource-backed formatter for the text builders in Weather.kt. */
@Composable
private fun fmt(): Fmt {
    val res = androidx.compose.ui.platform.LocalContext.current.resources
    return { id, args -> res.getString(id, *args) }
}

@Composable
private fun RainAlertSwitch() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var on by remember { mutableStateOf(ctx.rainAlertsOn()) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { ctx.setRainAlerts(true); on = true }
    }
    fun set(v: Boolean) {
        if (v && android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
            != android.content.pm.PackageManager.PERMISSION_GRANTED) { ask.launch(Manifest.permission.POST_NOTIFICATIONS); return }
        ctx.setRainAlerts(v); on = v
    }
    Row(Modifier.fillMaxWidth().padding(top = 12.dp).clickable { set(!on) }, verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.rain_alerts), color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(checked = on, onCheckedChange = ::set)
    }
}

@Composable
private fun Pane(modifier: Modifier, insets: WindowInsets, content: LazyListScope.() -> Unit) = LazyColumn(
    modifier.fillMaxHeight(),
    // insets as content padding so cards scroll behind the transparent system bars
    contentPadding = insets.add(WindowInsets(16.dp, 32.dp, 16.dp, 16.dp)).asPaddingValues(),
    verticalArrangement = Arrangement.spacedBy(16.dp),
    content = content,
)

@Composable
private fun Card(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(CardBg, RoundedCornerShape(20.dp)).padding(16.dp)) {
        Text(title.uppercase(), color = Muted, fontSize = 12.sp, letterSpacing = 1.sp)
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@Composable
private fun Current(f: Forecast) {
    val s = sky(f.code)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(18.dp).background(Color(s.color), RoundedCornerShape(50)))
            Spacer(Modifier.width(10.dp))
            Text(stringResource(s.label), color = Color.White, fontSize = 20.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${f.temp.roundToInt()}°", color = Color.White, fontSize = 96.sp, fontWeight = FontWeight.Thin)
            Spacer(Modifier.width(16.dp))
            WeatherIcon(s, Modifier.size(96.dp), night = !f.isDay)
        }
        Text(precipSummary(f.precip15, fmt()), color = Color.White, fontSize = 16.sp)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.extras, f.uv.roundToInt(), f.dew.roundToInt(), f.pressure.roundToInt(),
            "%.1f".format(f.visibility / 1000), f.clouds), color = Muted, fontSize = 13.sp)
        Text(stringResource(R.string.feels_wind_humidity, f.feels.roundToInt(), f.wind.roundToInt(), f.humidity),
            color = Muted, fontSize = 13.sp)
    }
}

@Composable
private fun PrecipChart(p: List<Double>) {
    Text(precipSummary(p, fmt()), color = Color.White, fontSize = 15.sp)
    Spacer(Modifier.height(12.dp))
    val max = maxOf(p.maxOrNull() ?: 0.0, 1.0) // 1 mm per 15 min (4 mm/h, heavy) fills the chart
    Canvas(Modifier.fillMaxWidth().height(90.dp)) {
        val slot = size.width / p.size.coerceAtLeast(1)
        for (y in listOf(0.33f, 0.66f)) drawLine(Muted.copy(alpha = .25f), Offset(0f, size.height * y), Offset(size.width, size.height * y))
        p.forEachIndexed { i, v ->
            val h = (v / max).toFloat() * size.height
            if (h > 0f) drawRoundRect(Accent, Offset(i * slot + slot * .15f, size.height - h),
                Size(slot * .7f, h), CornerRadius(6f, 6f))
        }
        drawLine(Muted, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 2f)
    }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        listOf(stringResource(R.string.now), "30m", "60m", "90m", "2h").forEach { Text(it, color = Muted, fontSize = 11.sp) }
    }
}

@Composable
private fun MetricChips(selected: Metric, onSelect: (Metric) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
        items(Metric.entries) { m ->
            FilterChip(selected = m == selected, onClick = { onSelect(m) }, label = { Text(stringResource(m.label), fontSize = 12.sp) })
        }
    }
}

@Composable
private fun Timeline(hours: List<Hour>, metric: Metric, startsNow: Boolean = true) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        items(hours) { h ->
            val t = LocalDateTime.parse(h.time)
            Column(Modifier.width(52.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(10.dp).background(Color(sky(h.code).color), RoundedCornerShape(3.dp)))
                Spacer(Modifier.height(8.dp))
                Text(if (startsNow && h == hours.first()) stringResource(R.string.now) else "%02d".format(t.hour), color = Muted, fontSize = 12.sp)
                Text(metric.value(h), color = Color.White, fontSize = 16.sp, maxLines = 1)
                // rain chance stays visible under every other metric
                Text(if (metric != Metric.Precip && h.pop >= 10) "${h.pop}%" else " ", color = Accent, fontSize = 11.sp)
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    // legend of the conditions that actually appear today
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        hours.map { sky(it.code) }.distinct().forEach { s ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(Color(s.color), RoundedCornerShape(50)))
                Text(" " + stringResource(s.label), color = Muted, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun Week(days: List<Day>, allHours: List<Hour>, metric: Metric, onMetric: (Metric) -> Unit) {
    var open by remember { mutableStateOf<String?>(null) } // date of the expanded day
    val lo = days.minOf { it.min }
    val span = (days.maxOf { it.max } - lo).coerceAtLeast(1.0)
    days.forEachIndexed { i, d ->
        val name = if (i == 0) stringResource(R.string.today) else LocalDate.parse(d.date).dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
        Row(Modifier.fillMaxWidth().clickable { open = if (open == d.date) null else d.date }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.width(56.dp), color = Color.White)
            Box(Modifier.size(10.dp).background(Color(sky(d.code).color), RoundedCornerShape(50)))
            Text(if (d.pop >= 10) "${d.pop}%" else "", Modifier.width(44.dp).padding(start = 6.dp), color = Accent, fontSize = 12.sp)
            Text("${d.min.roundToInt()}°", Modifier.width(36.dp), color = Muted)
            Canvas(Modifier.weight(1f).height(6.dp)) {
                drawRoundRect(Muted.copy(alpha = .2f), cornerRadius = CornerRadius(6f))
                val x0 = ((d.min - lo) / span).toFloat() * size.width
                val x1 = ((d.max - lo) / span).toFloat() * size.width
                drawRoundRect(Color(0xFFF2B33D), Offset(x0, 0f), Size((x1 - x0).coerceAtLeast(size.height), size.height), CornerRadius(6f))
            }
            Text("${d.max.roundToInt()}°", Modifier.width(40.dp).padding(start = 8.dp), color = Color.White)
        }
        if (open == d.date) DayDetail(d, allHours.filter { it.time.startsWith(d.date) }, metric, onMetric)
    }
}

@Composable
private fun DayDetail(d: Day, hours: List<Hour>, metric: Metric, onMetric: (Metric) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp).background(Bg, RoundedCornerShape(14.dp)).padding(12.dp)) {
        Text(daySummary(hours, fmt()), color = Color.White, fontSize = 14.sp)
        Text(stringResource(R.string.sunrise_sunset, d.sunrise.substring(11), d.sunset.substring(11)), color = Muted, fontSize = 12.sp,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
        MetricChips(metric, onMetric)
        Timeline(hours, metric, startsNow = false)
    }
}

@Composable
private fun PlacesDialog(places: List<Place>, current: Place?, onDismiss: () -> Unit, onPick: (Place) -> Unit,
                         onRemove: (Place) -> Unit, onAdd: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onAdd) { Text(stringResource(R.string.add_place)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        title = { Text(stringResource(R.string.places)) },
        text = {
            Column {
                if (places.isEmpty()) Text(stringResource(R.string.no_places), color = Muted)
                places.forEach { p ->
                    Row(Modifier.fillMaxWidth().clickable { onPick(p) }, verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, Modifier.weight(1f).padding(vertical = 10.dp),
                            color = if (p == current) Accent else Color.Unspecified)
                        val remove = stringResource(R.string.remove)
                        TextButton(onClick = { onRemove(p) }, Modifier.semantics { contentDescription = remove }) { Text("✕", color = Muted) }
                    }
                }
            }
        },
    )
}

@Composable
private fun SearchDialog(onDismiss: () -> Unit, onPick: (Place) -> Unit) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    LaunchedEffect(query) {
        if (query.length < 2) { results = emptyList(); return@LaunchedEffect }
        kotlinx.coroutines.delay(300) // debounce typing
        results = runCatching { withContext(Dispatchers.IO) { searchPlaces(query) } }.getOrDefault(emptyList())
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
        title = { Text(stringResource(R.string.find_place)) },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text(stringResource(R.string.city_name)) })
                results.forEach { p ->
                    Text(p.name, Modifier.fillMaxWidth().clickable { onPick(p) }.padding(vertical = 10.dp))
                }
            }
        },
    )
}
