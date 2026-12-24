package ro.boltprofit.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.TaxiAlert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ro.boltprofit.assistant.state.RidePulsePhase
import ro.boltprofit.assistant.state.RidePulseSnapshot
import ro.boltprofit.assistant.radar.HotspotInsight
import ro.boltprofit.assistant.radar.HotspotEngine

private val Canvas = Color(0xFF101513)
private val Panel = Color(0xFF1B211F)
private val PanelSoft = Color(0xFF242C29)
private val TextMain = Color(0xFFF4F6F4)
private val TextMuted = Color(0xFF9AA59F)
private val Green = Color(0xFF31B77A)
private val Amber = Color(0xFFF0B45C)

@Composable
fun CleanRidePulseHome(
    snapshot: RidePulseSnapshot,
    onStartShift: () -> Unit,
    onStopShift: () -> Unit,
    onUber: () -> Unit,
    onBolt: () -> Unit,
    onWaze: () -> Unit,
    onTripRecorder: () -> Unit,
    onPrivacy: () -> Unit,
    onSettings: () -> Unit,
    onOfferDetectionSettings: () -> Unit,
    onHistory: () -> Unit,
    hotspotInsights: List<HotspotInsight> = emptyList(),
    onHotspotNavigate: (Double, Double) -> Unit = { _, _ -> }
) {
    var page by remember { mutableIntStateOf(0) }
    var showActions by remember { mutableStateOf(false) }
    var showRecorderConsent by remember { mutableStateOf(false) }
    val active = snapshot.phase != RidePulsePhase.OFF_SHIFT && snapshot.phase != RidePulsePhase.PRIVACY_LOCKED
    val phaseText = when (snapshot.phase) {
        RidePulsePhase.OFF_SHIFT -> "Ești offline"
        RidePulsePhase.IDLE_MULTI_APP -> "Disponibil pentru curse"
        RidePulsePhase.PICKUP_EN_ROUTE -> "În drum spre preluare"
        RidePulsePhase.ON_TRIP_PAID -> "Cursă în desfășurare"
        RidePulsePhase.DEADHEAD_RETURN -> "Deplasare fără pasager"
        RidePulsePhase.PRIVACY_LOCKED -> "Mod confidențial"
    }

    Scaffold(
        containerColor = Canvas,
        bottomBar = {
            NavigationBar(containerColor = Panel, contentColor = TextMain, tonalElevation = 0.dp) {
                NavigationBarItem(selected = page == 0, onClick = { page = 0 }, icon = { Icon(Icons.Filled.Home, null) }, label = { Text("Acasă") }, colors = navColors())
                NavigationBarItem(selected = page == 1, onClick = { page = 1 }, icon = { Icon(Icons.Filled.BarChart, null) }, label = { Text("Activitate") }, colors = navColors())
                NavigationBarItem(selected = page == 2, onClick = { page = 2 }, icon = { Icon(Icons.Filled.Settings, null) }, label = { Text("Setări") }, colors = navColors())
                NavigationBarItem(selected = page == 3, onClick = { page = 3 }, icon = { Icon(Icons.Filled.LocalGasStation, null) }, label = { Text("Carburant") }, colors = navColors())
            }
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("RidePulse", color = TextMain, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    Text(when (page) { 0 -> "ASISTENTUL TĂU DE CURSE"; 1 -> "REZUMATUL ZILEI"; 2 -> "PREFERINȚE"; else -> "PREȚURI DIN COMUNITATE" }, color = TextMuted, fontSize = 10.sp, letterSpacing = 1.4.sp)
                }
                Surface(color = PanelSoft, shape = CircleShape) {
                    Row(Modifier.padding(horizontal = 13.dp, vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).background(if (active) Green else TextMuted, CircleShape))
                        Text(if (active) "ACTIV" else "OFFLINE", color = TextMain, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            when (page) {
                0 -> {
                    // One dominant status surface, one primary action and a compact shortcut row.
                    Surface(color = Panel, shape = RoundedCornerShape(28.dp)) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text("STAREA TUREI", color = TextMuted, fontSize = 11.sp, letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold)
                                    Text(phaseText, color = TextMain, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                    Text(snapshot.activeProvider?.let { "Platformă: $it" } ?: "Uber și Bolt sunt la îndemână", color = TextMuted, fontSize = 13.sp)
                                }
                                Surface(color = if (active) Color(0xFF173B2D) else PanelSoft, shape = CircleShape) {
                                    Icon(Icons.Filled.DirectionsCar, null, tint = if (active) Green else TextMuted, modifier = Modifier.padding(14.dp).size(27.dp))
                                }
                            }
                            Button(
                                onClick = if (active) onStopShift else onStartShift,
                                modifier = Modifier.fillMaxWidth().height(56.dp),
                                shape = RoundedCornerShape(50.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = if (active) Color(0xFF343E39) else Green, contentColor = TextMain)
                            ) {
                                Text(if (active) "Încheie tura" else "Pornește tura", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            }
                            HorizontalDivider(color = Color(0xFF303A35))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                                AppShortcut("Uber", "Deschide", onUber)
                                AppShortcut("Bolt", "Deschide", onBolt)
                                AppShortcut("Waze", "Navigare", onWaze)
                            }
                        }
                    }

                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetricSurface("Încasări", money(snapshot.grossEarningsLei), Modifier.weight(1f))
                        MetricSurface("După combustibil", money(snapshot.netBeforeTaxLei), Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetricSurface("Km cu pasager", km(snapshot.paidKmToday), Modifier.weight(1f))
                        MetricSurface("Km fără pasager", km(snapshot.deadheadKmToday), Modifier.weight(1f))
                    }

                    Surface(
                        onClick = { showActions = true },
                        color = Panel,
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 17.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.MoreHoriz, null, tint = Green, modifier = Modifier.size(25.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Mai multe acțiuni", color = TextMain, fontWeight = FontWeight.SemiBold)
                                Text("Trip Recorder, confidențialitate și instrumente", color = TextMuted, fontSize = 12.sp)
                            }
                            Text("›", color = TextMuted, fontSize = 26.sp)
                        }
                    }
                }
                1 -> {
                    Text("Astăzi", color = TextMain, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    MetricSurface("Încasări brute", money(snapshot.grossEarningsLei), Modifier.fillMaxWidth())
                    MetricSurface("Cost combustibil estimat", money(snapshot.fuelCostLei), Modifier.fillMaxWidth())
                    MetricSurface("Rămas după combustibil", money(snapshot.netBeforeTaxLei), Modifier.fillMaxWidth(), Green)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MetricSurface("Km plătiți", km(snapshot.paidKmToday), Modifier.weight(1f))
                        MetricSurface("Km în gol", km(snapshot.deadheadKmToday), Modifier.weight(1f))
                    }
                    Text("Zone cu randament observat", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    if (hotspotInsights.isEmpty()) {
                        Surface(color = Panel, shape = RoundedCornerShape(16.dp)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("Învățăm din cursele tale", color = TextMain, fontWeight = FontWeight.SemiBold)
                                Text("Zonele și intervalele vor apărea după ce există suficiente observații GPS în curse acceptate.", color = TextMuted, fontSize = 12.sp)
                            }
                        }
                    } else {
                        hotspotInsights.take(3).forEach { insight ->
                            Surface(onClick = { onHotspotNavigate(insight.centerLat, insight.centerLon) }, color = Panel, shape = RoundedCornerShape(16.dp)) {
                                Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Text(HotspotEngine.label(insight), color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                    Text(String.format(java.util.Locale("ro", "RO"), "%.4f, %.4f", insight.centerLat, insight.centerLon), color = Green, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    Text("Randament observat pe traseele tale. Atinge pentru a vedea zona pe hartă; nu este o estimare a cererii live.", color = TextMuted, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                    OutlinedButton(onClick = onHistory, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                        Icon(Icons.Filled.BarChart, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Istoric și analiză")
                    }
                }
                2 -> {
                    Text("Setări și instrumente", color = TextMain, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    SimpleSetting("Costuri și praguri", "Consum, preț combustibil, comisioane, chirie și praguri lei/km", onSettings)
                    SimpleSetting("Detectarea ofertelor", "Activează sau verifică serviciul de accesibilitate pentru Uber și Bolt", onOfferDetectionSettings)
                    SimpleSetting("Widget RidePulse", "Adaugă-l din meniul Widgets al telefonului", {})
                    SimpleSetting("Instrumente suplimentare", "Înregistrare, confidențialitate și mesaje rapide") { showActions = true }
                }
                3 -> {
                    FuelPricesScreen()
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (showActions) {
        AlertDialog(
            onDismissRequest = { showActions = false },
            containerColor = Panel,
            title = { Text("Acțiuni rapide", color = TextMain) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionRow("Pregătește Trip Recorder", "Înregistrare doar cu permisiuni și consimțământ") { showActions = false; showRecorderConsent = true }
                    ActionRow("Mod confidențial", "Oprește monitorizarea GPS și overlay-ul") { showActions = false; onPrivacy() }
                    ActionRow("Costuri și praguri", "Consum, combustibil, comisioane și praguri") { showActions = false; onSettings() }
                    ActionRow("Detectarea ofertelor", "Permisiunea Accessibility pentru Uber și Bolt") { showActions = false; onOfferDetectionSettings() }
                }
            },
            confirmButton = { TextButton(onClick = { showActions = false }) { Text("Închide", color = Green) } }
        )
    }
    if (showRecorderConsent) {
        AlertDialog(
            onDismissRequest = { showRecorderConsent = false },
            containerColor = Panel,
            title = { Text("Trip Recorder", color = TextMain) },
            text = { Text("Audio și locația pot fi asociate cursei acceptate. Înainte de activare, informează pasagerul și obține consimțământul explicit al tuturor persoanelor care pot fi înregistrate. Android va afișa notificarea serviciului activ.", color = TextMuted) },
            confirmButton = {
                TextButton(onClick = { showRecorderConsent = false; onTripRecorder() }) {
                    Text("Am consimțământul", color = Green)
                }
            },
            dismissButton = { TextButton(onClick = { showRecorderConsent = false }) { Text("Anulează", color = TextMuted) } }
        )
    }

}

@Composable
private fun navColors() = NavigationBarItemDefaults.colors(
    selectedIconColor = Green,
    selectedTextColor = Green,
    indicatorColor = Color(0xFF193A2D),
    unselectedIconColor = TextMuted,
    unselectedTextColor = TextMuted
)

@Composable
private fun AppShortcut(name: String, hint: String, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Surface(color = PanelSoft, shape = CircleShape) {
            val icon = when (name) { "Uber" -> Icons.Filled.TaxiAlert; "Bolt" -> Icons.Filled.Bolt; else -> Icons.Filled.Navigation }
            Icon(icon, name, tint = TextMain, modifier = Modifier.padding(12.dp).size(23.dp))
        }
        Text(name, color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Text(hint, color = TextMuted, fontSize = 10.sp)
    }
}

@Composable
private fun MetricSurface(label: String, value: String, modifier: Modifier, valueColor: Color = TextMain) {
    Surface(modifier = modifier, color = Panel, shape = RoundedCornerShape(19.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, color = TextMuted, fontSize = 12.sp)
            Text(value, color = valueColor, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SimpleSetting(title: String, subtitle: String, onClick: () -> Unit) {
    Surface(onClick = onClick, color = Panel, shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = TextMain, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = TextMuted, fontSize = 12.sp)
            }
            Text("›", color = TextMuted, fontSize = 24.sp)
        }
    }
}

@Composable
private fun ActionRow(title: String, subtitle: String, onClick: () -> Unit) {
    Surface(onClick = onClick, color = PanelSoft, shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = TextMain, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = TextMuted, fontSize = 11.sp)
        }
    }
}

private fun money(value: Double) = String.format(java.util.Locale("ro", "RO"), "%.2f lei", value)
private fun km(value: Double) = String.format(java.util.Locale("ro", "RO"), "%.1f km", value)
