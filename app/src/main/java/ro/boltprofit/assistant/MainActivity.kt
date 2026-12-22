package ro.boltprofit.assistant

import android.app.WallpaperManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Night = Color(0xFF101416)
private val SurfaceGlass = Color(0xFF20292B)
private val Mint = Color(0xFFB5F2D2)
private val Ink = Color(0xFFE9F1EE)
private val Subtle = Color(0xFFB1BFBA)
private const val PREFS = "ridepulse_launcher"
private const val KEY_PINNED = "pinned_packages"
private const val KEY_COLUMNS = "grid_columns"
private const val KEY_WIDGETS = "widget_ids"

class MainActivity : ComponentActivity() {
    private val host by lazy { AppWidgetHost(this, 2048) }
    private val widgetIds = mutableStateListOf<Int>()
    private var pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    private val configureWidget = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK && pendingWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            saveWidgetId(pendingWidgetId)
        } else if (pendingWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            host.deleteAppWidgetId(pendingWidgetId)
        }
        pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    }

    private val pickWidget = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val id = result.data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (result.resultCode != RESULT_OK || id == AppWidgetManager.INVALID_APPWIDGET_ID) return@registerForActivityResult
        val info = AppWidgetManager.getInstance(this).getAppWidgetInfo(id)
        if (info?.configure != null) {
            pendingWidgetId = id
            configureWidget.launch(Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).setComponent(info.configure)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        } else saveWidgetId(id)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        widgetIds.clear()
        widgetIds.addAll(prefs.getString(KEY_WIDGETS, "").orEmpty().split(",").mapNotNull { it.toIntOrNull() })
        setContent {
            RidePulseLauncher(
                widgetHost = host,
                widgetIds = widgetIds,
                onAddWidget = {
                    val id = host.allocateAppWidgetId()
                    pickWidget.launch(Intent(AppWidgetManager.ACTION_APPWIDGET_PICK)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                },
                onRemoveWidget = { id -> host.deleteAppWidgetId(id); widgetIds.remove(id); persistWidgets() }
            )
        }
    }

    override fun onStart() { super.onStart(); runCatching { host.startListening() } }
    override fun onStop() { runCatching { host.stopListening() }; super.onStop() }

    private fun saveWidgetId(id: Int) {
        if (id !in widgetIds) widgetIds.add(id)
        persistWidgets()
    }
    private fun persistWidgets() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_WIDGETS, widgetIds.joinToString(",")).apply()
    }
}

private data class LauncherApp(val label: String, val packageName: String, val icon: Drawable)

@Composable
private fun RidePulseLauncher(
    widgetHost: AppWidgetHost,
    widgetIds: List<Int>,
    onAddWidget: () -> Unit,
    onRemoveWidget: (Int) -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    val apps = remember { loadLauncherApps(context) }
    var pinned by remember { mutableStateOf(prefs.getString(KEY_PINNED, null)?.split("|")?.filter { it.isNotBlank() } ?: defaultPinned(apps)) }
    var columns by remember { mutableIntStateOf(prefs.getInt(KEY_COLUMNS, 4).coerceIn(3, 6)) }
    var drawerOpen by remember { mutableStateOf(false) }
    var editMode by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var selectedApp by remember { mutableStateOf<LauncherApp?>(null) }
    var clock by remember { mutableStateOf(Date()) }
    var phase by remember { mutableStateOf("Pregătit pentru curse") }
    val filtered = remember(apps, query) { apps.filter { it.label.contains(query, true) }.sortedBy { it.label.lowercase() } }
    val pinnedApps = remember(apps, pinned) { pinned.mapNotNull { pkg -> apps.find { it.packageName == pkg } } }

    fun persistPinned(value: List<String>) {
        pinned = value.distinct()
        prefs.edit().putString(KEY_PINNED, pinned.joinToString("|")).apply()
    }

    val wallpaperPicker = androidx.activity.compose.rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) runCatching {
            context.contentResolver.openInputStream(uri)?.use { WallpaperManager.getInstance(context).setStream(it) }
        }.onFailure { android.widget.Toast.makeText(context, "Nu am putut seta imaginea ca wallpaper.", android.widget.Toast.LENGTH_LONG).show() }
    }

    LaunchedEffect(Unit) { while (true) { clock = Date(); delay(1000) } }

    MaterialTheme(colorScheme = darkColorScheme(primary = Mint, onPrimary = Color(0xFF073923), background = Night, surface = SurfaceGlass, onSurface = Ink)) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF263B3C), Color(0xFF11191B), Color(0xFF090E10))))) {
            if (!drawerOpen) {
                Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 18.dp)) {
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text(SimpleDateFormat("EEEE, d MMMM", Locale("ro", "RO")).format(clock).replaceFirstChar { it.uppercase() }, color = Subtle, fontSize = 14.sp)
                            Text(SimpleDateFormat("HH:mm", Locale.getDefault()).format(clock), color = Ink, fontSize = 54.sp, fontWeight = FontWeight.Light, letterSpacing = (-2).sp)
                        }
                        Row {
                            IconButton(onClick = { editMode = !editMode }) { Icon(Icons.Default.Edit, "Editează ecranul", tint = if (editMode) Mint else Subtle) }
                            IconButton(onClick = { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }) { Icon(Icons.Default.Settings, "Setări Android", tint = Subtle) }
                        }
                    }
                    Surface(color = Color(0xAA202E30), shape = RoundedCornerShape(26.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.DirectionsCar, null, tint = Mint)
                                Spacer(Modifier.width(8.dp))
                                Text("RIDEPULSE", color = Mint, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, fontSize = 12.sp)
                                Spacer(Modifier.weight(1f))
                                Text("LIVE", color = Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(phase, color = Ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                            Text("Acces rapid la aplicațiile de ridesharing", color = Subtle, fontSize = 12.sp)
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RideAppButton("Uber", "com.ubercab.driver", context, Modifier.weight(1f))
                                RideAppButton("Bolt", "ee.mtakso.driver", context, Modifier.weight(1f))
                                RideAppButton("Waze", "com.waze", context, Modifier.weight(1f))
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(onClick = { phase = "Comutarea între aplicații este asistată; verifică starea curselor înainte de a intra Offline." }, modifier = Modifier.fillMaxWidth()) {
                                Text("Comutare asistată", fontSize = 12.sp)
                            }
                        }
                    }

                    if (editMode) {
                        Spacer(Modifier.height(10.dp))
                        Surface(color = Color(0xFF263B3C), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp)) {
                                Text("Mod editare ecran principal", color = Mint, fontWeight = FontWeight.Bold)
                                Text("Adaugă aplicații din sertar, mută-le cu săgețile sau elimină-le. Setările se salvează automat.", color = Subtle, fontSize = 11.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TextButton(onClick = { drawerOpen = true }) { Icon(Icons.Default.Add, null); Text("Adaugă aplicații") }
                                    TextButton(onClick = onAddWidget) { Icon(Icons.Default.Widgets, null); Text("Widget") }
                                    TextButton(onClick = { wallpaperPicker.launch("image/*") }) { Icon(Icons.Default.Wallpaper, null); Text("Wallpaper") }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Coloane", color = Ink)
                                    Spacer(Modifier.weight(1f))
                                    IconButton(onClick = { columns = (columns - 1).coerceAtLeast(3); prefs.edit().putInt(KEY_COLUMNS, columns).apply() }) { Icon(Icons.Default.Remove, null, tint = Ink) }
                                    Text("$columns", color = Mint, fontWeight = FontWeight.Bold)
                                    IconButton(onClick = { columns = (columns + 1).coerceAtMost(6); prefs.edit().putInt(KEY_COLUMNS, columns).apply() }) { Icon(Icons.Default.Add, null, tint = Ink) }
                                }
                            }
                        }
                    }

                    if (widgetIds.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        widgetIds.forEach { id ->
                            val info = AppWidgetManager.getInstance(context).getAppWidgetInfo(id)
                            if (info != null) {
                                Box(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                                    AndroidView(factory = { ctx -> widgetHost.createView(ctx, id, info).apply { setAppWidget(id, info) } }, modifier = Modifier.fillMaxWidth().wrapContentHeight())
                                    if (editMode) {
                                        IconButton(onClick = { onRemoveWidget(id) }, modifier = Modifier.align(Alignment.TopEnd).background(SurfaceGlass, CircleShape)) {
                                            Icon(Icons.Default.Remove, "Elimină widget", tint = Mint)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Ecran principal", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        if (editMode) Text("Ține apăsat pe o pictogramă", color = Mint, fontSize = 10.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    LazyVerticalGrid(columns = GridCells.Fixed(columns), modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(pinnedApps, key = { it.packageName }) { app ->
                            HomeAppIcon(app, editMode, onClick = { launchPackage(context, app.packageName) }, onLongClick = { selectedApp = app })
                        }
                    }
                    Surface(color = Color(0xCC293537), shape = RoundedCornerShape(30.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                        Row(Modifier.padding(horizontal = 8.dp, vertical = 5.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                            DockButton("Telefon", Icons.Default.Phone) { launchPackage(context, "com.google.android.dialer") }
                            DockButton("Hărți", Icons.Default.Map) { launchPackage(context, "com.google.android.apps.maps") }
                            DockButton("Aplicații", Icons.Default.Apps) { drawerOpen = true }
                            DockButton("Widgeturi", Icons.Default.Widgets) { editMode = true; onAddWidget() }
                        }
                    }
                }
            } else {
                Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { drawerOpen = false; query = "" }) { Icon(Icons.Default.ArrowBack, "Înapoi", tint = Ink) }
                        Text("Toate aplicațiile", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Surface(color = SurfaceGlass, shape = RoundedCornerShape(30.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.CalendarMonth, null, tint = Subtle)
                            Spacer(Modifier.width(10.dp))
                            BasicTextField(value = query, onValueChange = { query = it }, singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(color = Ink, fontSize = 16.sp),
                                decorationBox = { inner -> if (query.isEmpty()) Text("Caută aplicații", color = Subtle); inner() }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    LazyVerticalGrid(columns = GridCells.Fixed(columns), verticalArrangement = Arrangement.spacedBy(16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(filtered, key = { it.packageName }) { app ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                HomeAppIcon(app, false, onClick = {
                                    if (editMode && app.packageName !in pinned) persistPinned(pinned + app.packageName)
                                    else launchPackage(context, app.packageName)
                                }, onLongClick = { selectedApp = app })
                                if (editMode && app.packageName !in pinned) {
                                    TextButton(onClick = { persistPinned(pinned + app.packageName) }) { Icon(Icons.Default.Add, null); Text("Adaugă", fontSize = 10.sp) }
                                }
                            }
                        }
                    }
                }
            }
        }

        selectedApp?.let { app ->
            AlertDialog(
                onDismissRequest = { selectedApp = null },
                title = { Text(app.label) },
                text = { Text("Gestionează pictograma de pe ecranul principal.") },
                confirmButton = {
                    TextButton(onClick = {
                        val index = pinned.indexOf(app.packageName)
                        if (index > 0) persistPinned(pinned.toMutableList().also { val item = it.removeAt(index); it.add(index - 1, item) })
                        selectedApp = null
                    }) { Icon(Icons.Default.ArrowBack, null); Text("Mută stânga") }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = {
                            val index = pinned.indexOf(app.packageName)
                            if (index >= 0 && index < pinned.lastIndex) persistPinned(pinned.toMutableList().also { val item = it.removeAt(index); it.add(index + 1, item) })
                            selectedApp = null
                        }) { Icon(Icons.Default.ArrowForward, null); Text("Dreapta") }
                        TextButton(onClick = { persistPinned(pinned.filterNot { it == app.packageName }); selectedApp = null }) { Icon(Icons.Default.Remove, null); Text("Elimină") }
                    }
                }
            )
        }
    }
}

@Composable
private fun RideAppButton(name: String, pkg: String, context: Context, modifier: Modifier = Modifier) {
    Button(onClick = {
        if (!launchPackage(context, pkg)) android.widget.Toast.makeText(context, "$name nu este instalată.", android.widget.Toast.LENGTH_SHORT).show()
    }, modifier = modifier, colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color(0xFF092C20)), contentPadding = PaddingValues(vertical = 11.dp)) {
        Text(name, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeAppIcon(app: LauncherApp, editMode: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Image(bitmap = drawableBitmap(app.icon), contentDescription = app.label, modifier = Modifier.size(50.dp))
        Spacer(Modifier.height(5.dp))
        Text(app.label, color = Ink, fontSize = 11.sp, maxLines = 1, textAlign = TextAlign.Center)
        if (editMode) Text("⋮", color = Mint, fontSize = 12.sp)
    }
}

@Composable
private fun DockButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, tint = Mint)
            Text(label, color = Ink, fontSize = 9.sp)
        }
    }
}

private fun drawableBitmap(drawable: Drawable): androidx.compose.ui.graphics.ImageBitmap {
    val bitmap = if (drawable is BitmapDrawable && drawable.bitmap != null) drawable.bitmap else {
        val width = drawable.intrinsicWidth.coerceAtLeast(1)
        val height = drawable.intrinsicHeight.coerceAtLeast(1)
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            val canvas = Canvas(it)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
        }
    }
    return bitmap.asImageBitmap()
}

private fun loadLauncherApps(context: Context): List<LauncherApp> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val resolved = if (Build.VERSION.SDK_INT >= 33) pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        else @Suppress("DEPRECATION") pm.queryIntentActivities(intent, 0)
    return resolved.mapNotNull { info ->
        val activity = info.activityInfo ?: return@mapNotNull null
        LauncherApp(info.loadLabel(pm).toString(), activity.packageName, info.loadIcon(pm))
    }.distinctBy { it.packageName }
}

private fun defaultPinned(apps: List<LauncherApp>): List<String> {
    val preferred = listOf("com.ubercab.driver", "ee.mtakso.driver", "com.waze", "com.google.android.apps.maps")
    return preferred.filter { pkg -> apps.any { it.packageName == pkg } }
}

private fun launchPackage(context: Context, packageName: String): Boolean {
    val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
    return true
}
