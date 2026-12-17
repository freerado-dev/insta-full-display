package sk.fold.fulldisplay

import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AppItem(val pkg: String, val label: String, val icon: ImageBitmap?)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFE1306C))) {
                Surface(Modifier.fillMaxSize(), color = Color(0xFF101014)) { Screen() }
            }
        }
    }

    fun serviceEnabled(): Boolean {
        val me = ComponentName(this, ZoomService::class.java).flattenToString()
        val list = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        return list.split(':').any { it.equals(me, ignoreCase = true) }
    }

    fun loadApps(): List<AppItem> {
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val size = (40 * resources.displayMetrics.density).toInt()
        return pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo }
            .filter { it.packageName != packageName }
            .distinctBy { it.packageName }
            .map { ai ->
                val icon = runCatching {
                    val d = ai.loadIcon(pm)
                    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                    d.setBounds(0, 0, size, size); d.draw(Canvas(bmp))
                    bmp.asImageBitmap()
                }.getOrNull()
                AppItem(ai.packageName, ai.loadLabel(pm).toString(), icon)
            }
            .sortedBy { it.label.lowercase() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Screen() {
    val act = androidx.compose.ui.platform.LocalContext.current as MainActivity
    val prefs = remember { Prefs.get(act) }

    var enabled by remember { mutableStateOf(act.serviceEnabled()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) enabled = act.serviceEnabled()
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    var auto by remember { mutableStateOf(prefs.getBoolean(Prefs.AUTO, true)) }
    var selected by remember { mutableStateOf(Prefs.apps(prefs)) }
    var forPkg by remember { mutableStateOf(Prefs.apps(prefs).let { s ->
        if ("com.instagram.android" in s) "com.instagram.android" else s.firstOrNull() ?: "" }) }
    var inner by remember(forPkg) { mutableFloatStateOf(Prefs.scale(prefs, forPkg, true)) }
    var cover by remember(forPkg) { mutableFloatStateOf(Prefs.scale(prefs, forPkg, false)) }
    var posY by remember(forPkg) { mutableFloatStateOf(Prefs.posY(prefs, forPkg)) }
    var apps by remember { mutableStateOf<List<AppItem>?>(null) }
    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { act.loadApps() } }

    LazyColumn(
        Modifier.fillMaxSize().widthIn(max = 720.dp).statusBarsPadding().navigationBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Insta Full Display", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text("Zväčší videá bez čiernych pruhov po stranách", color = Color(0xFFAAAAAA))
        }
        item {
            Card(title = if (enabled) "✅ Služba je zapnutá" else "⚠️ Služba je vypnutá") {
                Text(
                    if (enabled) "Otvor vybranú apku – objaví sa plávajúce tlačidlo. Ťuk = zoom zap/vyp, potiahnutie = presun, podržanie = nastavenia."
                    else "Zapni „Insta Full Display“ v Nastavenia → Prístupnosť → Nainštalované aplikácie.",
                    color = Color(0xFFCCCCCC), fontSize = 14.sp
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { act.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
                        Text("Prístupnosť")
                    }
                    OutlinedButton(onClick = {
                        act.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + act.packageName)))
                    }) { Text("Batéria → Neobmedzené") }
                }
            }
        }
        item {
            Card(title = "Zoom") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Zapnúť zoom hneď pri otvorení apky", Modifier.weight(1f), color = Color.White)
                    Switch(auto, { auto = it; prefs.edit().putBoolean(Prefs.AUTO, it).apply() })
                }
                Spacer(Modifier.height(6.dp))
                Text("Nastavenie pre aplikáciu:", color = Color(0xFFAAAAAA), fontSize = 13.sp)
                val labels = apps?.associate { it.pkg to it.label } ?: emptyMap()
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    selected.sortedBy { labels[it] ?: it }.forEach { pkg ->
                        FilterChip(selected = pkg == forPkg, onClick = { forPkg = pkg },
                            label = { Text(labels[pkg] ?: pkg.substringAfterLast('.')) })
                    }
                }
                if (forPkg.isNotEmpty()) {
                    ZoomSlider("Vnútorný displej", inner, 1f..2.2f) {
                        inner = it; Prefs.setScale(prefs, forPkg, true, it)
                    }
                    ZoomSlider("Vonkajší displej", cover, 1f..2.2f) {
                        cover = it; Prefs.setScale(prefs, forPkg, false, it)
                    }
                    Text("Výška stredu zoomu: ${(posY * 100).toInt()} % (menej = vyššie)", color = Color.White, fontSize = 14.sp)
                    Slider(posY, { posY = it; Prefs.setPosY(prefs, forPkg, it) }, valueRange = 0.3f..0.7f)
                }
            }
        }
        item { Text("Aplikácie", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Color.White) }
        val list = apps
        if (list == null) {
            item { Text("Načítavam…", color = Color(0xFFAAAAAA)) }
        } else {
            val sorted = list.sortedByDescending { it.pkg in selected }
            items(sorted, key = { it.pkg }) { app ->
                val on = app.pkg in selected
                Row(
                    Modifier.fillMaxWidth()
                        .background(Color(0x22FFFFFF), RoundedCornerShape(12.dp))
                        .clickable {
                            Prefs.setApp(prefs, app.pkg, !on); selected = Prefs.apps(prefs)
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    app.icon?.let { Image(it, null, Modifier.size(36.dp)) }
                    Spacer(Modifier.width(12.dp))
                    Text(app.label, Modifier.weight(1f), color = Color.White)
                    Switch(on, { Prefs.setApp(prefs, app.pkg, it); selected = Prefs.apps(prefs) })
                }
            }
        }
    }
}

@Composable
private fun Card(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .background(Color(0x26FFFFFF), RoundedCornerShape(16.dp))
            .padding(14.dp)
    ) {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = Color.White)
        Spacer(Modifier.height(6.dp))
        content()
    }
}

@Composable
private fun ZoomSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    fun set(v: Float) = onChange((Math.round(v * 100) / 100f).coerceIn(range.start, range.endInclusive))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$label: ${"%.2f".format(value)}×", Modifier.weight(1f), color = Color.White, fontSize = 14.sp)
        OutlinedButton(onClick = { set(value - 0.01f) }, contentPadding = PaddingValues(0.dp),
            modifier = Modifier.size(44.dp)) { Text("−", fontSize = 20.sp) }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = { set(value + 0.01f) }, contentPadding = PaddingValues(0.dp),
            modifier = Modifier.size(44.dp)) { Text("+", fontSize = 20.sp) }
    }
    Slider(value, { set(it) }, valueRange = range)
}
