package ro.boltprofit.assistant

import android.app.WallpaperManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.ImageView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.*
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.*
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

private const val PREFS = "ridepulse_launcher"
private const val KEY_PAGES = "home_pages"
private const val KEY_DOCK = "dock_packages"
private const val KEY_COLUMNS = "grid_columns"
private const val KEY_ICON_SIZE = "icon_size"
private const val KEY_SHOW_LABELS = "show_labels"
private const val KEY_WIDGETS = "widget_ids"
private const val KEY_WIDGET_HEIGHTS = "widget_heights"
private val PixelText = Color(0xFFF4F1F8)
private val PixelMuted = Color(0xFFD0CAD8)
private val PixelAccent = Color(0xFFD0BCFF)
private val PixelPanel = Color(0xE62B2932)

class MainActivity : ComponentActivity() {
    private val appWidgetHost by lazy { AppWidgetHost(this, 2048) }
    private val widgetIds = mutableStateListOf<Int>()
    private var pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    private val widgetPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val id = result.data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (result.resultCode == RESULT_OK && id != AppWidgetManager.INVALID_APPWIDGET_ID) {
            val info = AppWidgetManager.getInstance(this).getAppWidgetInfo(id)
            if (info?.configure != null) {
                pendingWidgetId = id
                startActivityForResult(Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                    .setComponent(info.configure).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id), 2049)
            } else addWidgetId(id)
        } else if (id != AppWidgetManager.INVALID_APPWIDGET_ID) appWidgetHost.deleteAppWidgetId(id)
    }

    @Deprecated("Handled for widget configuration activities")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 2049) {
            if (resultCode == RESULT_OK && pendingWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) addWidgetId(pendingWidgetId)
            else if (pendingWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) appWidgetHost.deleteAppWidgetId(pendingWidgetId)
            pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        widgetIds.addAll(getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_WIDGETS, "").orEmpty()
            .split(",").mapNotNull { it.toIntOrNull() })
        setContent {
            PixelLauncher(
                widgetHost = appWidgetHost,
                widgetIds = widgetIds,
                onAddWidget = {
                    val id = appWidgetHost.allocateAppWidgetId()
                    widgetPicker.launch(Intent(AppWidgetManager.ACTION_APPWIDGET_PICK)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                },
                onRemoveWidget = { id ->
                    appWidgetHost.deleteAppWidgetId(id)
                    widgetIds.remove(id)
                    persistWidgetIds()
                },
                onMoveWidget = { id, delta ->
                    val oldIndex = widgetIds.indexOf(id)
                    if (oldIndex >= 0) {
                        val newIndex = (oldIndex + delta).coerceIn(0, widgetIds.lastIndex)
                        if (newIndex != oldIndex) {
                            val item = widgetIds.removeAt(oldIndex)
                            widgetIds.add(newIndex, item)
                            persistWidgetIds()
                        }
                    }
                }
            )
        }
    }

    override fun onStart() { super.onStart(); runCatching { appWidgetHost.startListening() } }
    override fun onStop() { runCatching { appWidgetHost.stopListening() }; super.onStop() }

    private fun addWidgetId(id: Int) {
        if (id !in widgetIds) widgetIds.add(id)
        persistWidgetIds()
    }
    private fun persistWidgetIds() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_WIDGETS, widgetIds.joinToString(",")).apply()
    }
}

private data class LauncherApp(val label: String, val packageName: String, val icon: Drawable)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PixelLauncher(
    widgetHost: AppWidgetHost,
    widgetIds: List<Int>,
    onAddWidget: () -> Unit,
    onRemoveWidget: (Int) -> Unit,
    onMoveWidget: (Int, Int) -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    val apps = remember { loadApps(context) }
    val defaultPage = remember(apps) { defaultHomePage(apps) }
    var pages by remember {
        mutableStateOf(prefs.getString(KEY_PAGES, null)?.split("||")?.map { page -> page.split("|").filter(String::isNotBlank) }
            ?.filter { it.isNotEmpty() }?.ifEmpty { listOf(defaultPage) } ?: listOf(defaultPage))
    }
    var dock by remember {
        mutableStateOf(prefs.getString(KEY_DOCK, null)?.split("|")?.filter(String::isNotBlank)
            ?: listOf("com.google.android.dialer", "com.google.android.apps.messaging", "com.google.android.apps.maps", "com.google.android.chrome"))
    }
    var columns by remember { mutableIntStateOf(prefs.getInt(KEY_COLUMNS, 4).coerceIn(3, 6)) }
    var iconSizeDp by remember { mutableIntStateOf(prefs.getInt(KEY_ICON_SIZE, 52).coerceIn(40, 72)) }
    var showLabels by remember { mutableStateOf(prefs.getBoolean(KEY_SHOW_LABELS, true)) }
    var drawer by remember { mutableStateOf(false) }
    var editMode by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var clock by remember { mutableStateOf(Date()) }
    var selected by remember { mutableStateOf<LauncherApp?>(null) }
    var folderSource by remember { mutableStateOf<String?>(null) }
    var openedFolder by remember { mutableStateOf<String?>(null) }
    var selectedDockPackage by remember { mutableStateOf<String?>(null) }
    var widgetHeights by remember {
        mutableStateOf(prefs.getString(KEY_WIDGET_HEIGHTS, "").orEmpty().split(",").mapNotNull { item ->
            val parts = item.split(":")
            if (parts.size == 2) parts[0].toIntOrNull()?.let { id -> parts[1].toIntOrNull()?.let { height -> id to height } } else null
        }.toMap())
    }
    var wallpaperDialog by remember { mutableStateOf(false) }
    var applyToLockScreen by remember { mutableStateOf(false) }
    var wallpaperRefresh by remember { mutableIntStateOf(0) }
    val bounds = remember { mutableStateMapOf<String, Rect>() }
    val pager = rememberPagerState(pageCount = { pages.size })
    val appByPackage = remember(apps) { apps.associateBy { it.packageName } }
    val drawerApps = remember(apps, search) { apps.filter { it.label.contains(search, ignoreCase = true) }.sortedBy { it.label.lowercase() } }

    fun savePages(value: List<List<String>>) {
        pages = value.map { it.distinct() }.ifEmpty { listOf(emptyList()) }
        prefs.edit().putString(KEY_PAGES, pages.joinToString("||") { it.joinToString("|") }).apply()
    }
    fun saveDock(value: List<String>) {
        dock = value.distinct().take(5)
        prefs.edit().putString(KEY_DOCK, dock.joinToString("|")).apply()
    }
    fun addToHome(pkg: String) {
        if (pages.flatten().contains(pkg) || dock.contains(pkg)) return
        val updated = pages.toMutableList()
        val target = pager.currentPage.coerceIn(updated.indices)
        updated[target] = updated[target] + pkg
        savePages(updated)
    }
    fun moveApp(from: String, to: String, page: Int) {
        val updated = pages.map { it.toMutableList() }.toMutableList()
        if (page !in updated.indices) return
        val a = updated[page].indexOf(from)
        val b = updated[page].indexOf(to)
        if (a >= 0 && b >= 0 && a != b) {
            val item = updated[page].removeAt(a)
            updated[page].add(b, item)
            savePages(updated)
        }
    }

    val backupExporter = androidx.activity.compose.rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) runCatching {
            val json = JSONObject().apply {
                put("version", 1)
                put("pages", JSONArray().apply { pages.forEach { put(JSONArray(it)) } })
                put("dock", JSONArray(dock))
                put("columns", columns)
                put("iconSizeDp", iconSizeDp)
                put("showLabels", showLabels)
            }
            context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(json.toString(2)) }
        }.onFailure { android.widget.Toast.makeText(context, "Exportul nu a reușit.", android.widget.Toast.LENGTH_LONG).show() }
    }
    val backupImporter = androidx.activity.compose.rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) runCatching {
            val json = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("Fișier gol")
            val root = JSONObject(json)
            val importedPages = root.getJSONArray("pages")
            val restoredPages = (0 until importedPages.length()).map { index ->
                val row = importedPages.getJSONArray(index)
                (0 until row.length()).map { row.getString(it) }
            }
            if (restoredPages.isNotEmpty()) savePages(restoredPages)
            val importedDock = root.optJSONArray("dock")
            if (importedDock != null) saveDock((0 until importedDock.length()).map { importedDock.getString(it) })
            columns = root.optInt("columns", columns).coerceIn(3, 6)
            iconSizeDp = root.optInt("iconSizeDp", iconSizeDp).coerceIn(40, 72)
            showLabels = root.optBoolean("showLabels", showLabels)
            prefs.edit().putInt(KEY_COLUMNS, columns).putInt(KEY_ICON_SIZE, iconSizeDp).putBoolean(KEY_SHOW_LABELS, showLabels).apply()
            android.widget.Toast.makeText(context, "Configurația launcherului a fost restaurată.", android.widget.Toast.LENGTH_SHORT).show()
        }.onFailure { android.widget.Toast.makeText(context, "Backup invalid sau incompatibil.", android.widget.Toast.LENGTH_LONG).show() }
    }
    val wallpaperPicker = androidx.activity.compose.rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                WallpaperManager.getInstance(context).setStream(stream, null, true,
                        WallpaperManager.FLAG_SYSTEM or (if (applyToLockScreen) WallpaperManager.FLAG_LOCK else 0))
            }
        }.onFailure { android.widget.Toast.makeText(context, "Nu am putut seta wallpaperul.", android.widget.Toast.LENGTH_LONG).show() }
    }

    LaunchedEffect(Unit) { while (true) { clock = Date(); delay(1000) } }
    val launcherColors = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) dynamicDarkColorScheme(context)
        else darkColorScheme(primary = PixelAccent, onPrimary = Color(0xFF381E72), background = Color.Black, surface = PixelPanel, onSurface = PixelText)

    MaterialTheme(colorScheme = launcherColors) {
        Box(Modifier.fillMaxSize()) {
            key(wallpaperRefresh) {
                AndroidView(
                    factory = { ctx -> ImageView(ctx).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setImageDrawable(runCatching { WallpaperManager.getInstance(ctx).drawable }.getOrNull())
                    } },
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x550B0910), Color(0x88201A2B), Color(0xCC09080D)))))
            if (!drawer) {
                Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 18.dp)) {
                    Spacer(Modifier.height(20.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            Text("At a Glance", color = PixelText.copy(alpha = .92f), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(SimpleDateFormat("EEEE, d MMMM", Locale("ro", "RO")).format(clock).replaceFirstChar { it.uppercase() },
                                color = PixelMuted, fontSize = 14.sp)
                        }
                        Text(SimpleDateFormat("HH:mm", Locale.getDefault()).format(clock), color = PixelText, fontSize = 34.sp, fontWeight = FontWeight.Light)
                    }
                    if (widgetIds.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        widgetIds.forEach { id ->
                            val info = AppWidgetManager.getInstance(context).getAppWidgetInfo(id)
                            if (info != null) {
                                Box(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                    val widgetHeight = (widgetHeights[id] ?: 180).coerceIn(100, 520)
                                    AndroidView(factory = { ctx -> widgetHost.createView(ctx, id, info).apply { setAppWidget(id, info) } },
                                        modifier = Modifier.fillMaxWidth().height(widgetHeight.dp))
                                    if (editMode) {
                                        Row(Modifier.align(Alignment.TopEnd).background(Color(0xAA292631), RoundedCornerShape(20.dp))) {
                                            IconButton(onClick = { onMoveWidget(id, -1) }) { Icon(Icons.Default.ArrowUpward, "Mută widgetul mai sus", tint = PixelText) }
                                            IconButton(onClick = { onMoveWidget(id, 1) }) { Icon(Icons.Default.ArrowDownward, "Mută widgetul mai jos", tint = PixelText) }
                                            IconButton(onClick = {
                                                val next = (widgetHeight - 40).coerceAtLeast(100)
                                                widgetHeights = widgetHeights + (id to next)
                                                prefs.edit().putString(KEY_WIDGET_HEIGHTS, widgetHeights.entries.joinToString(",") { "${it.key}:${it.value}" }).apply()
                                                val options = android.os.Bundle().apply {
                                                    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, next)
                                                    putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, next)
                                                }
                                                AppWidgetManager.getInstance(context).updateAppWidgetOptions(id, options)
                                            }) { Icon(Icons.Default.Remove, "Micșorează widget", tint = PixelText) }
                                            IconButton(onClick = {
                                                val next = (widgetHeight + 40).coerceAtMost(520)
                                                widgetHeights = widgetHeights + (id to next)
                                                prefs.edit().putString(KEY_WIDGET_HEIGHTS, widgetHeights.entries.joinToString(",") { "${it.key}:${it.value}" }).apply()
                                                val options = android.os.Bundle().apply {
                                                    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, next)
                                                    putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, next)
                                                }
                                                AppWidgetManager.getInstance(context).updateAppWidgetOptions(id, options)
                                            }) { Icon(Icons.Default.Add, "Mărește widget", tint = PixelText) }
                                            IconButton(onClick = { onRemoveWidget(id) }) { Icon(Icons.Default.Close, "Elimină widget", tint = PixelText) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    HorizontalPager(state = pager, modifier = Modifier.weight(1f), key = { it }) { page ->
                        val pageEntries = pages.getOrElse(page) { emptyList() }
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(columns),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 12.dp, bottom = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(24.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(pageEntries, key = { it }) { entry ->
                                if (entry.startsWith("@folder:")) {
                                    val folderParts = entry.removePrefix("@folder:").split(":", limit = 2)
                                    val folderName = folderParts.firstOrNull().orEmpty().ifBlank { "Folder" }
                                    val folderApps = folderParts.getOrNull(1).orEmpty().split(",").mapNotNull(appByPackage::get)
                                    Column(Modifier.fillMaxWidth().clickable { openedFolder = entry }.padding(vertical = 3.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally) {
                                        Box(Modifier.size(54.dp).clip(CircleShape).background(Color(0xAAE7DFF5)), contentAlignment = Alignment.Center) {
                                            Icon(Icons.Default.Apps, null, tint = Color(0xFF51456A), modifier = Modifier.size(30.dp))
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Text(folderName, color = PixelText, fontSize = 12.sp, maxLines = 1)
                                    }
                                } else appByPackage[entry]?.let { app ->
                                var dragOffset by remember(app.packageName) { mutableStateOf(Offset.Zero) }
                                Column(
                                    Modifier.fillMaxWidth()
                                        .zIndex(if (dragOffset != Offset.Zero) 2f else 0f)
                                        .graphicsLayer { translationX = dragOffset.x; translationY = dragOffset.y }
                                        .onGloballyPositioned { bounds[app.packageName] = it.boundsInRoot() }
                                        .pointerInput(app.packageName, page) {
                                            var lastSwapTarget: String? = null
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = { editMode = true; dragOffset = Offset.Zero; lastSwapTarget = null },
                                                onDragEnd = { dragOffset = Offset.Zero; lastSwapTarget = null },
                                                onDragCancel = { dragOffset = Offset.Zero; lastSwapTarget = null },
                                                onDrag = { change, amount ->
                                                    change.consume()
                                                    dragOffset += amount
                                                    val center = bounds[app.packageName]?.center?.plus(dragOffset)
                                                    val target = center?.let { point -> bounds.entries.firstOrNull { it.key != app.packageName && it.value.contains(point) }?.key }
                                                    if (target != null && target != lastSwapTarget) {
                                                        moveApp(app.packageName, target, page)
                                                        lastSwapTarget = target
                                                    }
                                                }
                                            )
                                        }
                                        .clickable { launchApp(context, app.packageName) }
                                        .padding(vertical = 3.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Image(bitmap = iconBitmap(app.icon), contentDescription = app.label, modifier = Modifier.size(iconSizeDp.dp))
                                    if (showLabels) {
                                        Spacer(Modifier.height(6.dp))
                                        Text(app.label, color = PixelText, fontSize = 12.sp, maxLines = 1, textAlign = TextAlign.Center)
                                    }
                                    if (editMode) {
                                        TextButton(onClick = { selected = app }, contentPadding = PaddingValues(0.dp)) {
                                            Icon(Icons.Default.MoreVert, "Opțiuni", tint = PixelText, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        repeat(pages.size) { index ->
                            Box(Modifier.padding(4.dp).size(if (pager.currentPage == index) 8.dp else 6.dp)
                                .clip(CircleShape).background(if (pager.currentPage == index) PixelAccent else PixelMuted.copy(alpha = .55f)))
                        }
                        if (editMode) {
                            IconButton(onClick = { savePages(pages + listOf(emptyList())) }) { Icon(Icons.Default.Add, "Adaugă pagină", tint = PixelText) }
                            if (pages.size > 1) IconButton(onClick = {
                                val index = pager.currentPage
                                savePages(pages.filterIndexed { i, _ -> i != index })
                            }) { Icon(Icons.Default.Remove, "Șterge pagina", tint = PixelText) }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color(0xAA292631)).padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        dock.forEach { pkg ->
                            val app = appByPackage[pkg]
                            if (app != null) {
                                Column(Modifier.weight(1f).combinedClickable(onClick = { launchApp(context, pkg) }, onLongClick = { selectedDockPackage = pkg }).padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Image(bitmap = iconBitmap(app.icon), contentDescription = app.label, modifier = Modifier.size(42.dp))
                                }
                            }
                        }
                        if (editMode) IconButton(onClick = { drawer = true }) { Icon(Icons.Default.Add, "Adaugă în dock", tint = PixelText) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(Color(0xE6F0EDF4)).clickable { launchGoogleSearch(context) }
                        .pointerInput(drawer) {
                            var totalDrag = 0f
                            detectVerticalDragGestures(
                                onVerticalDrag = { change, amount ->
                                    totalDrag += amount
                                    if (totalDrag < -55f) { drawer = true; totalDrag = 0f; change.consume() }
                                },
                                onDragEnd = { totalDrag = 0f },
                                onDragCancel = { totalDrag = 0f }
                            )
                        }
                        .padding(horizontal = 18.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Search, null, tint = Color(0xFF49454F))
                        Spacer(Modifier.width(10.dp))
                        Text("Caută", color = Color(0xFF49454F), fontSize = 15.sp)
                        Spacer(Modifier.weight(1f))
                        Icon(Icons.Default.Apps, null, tint = Color(0xFF49454F))
                    }
                    Spacer(Modifier.height(8.dp))
                    if (editMode) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            TextButton(onClick = onAddWidget) { Icon(Icons.Default.Widgets, null); Text("Widgeturi") }
                            TextButton(onClick = { wallpaperDialog = true }) { Icon(Icons.Default.Wallpaper, null); Text("Wallpaper") }
                            TextButton(onClick = { drawer = true }) { Icon(Icons.Default.Add, null); Text("Aplicații") }
                            TextButton(onClick = { editMode = false }) { Icon(Icons.Default.Close, null); Text("Gata") }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                            TextButton(onClick = { backupExporter.launch("ridepulse-launcher-backup.json") }) { Text("Exportă layout") }
                            TextButton(onClick = { backupImporter.launch(arrayOf("application/json")) }) { Text("Importă layout") }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            Text("Pictograme", color = PixelMuted, fontSize = 12.sp)
                            IconButton(onClick = { iconSizeDp = (iconSizeDp - 4).coerceAtLeast(40); prefs.edit().putInt(KEY_ICON_SIZE, iconSizeDp).apply() }) {
                                Icon(Icons.Default.Remove, "Micșorează pictogramele", tint = PixelText)
                            }
                            Text("$iconSizeDp dp", color = PixelText, fontWeight = FontWeight.Bold)
                            IconButton(onClick = { iconSizeDp = (iconSizeDp + 4).coerceAtMost(72); prefs.edit().putInt(KEY_ICON_SIZE, iconSizeDp).apply() }) {
                                Icon(Icons.Default.Add, "Mărește pictogramele", tint = PixelText)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            Text("Etichete aplicații", color = PixelMuted, fontSize = 12.sp)
                            Switch(checked = showLabels, onCheckedChange = {
                                showLabels = it
                                prefs.edit().putBoolean(KEY_SHOW_LABELS, it).apply()
                            })
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            Text("Coloane", color = PixelMuted, fontSize = 12.sp)
                            IconButton(onClick = { columns = (columns - 1).coerceAtLeast(3); prefs.edit().putInt(KEY_COLUMNS, columns).apply() }) {
                                Icon(Icons.Default.Remove, "Mai puține coloane", tint = PixelText)
                            }
                            Text("$columns", color = PixelText, fontWeight = FontWeight.Bold)
                            IconButton(onClick = { columns = (columns + 1).coerceAtMost(6); prefs.edit().putInt(KEY_COLUMNS, columns).apply() }) {
                                Icon(Icons.Default.Add, "Mai multe coloane", tint = PixelText)
                            }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            IconButton(onClick = { editMode = true }) { Icon(Icons.Default.Edit, "Personalizează", tint = PixelMuted) }
                            IconButton(onClick = { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }) { Icon(Icons.Default.Settings, "Setări", tint = PixelMuted) }
                        }
                    }
                }
            } else {
                Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { drawer = false; search = "" }) { Icon(Icons.Default.ArrowBack, "Înapoi", tint = PixelText) }
                        Text("Toate aplicațiile", color = PixelText, fontSize = 22.sp, fontWeight = FontWeight.Medium)
                    }
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color(0xE6F0EDF4)).padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Search, null, tint = Color(0xFF49454F))
                        Spacer(Modifier.width(10.dp))
                        BasicTextField(value = search, onValueChange = { search = it }, singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(color = Color(0xFF201D24), fontSize = 16.sp),
                            decorationBox = { inner -> if (search.isEmpty()) Text("Caută aplicații", color = Color(0xFF49454F)); inner() },
                            modifier = Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(14.dp))
                    LazyVerticalGrid(columns = GridCells.Fixed(5), modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(20.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(drawerApps, key = { it.packageName }) { app ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box {
                                    Column(Modifier.clickable {
                                        when {
                                            folderSource != null && folderSource != app.packageName -> {
                                                val source = folderSource!!
                                                val pageIndex = pager.currentPage.coerceIn(pages.indices)
                                                val updated = pages.map { it.toMutableList() }.toMutableList()
                                                val list = updated[pageIndex]
                                                val insertAt = minOf(list.indexOf(source).takeIf { it >= 0 } ?: list.size, list.indexOf(app.packageName).takeIf { it >= 0 } ?: list.size)
                                                list.removeAll { it == source || it == app.packageName }
                                                list.add(insertAt.coerceAtMost(list.size), "@folder:Folder:$source,${app.packageName}")
                                                savePages(updated)
                                                folderSource = null
                                                drawer = false
                                            }
                                            editMode -> addToHome(app.packageName)
                                            else -> launchApp(context, app.packageName)
                                        }
                                    }, horizontalAlignment = Alignment.CenterHorizontally) {
                                        Image(bitmap = iconBitmap(app.icon), contentDescription = app.label, modifier = Modifier.size(48.dp))
                                        Spacer(Modifier.height(5.dp))
                                        Text(app.label, color = PixelText, fontSize = 10.sp, maxLines = 2, textAlign = TextAlign.Center)
                                    }
                                    if (editMode) IconButton(onClick = {
                                        if (dock.size < 5 && app.packageName !in dock) saveDock(dock + app.packageName)
                                        else addToHome(app.packageName)
                                    }, modifier = Modifier.align(Alignment.TopEnd).size(24.dp)) {
                                        Icon(Icons.Default.Add, "Adaugă", tint = PixelAccent, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                    TextButton(onClick = { editMode = !editMode }) { Text(if (editMode) "Termină editarea" else "Adaugă aplicații pe ecran") }
                }
            }
        }

        openedFolder?.let { folder ->
            val parts = folder.removePrefix("@folder:").split(":", limit = 2)
            val folderApps = parts.getOrNull(1).orEmpty().split(",").mapNotNull(appByPackage::get)
            AlertDialog(
                onDismissRequest = { openedFolder = null },
                title = { Text(parts.firstOrNull().orEmpty().ifBlank { "Folder" }) },
                text = {
                    Column {
                        folderApps.forEach { item ->
                            TextButton(onClick = { launchApp(context, item.packageName); openedFolder = null }) {
                                Image(bitmap = iconBitmap(item.icon), contentDescription = null, modifier = Modifier.size(28.dp))
                                Spacer(Modifier.width(10.dp))
                                Text(item.label)
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { openedFolder = null }) { Text("Închide") } }
            )
        }
        selected?.let { app ->
            AlertDialog(
                onDismissRequest = { selected = null },
                title = { Text(app.label) },
                text = {
                    Column {
                        Text("Mută aplicația pe alt ecran sau în dock.")
                        pages.indices.filter { it != pager.currentPage }.forEach { targetPage ->
                            TextButton(onClick = {
                                val updated = pages.map { it.toMutableList() }.toMutableList()
                                val current = pager.currentPage
                                updated[current].remove(app.packageName)
                                updated[targetPage].add(app.packageName)
                                savePages(updated)
                                selected = null
                            }) { Text("Mută pe pagina ${targetPage + 1}") }
                        }
                        if (dock.size < 5 && app.packageName !in dock) {
                            TextButton(onClick = {
                                savePages(pages.mapIndexed { i, list -> if (i == pager.currentPage) list.filterNot { it == app.packageName } else list })
                                saveDock(dock + app.packageName)
                                selected = null
                            }) { Text("Mută în dock") }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val page = pager.currentPage
                        savePages(pages.mapIndexed { i, list -> if (i == page) list.filterNot { it == app.packageName } else list })
                        selected = null
                    }) { Icon(Icons.Default.Remove, null); Text("Elimină") }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = {
                            folderSource = app.packageName
                            selected = null
                            drawer = true
                            search = ""
                        }) { Icon(Icons.Default.Add, null); Text("Creează folder") }
                        TextButton(onClick = {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.packageName}")))
                            selected = null
                        }) { Icon(Icons.Default.Info, null); Text("Detalii") }
                    }
                }
            )
        }
        selectedDockPackage?.let { pkg ->
            val app = appByPackage[pkg]
            AlertDialog(
                onDismissRequest = { selectedDockPackage = null },
                title = { Text(app?.label ?: "Aplicație") },
                text = { Text("Mută pictograma în dock sau elimin-o de aici. Aplicația nu va fi dezinstalată.") },
                confirmButton = {
                    TextButton(onClick = {
                        val index = dock.indexOf(pkg)
                        if (index > 0) saveDock(dock.toMutableList().also { val item = it.removeAt(index); it.add(index - 1, item) })
                        selectedDockPackage = null
                    }) { Text("Mută la stânga") }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = {
                            val index = dock.indexOf(pkg)
                            if (index >= 0 && index < dock.lastIndex) saveDock(dock.toMutableList().also { val item = it.removeAt(index); it.add(index + 1, item) })
                            selectedDockPackage = null
                        }) { Text("Dreapta") }
                        TextButton(onClick = { saveDock(dock.filterNot { it == pkg }); selectedDockPackage = null }) {
                            Icon(Icons.Default.Remove, null); Text("Elimină")
                        }
                    }
                }
            )
        }
        if (wallpaperDialog) {
            AlertDialog(onDismissRequest = { wallpaperDialog = false },
                title = { Text("Wallpaper") },
                text = {
                    Column {
                        Text("Alege o imagine pentru fundalul launcherului.")
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Aplică și pe ecranul de blocare", modifier = Modifier.weight(1f))
                            Switch(checked = applyToLockScreen, onCheckedChange = { applyToLockScreen = it })
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { wallpaperDialog = false; wallpaperPicker.launch("image/*") }) { Text("Alege imagine") } },
                dismissButton = {
                    Row {
                        TextButton(onClick = {
                            wallpaperDialog = false
                            runCatching { context.startActivity(Intent(Intent.ACTION_SET_WALLPAPER)) }
                        }) { Text("Mai multe fundaluri") }
                        TextButton(onClick = { wallpaperDialog = false }) { Text("Anulează") }
                    }
                })
        }
    }
}

private fun loadApps(context: Context): List<LauncherApp> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val resolved = if (Build.VERSION.SDK_INT >= 33) pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        else @Suppress("DEPRECATION") pm.queryIntentActivities(intent, 0)
    return resolved.mapNotNull { info ->
        val activity = info.activityInfo ?: return@mapNotNull null
        LauncherApp(info.loadLabel(pm).toString(), activity.packageName, info.loadIcon(pm))
    }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
}

private fun defaultHomePage(apps: List<LauncherApp>): List<String> {
    val preferred = listOf("com.ubercab.driver", "ee.mtakso.driver", "com.waze", "com.google.android.apps.maps",
        "com.google.android.dialer", "com.google.android.apps.messaging", "com.android.chrome")
    return preferred.filter { pkg -> apps.any { it.packageName == pkg } }
}

private fun launchApp(context: Context, pkg: String) {
    val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}

private fun iconBitmap(drawable: Drawable): androidx.compose.ui.graphics.ImageBitmap {
    val bitmap = if (drawable is BitmapDrawable && drawable.bitmap != null) drawable.bitmap else {
        val width = drawable.intrinsicWidth.coerceAtLeast(1)
        val height = drawable.intrinsicHeight.coerceAtLeast(1)
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, canvas.width, canvas.height)
            drawable.draw(canvas)
        }
    }
    return bitmap.asImageBitmap()
}

private fun launchGoogleSearch(context: Context) {
    val google = context.packageManager.getLaunchIntentForPackage("com.google.android.googlequicksearchbox")
    if (google != null) {
        google.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(google)
    } else {
        runCatching { context.startActivity(Intent(Intent.ACTION_WEB_SEARCH).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { android.widget.Toast.makeText(context, "Nu există o aplicație de căutare disponibilă.", android.widget.Toast.LENGTH_SHORT).show() }
    }
}
