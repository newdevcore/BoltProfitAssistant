package ro.boltprofit.assistant

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import ro.boltprofit.assistant.data.AppDatabase
import ro.boltprofit.assistant.core.RideInsights
import ro.boltprofit.assistant.core.RecommendationSeverity
import ro.boltprofit.assistant.data.RideRecord
import ro.boltprofit.assistant.service.BoltAccessibilityService
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale


/** Hides duplicate rows already stored by older builds while preserving the best copy. */
private fun collapseNearDuplicateOffers(input: List<RideRecord>): List<RideRecord> {
    val result = mutableListOf<RideRecord>()
    fun addressQuality(value: String?): Int {
        val text = value?.trim().orEmpty()
        if (text.length < 5) return 0
        val normalized = text.lowercase(Locale.ROOT)
        if (normalized in setOf("destinatie", "destinație", "preluare", "pickup", "dropoff", "adresa", "address")) return 0
        return 1
    }
    fun quality(ride: RideRecord): Int =
        (if (ride.decisionStatus == "ACCEPTATĂ") 100 else if (ride.decisionStatus == "ÎN AȘTEPTARE") 20 else 0) +
        20 * (addressQuality(ride.pickupAddress) + addressQuality(ride.destinationAddress)) +
        (if (ride.pickupKm != null && ride.tripKm != null) 10 else 0)
    for (ride in input.sortedByDescending { it.createdAt }) {
        val duplicateIndex = result.indexOfFirst { existing ->
            existing.platform == ride.platform &&
                existing.isExclusive == ride.isExclusive &&
                existing.serviceType == ride.serviceType &&
                kotlin.math.abs(existing.fareLei - ride.fareLei) < 0.01 &&
                kotlin.math.abs(existing.createdAt - ride.createdAt) <= 30000L
        }
        if (duplicateIndex < 0) result.add(ride)
        else if (quality(ride) > quality(result[duplicateIndex])) result[duplicateIndex] = ride
    }
    return result.sortedByDescending { it.createdAt }
}
private val AppBackground = Color(0xFF080A09)
private val Panel = Color(0xFF171A18)
private val PanelRaised = Color(0xFF202421)
private val BoltGreen = Color(0xFF20C477)
private val Muted = Color(0xFF9BA39E)
private val SoftWhite = Color(0xFFF4F6F4)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { BoltProfitApp() }
    }
}

private enum class AppTab { HOME, INSIGHTS, HISTORY, SETTINGS }

@Composable
private fun BoltProfitApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(BoltAccessibilityService.PREFS, Context.MODE_PRIVATE) }
    val rides by AppDatabase.get(context).rideDao().observeAll().collectAsState(initial = emptyList())
    val displayRides = remember(rides) { collapseNearDuplicateOffers(rides) }
    var selectedTab by remember { mutableStateOf(AppTab.HOME) }

    MaterialTheme(colorScheme = darkColorScheme(primary = BoltGreen, onPrimary = Color.Black, background = AppBackground, surface = Panel, onSurface = SoftWhite, secondary = BoltGreen)) {
        Scaffold(
            containerColor = AppBackground,
            bottomBar = {
                NavigationBar(containerColor = Color(0xFF111412), contentColor = SoftWhite, tonalElevation = 0.dp) {
                    NavigationBarItem(selectedTab == AppTab.HOME, { selectedTab = AppTab.HOME }, icon = { Icon(Icons.Filled.Home, null) }, label = { Text("Acasă") }, colors = navColors())
                    NavigationBarItem(selectedTab == AppTab.INSIGHTS, { selectedTab = AppTab.INSIGHTS }, icon = { Icon(Icons.Filled.BarChart, null) }, label = { Text("Analiză") }, colors = navColors())
                    NavigationBarItem(selectedTab == AppTab.HISTORY, { selectedTab = AppTab.HISTORY }, icon = { Icon(Icons.Filled.History, null) }, label = { Text("Istoric") }, colors = navColors())
                    NavigationBarItem(selectedTab == AppTab.SETTINGS, { selectedTab = AppTab.SETTINGS }, icon = { Icon(Icons.Filled.Tune, null) }, label = { Text("Setări") }, colors = navColors())
                }
            }
        ) { padding ->
            when (selectedTab) {
                AppTab.HOME -> HomeScreen(Modifier.padding(padding), displayRides, { selectedTab = AppTab.SETTINGS }, context)
                AppTab.INSIGHTS -> InsightsScreen(Modifier.padding(padding), displayRides)
                AppTab.HISTORY -> HistoryScreen(Modifier.padding(padding), displayRides)
                AppTab.SETTINGS -> SettingsScreen(Modifier.padding(padding), prefs, context)
            }
        }
    }
}

@Composable
private fun navColors() = NavigationBarItemDefaults.colors(selectedIconColor = BoltGreen, selectedTextColor = BoltGreen, indicatorColor = Color(0xFF183B2A), unselectedIconColor = Muted, unselectedTextColor = Muted)

@Composable
private fun HomeScreen(modifier: Modifier, rides: List<RideRecord>, onSettings: () -> Unit, context: Context) {
    val todayStart = remember {
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
    val todayRides = rides.filter { it.createdAt >= todayStart }
    val todayNet = todayRides.filter { it.decisionStatus == "ACCEPTATĂ" }.sumOf { it.netLei }
    val todayGross = todayRides.sumOf { it.fareLei }
    val todayKm = todayRides.sumOf { it.totalKm }
    val money: (Double) -> String = { String.format(Locale("ro", "RO"), "%.2f lei", it) }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Column {
                Text("BOLT PROFIT", color = SoftWhite, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                Text("Asistentul tău de rentabilitate", color = Muted, fontSize = 13.sp)
            }
            Surface(shape = CircleShape, color = PanelRaised, onClick = onSettings) {
                Icon(Icons.Filled.Settings, contentDescription = "Setări", tint = SoftWhite, modifier = Modifier.padding(12.dp))
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF173B2A)), shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(BoltGreen, CircleShape))
                    Spacer(Modifier.width(8.dp))
                    Text("REZUMATUL ZILEI", color = Color(0xFFB8E8CE), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                }
                Text(money(todayNet), color = SoftWhite, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                Text("Net estimat din ofertele analizate", color = Color(0xFFB8E8CE), fontSize = 13.sp)
                HorizontalDivider(color = Color(0xFF37664D))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Metric("Oferte", todayRides.size.toString())
                    Metric("Brut", money(todayGross))
                    Metric("Distanță", String.format(Locale("ro", "RO"), "%.1f km", todayKm))
                }
            }
        }
        Text("Activitate recentă", color = SoftWhite, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        if (rides.isEmpty()) {
            EmptyState({ Text("↗", color = BoltGreen, fontSize = 30.sp) }, "Încă nu ai oferte analizate", "Când Bolt Profit Assistant detectează o ofertă în Bolt Driver, analiza va apărea aici.")
        } else rides.take(3).forEach { RideCard(it) }

        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Monitorizare Bolt Driver și Uber Driver", color = SoftWhite, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text("Activează serviciul de accesibilitate și permisiunea de afișare peste alte aplicații.", color = Muted, fontSize = 13.sp)
                Button(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = BoltGreen, contentColor = Color.Black), shape = RoundedCornerShape(14.dp)) {
                    Text("Configurează monitorizarea", fontWeight = FontWeight.Bold)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun Metric(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = Color(0xFFB8E8CE), fontSize = 11.sp)
        Text(value, color = SoftWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}


@Composable
private fun InsightsScreen(modifier: Modifier, rides: List<RideRecord>) {
    val recommendations = remember(rides) { RideInsights.recommendations(rides) }
    val accepted = rides.count { it.decisionStatus == "ACCEPTATĂ" }
    val recentCount = rides.count { it.createdAt >= System.currentTimeMillis() - 30L * 24L * 60L * 60L * 1000L }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Spacer(Modifier.height(18.dp))
        Text("Analiză și recomandări", color = SoftWhite, fontSize = 27.sp, fontWeight = FontWeight.Bold)
        Text("Concluzii calculate din ofertele reale salvate pe acest telefon.", color = Muted, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SummaryTile("Oferte în 30 zile", recentCount.toString(), Modifier.weight(1f))
            SummaryTile("Acceptate", accepted.toString(), Modifier.weight(1f))
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF173B2A)), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("CUM SUNT CALCULATE", color = Color(0xFFB8E8CE), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Analiza folosește doar oferte detectate de aplicație și marcate ca acceptate. Randamentul este estimat din tariful și costurile configurate, nu reprezintă încasări confirmate de Bolt sau Uber.",
                    color = SoftWhite, fontSize = 13.sp, lineHeight = 19.sp
                )
            }
        }
        recommendations.forEach { recommendation ->
            val accent = when (recommendation.severity) {
                RecommendationSeverity.POSITIVE -> BoltGreen
                RecommendationSeverity.WARNING -> Color(0xFFFF7777)
                RecommendationSeverity.INFO -> Color(0xFF9CC7FF)
            }
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(8.dp).background(accent, CircleShape))
                        Text(recommendation.title, color = SoftWhite, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(recommendation.message, color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
                    Text(recommendation.evidence, color = accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun HistoryScreen(modifier: Modifier, rides: List<RideRecord>) {
    val money = { value: Double -> String.format(Locale("ro", "RO"), "%.2f lei", value) }
    Column(modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(18.dp))
        Text("Istoric", color = SoftWhite, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("Toate ofertele analizate pe acest dispozitiv", color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SummaryTile("Oferte", rides.size.toString(), Modifier.weight(1f))
            SummaryTile("Net estimat", money(rides.filter { it.decisionStatus == "ACCEPTATĂ" }.sumOf { it.netLei }), Modifier.weight(1f))
        }
        Spacer(Modifier.height(16.dp))
        if (rides.isEmpty()) {
            EmptyState({ Icon(Icons.Filled.History, null, tint = BoltGreen, modifier = Modifier.size(30.dp)) }, "Istoricul este gol", "Ofertele recunoscute și analizate vor fi salvate automat aici.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
                items(rides, key = { it.id }) { ride -> RideCard(ride) }
            }
        }
    }
}

@Composable
private fun SummaryTile(title: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = Muted, fontSize = 12.sp)
            Text(value, color = SoftWhite, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun RideCard(ride: RideRecord) {
    val date = remember(ride.createdAt) { SimpleDateFormat("dd MMM, HH:mm", Locale("ro", "RO")).format(Date(ride.createdAt)) }
    val accent = if (ride.netLei >= 0) BoltGreen else Color(0xFFFF7777)
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(ride.platform + if (ride.isExclusive) " • EXCLUSIV" else "", color = if (ride.platform == "UBER") Color(0xFF9CC7FF) else BoltGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(date, color = Muted, fontSize = 12.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(ride.decisionStatus, color = when (ride.decisionStatus) { "ACCEPTATĂ" -> BoltGreen; "REFUZATĂ" -> Color(0xFFFF7777); "NEACCEPTATĂ" -> Color(0xFFFFB74D); else -> Muted }, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(ride.verdict, color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(String.format(Locale("ro", "RO"), "%.2f lei", ride.fareLei), color = SoftWhite, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Text("Valoare ofertă", color = Muted, fontSize = 11.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(String.format(Locale("ro", "RO"), "%+.2f lei", ride.netLei), color = accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("Net estimat", color = Muted, fontSize = 11.sp)
                }
            }
            if (!ride.pickupAddress.isNullOrBlank() || !ride.destinationAddress.isNullOrBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ride.pickupAddress?.takeIf { it.isNotBlank() }?.let {
                        Text("PRELUARE", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text(it, color = SoftWhite, fontSize = 13.sp)
                    }
                    ride.destinationAddress?.takeIf { it.isNotBlank() }?.let {
                        Text("DESTINAȚIE", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text(it, color = SoftWhite, fontSize = 13.sp)
                    }
                }
            }
            HorizontalDivider(color = Color(0xFF303632))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(String.format(Locale("ro", "RO"), "%.1f km total", ride.totalKm), color = Muted, fontSize = 12.sp)
                Text(String.format(Locale("ro", "RO"), "%.2f lei/km", ride.netLeiPerKm), color = SoftWhite, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun SettingsScreen(modifier: Modifier, prefs: android.content.SharedPreferences, context: Context) {
    var consumption by remember { mutableStateOf(prefs.getString("consumption", "7.0") ?: "7.0") }
    var fuel by remember { mutableStateOf(prefs.getString("fuel", "7.50") ?: "7.50") }
    var commissionBolt by remember { mutableStateOf(prefs.getString("commission_bolt", prefs.getString("commission", "0")) ?: "0") }
    var commissionUber by remember { mutableStateOf(prefs.getString("commission_uber", "") ?: "") }
    var otherCost by remember { mutableStateOf(prefs.getString("other_cost", "0") ?: "0") }
    var fleetWeekly by remember { mutableStateOf(prefs.getString("fleet_commission_weekly", "0") ?: "0") }
    var employmentWeekly by remember { mutableStateOf(prefs.getString("employment_weekly", "0") ?: "0") }
    var rentWeekly by remember { mutableStateOf(prefs.getString("rent_weekly", "0") ?: "0") }
    var rentMonthly by remember { mutableStateOf(prefs.getString("rent_monthly", "0") ?: "0") }
    var expectedWeeklyKm by remember { mutableStateOf(prefs.getString("expected_weekly_km", "") ?: "") }
    var minimum by remember { mutableStateOf(prefs.getString("minimum", "2.0") ?: "2.0") }
    var excellent by remember { mutableStateOf(prefs.getString("excellent", "3.0") ?: "3.0") }
    var overlayTimeout by remember { mutableStateOf(prefs.getInt("overlay_timeout_seconds", 15).toString()) }
    var saved by remember { mutableStateOf(false) }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Spacer(Modifier.height(18.dp))
        Text("Setări", color = SoftWhite, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("Configurează costurile reale ale mașinii", color = Muted, fontSize = 13.sp)
        SettingsGroup("Costuri vehicul") {
            SettingField(consumption, { consumption = it; saved = false }, "Consum mediu", "litri / 100 km")
            SettingField(fuel, { fuel = it; saved = false }, "Preț combustibil", "lei / litru")
            SettingField(commissionBolt, { commissionBolt = it; saved = false }, "Comision Bolt", "%")
            SettingField(commissionUber, { commissionUber = it; saved = false }, "Comision Uber (obligatoriu)", "%")
            Text("Introdu comisionul real din contractul/raportul Uber. Dacă rămâne necompletat, ofertele Uber vor apărea ca date incomplete, fără profit inventat.", color = Muted, fontSize = 11.sp)
            SettingField(otherCost, { otherCost = it; saved = false }, "Alte costuri", "lei / km")
        }
        SettingsGroup("Costuri fixe flotă și mașină") {
            SettingField(fleetWeekly, { fleetWeekly = it; saved = false }, "Comision flotă", "lei / săptămână")
            SettingField(employmentWeekly, { employmentWeekly = it; saved = false }, "Contract de muncă", "lei / săptămână")
            SettingField(rentWeekly, { rentWeekly = it; saved = false }, "Chirie auto", "lei / săptămână")
            SettingField(rentMonthly, { rentMonthly = it; saved = false }, "Chirie auto", "lei / lună")
            SettingField(expectedWeeklyKm, { expectedWeeklyKm = it; saved = false }, "Kilometri estimați", "km / săptămână")
            Text("Completează doar varianta de chirie folosită (săptămânală sau lunară). Costurile fixe sunt repartizate pe kilometrii estimați. Dacă ai costuri fixe, kilometrii săptămânali sunt obligatorii pentru un calcul corect.", color = Muted, fontSize = 11.sp)
        }
        SettingsGroup("Afișare overlay") {
            SettingField(overlayTimeout, { overlayTimeout = it.filter(Char::isDigit).take(3); saved = false }, "Închidere automată după", "secunde")
            Text("Alege între 3 și 120 de secunde. Overlay-ul poate fi închis oricând apăsând butonul X.", color = Muted, fontSize = 11.sp)
        }
        SettingsGroup("Praguri de rentabilitate") {
            SettingField(minimum, { minimum = it; saved = false }, "Prag minim", "lei / km")
            SettingField(excellent, { excellent = it; saved = false }, "Prag excelent", "lei / km")
        }
        Button(onClick = {
            prefs.edit().putString("consumption", consumption).putString("fuel", fuel)
                .putString("commission", commissionBolt)
                .putString("commission_bolt", commissionBolt)
                .putString("commission_uber", commissionUber)
                .putBoolean("commission_uber_configured", commissionUber.toDoubleOrNull()?.let { it in 0.0..100.0 } == true)
                .putString("other_cost", otherCost)
                .putString("fleet_commission_weekly", fleetWeekly)
                .putString("employment_weekly", employmentWeekly)
                .putString("rent_weekly", rentWeekly)
                .putString("rent_monthly", rentMonthly)
                .putString("expected_weekly_km", expectedWeeklyKm)
                .putString("minimum", minimum).putString("excellent", excellent)
                .putInt("overlay_timeout_seconds", (overlayTimeout.toIntOrNull() ?: 15).coerceIn(3, 120)).apply()
            saved = true
        }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = BoltGreen, contentColor = Color.Black), shape = RoundedCornerShape(14.dp)) {
            Text("Salvează setările", fontWeight = FontWeight.Bold)
        }
        if (saved) Text("Setările au fost salvate pe telefon.", color = BoltGreen, fontSize = 13.sp)
        SettingsGroup("Permisiuni și monitorizare") {
            OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                Text("Setări accesibilitate", color = SoftWhite)
            }
            OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                Text("Afișare peste alte aplicații", color = SoftWhite)
            }
        }
        Text("Datele ofertelor și setările sunt păstrate local pe dispozitiv. Rezultatele sunt estimări, nu profit contabil.", color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, color = SoftWhite, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun SettingField(value: String, onValueChange: (String) -> Unit, label: String, suffix: String) {
    OutlinedTextField(
        value = value, onValueChange = onValueChange, label = { Text(label) },
        trailingIcon = { Text(suffix, color = Muted, fontSize = 11.sp, modifier = Modifier.padding(end = 8.dp)) },
        singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = BoltGreen, unfocusedBorderColor = Color(0xFF424943),
            focusedLabelColor = BoltGreen, unfocusedLabelColor = Muted,
            focusedTextColor = SoftWhite, unfocusedTextColor = SoftWhite, cursorColor = BoltGreen
        )
    )
}

@Composable
private fun EmptyState(icon: @Composable () -> Unit, title: String, body: String) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            icon()
            Text(title, color = SoftWhite, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(body, color = Muted, fontSize = 13.sp, lineHeight = 19.sp)
        }
    }
}
