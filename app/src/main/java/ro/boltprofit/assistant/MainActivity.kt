package ro.boltprofit.assistant

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Night = Color(0xFF101416)
private val SurfaceGlass = Color(0xFF20292B)
private val Mint = Color(0xFFB5F2D2)
private val Ink = Color(0xFFE9F1EE)
private val Subtle = Color(0xFFB1BFBA)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        setContent { RidePulsePixelLauncher() }
    }
}

private data class LauncherApp(val label: String, val packageName: String, val icon: android.graphics.drawable.Drawable)

@Composable
private fun RidePulsePixelLauncher() {
    val context = LocalContext.current
    var drawerOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var clock by remember { mutableStateOf(Date()) }
    var phase by remember { mutableStateOf("Pregătit pentru curse") }
    val apps = remember { loadLauncherApps(context) }
    val filtered = remember(apps, query) { apps.filter { it.label.contains(query, true) }.sortedBy { it.label.lowercase() } }
    LaunchedEffect(Unit) {
        while (true) { clock = Date(); delay(1000) }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Mint, onPrimary = Color(0xFF073923), background = Night, surface = SurfaceGlass, onSurface = Ink)) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF263B3C), Color(0xFF11191B), Color(0xFF090E10))))) {
            if (!drawerOpen) {
                Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 22.dp)) {
                    Spacer(Modifier.height(18.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text(SimpleDateFormat("EEEE, d MMMM", Locale("ro", "RO")).format(clock).replaceFirstChar { it.uppercase() }, color = Subtle, fontSize = 15.sp)
                            Text(SimpleDateFormat("HH:mm", Locale.getDefault()).format(clock), color = Ink, fontSize = 58.sp, fontWeight = FontWeight.Light, letterSpacing = (-2).sp)
                        }
                        Surface(color = Color(0x332D5149), shape = CircleShape) {
                            IconButton(onClick = { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }) {
                                Icon(Icons.Default.Settings, "Setări", tint = Mint)
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    Surface(color = Color(0xAA202E30), shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.DirectionsCar, null, tint = Mint)
                                Spacer(Modifier.width(10.dp))
                                Text("RIDEPULSE", color = Mint, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, fontSize = 12.sp)
                                Spacer(Modifier.weight(1f))
                                Text("LIVE", color = Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(phase, color = Ink, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                            Text("Uber • Bolt • Waze într-un singur ecran", color = Subtle, fontSize = 12.sp)
                            Spacer(Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RideAppButton("Uber", "com.ubercab.driver", context, Modifier.weight(1f))
                                RideAppButton("Bolt", "ee.mtakso.driver", context, Modifier.weight(1f))
                                RideAppButton("Waze", "com.waze", context, Modifier.weight(1f))
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { phase = "Ai acceptat o cursă? Verifică și treci cealaltă aplicație Offline." }, modifier = Modifier.weight(1f)) { Text("Comutare asistată", fontSize = 11.sp) }
                                OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, modifier = Modifier.weight(1f)) { Text("Activează detectarea", fontSize = 11.sp) }
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    Text("Aplicațiile tale", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(12.dp))
                    val favorites = listOf("com.ubercab.driver", "ee.mtakso.driver", "com.waze", "com.google.android.apps.maps")
                    val pinned = apps.filter { it.packageName in favorites }
                    LazyVerticalGrid(columns = GridCells.Fixed(4), modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(pinned) { app -> AppIcon(app, context) }
                    }
                    Surface(color = Color(0xCC293537), shape = RoundedCornerShape(30.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 7.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                            DockButton("Telefon", Icons.Default.Phone) { launchPackage(context, "com.google.android.dialer") }
                            DockButton("Hărți", Icons.Default.Map) { launchPackage(context, "com.google.android.apps.maps") }
                            DockButton("Aplicații", Icons.Default.Apps) { drawerOpen = true }
                            DockButton("Setări", Icons.Default.Tune) { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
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
                            Icon(Icons.Default.Search, null, tint = Subtle)
                            Spacer(Modifier.width(10.dp))
                            BasicTextField(value = query, onValueChange = { query = it }, singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(color = Ink, fontSize = 16.sp), decorationBox = { inner -> if (query.isEmpty()) Text("Caută aplicații", color = Subtle); inner() }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    LazyVerticalGrid(columns = GridCells.Fixed(4), verticalArrangement = Arrangement.spacedBy(18.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(filtered) { app -> AppIcon(app, context) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RideAppButton(name: String, pkg: String, context: Context, modifier: Modifier = Modifier) {
    Button(onClick = {
        if (!launchPackage(context, pkg)) android.widget.Toast.makeText(context, "$name nu este instalată.", android.widget.Toast.LENGTH_SHORT).show()
    }, modifier = modifier, colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = Color(0xFF092C20)), contentPadding = PaddingValues(vertical = 12.dp)) {
        Text(name, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppIcon(app: LauncherApp, context: Context) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).combinedClickable(onClick = { launchPackage(context, app.packageName) }, onLongClick = {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply { data = android.net.Uri.parse("package:${app.packageName}") }
        context.startActivity(intent)
    }).padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.foundation.Image(bitmap = drawableBitmap(app.icon), contentDescription = app.label, modifier = Modifier.size(52.dp))
        Spacer(Modifier.height(5.dp))
        Text(app.label, color = Ink, fontSize = 11.sp, maxLines = 1, textAlign = TextAlign.Center)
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

private fun drawableBitmap(drawable: android.graphics.drawable.Drawable): androidx.compose.ui.graphics.ImageBitmap {
    val bitmap = if (drawable is BitmapDrawable && drawable.bitmap != null) drawable.bitmap else {
        val width = drawable.intrinsicWidth.coerceAtLeast(1)
        val height = drawable.intrinsicHeight.coerceAtLeast(1)
        android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888).also {
            val canvas = android.graphics.Canvas(it)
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

private fun launchPackage(context: Context, packageName: String): Boolean {
    val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
    return true
}
