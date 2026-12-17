package ro.boltprofit.assistant

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ro.boltprofit.assistant.data.AppDatabase
import ro.boltprofit.assistant.service.BoltAccessibilityService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AppScreen() }
    }
}

@Composable
private fun AppScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(BoltAccessibilityService.PREFS, android.content.Context.MODE_PRIVATE) }
    val rides by AppDatabase.get(context).rideDao().observeAll().collectAsState(initial = emptyList())
    var consumption by remember { mutableStateOf(prefs.getString("consumption", "7.0") ?: "7.0") }
    var fuel by remember { mutableStateOf(prefs.getString("fuel", "7.50") ?: "7.50") }
    var commission by remember { mutableStateOf(prefs.getString("commission", "0") ?: "0") }
    var otherCost by remember { mutableStateOf(prefs.getString("other_cost", "0") ?: "0") }
    var minimum by remember { mutableStateOf(prefs.getString("minimum", "2.0") ?: "2.0") }
    var excellent by remember { mutableStateOf(prefs.getString("excellent", "3.0") ?: "3.0") }
    var saved by remember { mutableStateOf(false) }

    fun persist() {
        prefs.edit()
            .putString("consumption", consumption)
            .putString("fuel", fuel)
            .putString("commission", commission)
            .putString("other_cost", otherCost)
            .putString("minimum", minimum)
            .putString("excellent", excellent)
            .apply()
        saved = true
    }

    val netTotal = rides.sumOf { it.netLei }
    val dateFormat = remember { SimpleDateFormat("dd.MM HH:mm", Locale("ro", "RO")) }

    MaterialTheme(colorScheme = darkColorScheme(primary = androidx.compose.ui.graphics.Color(0xFF16A36A))) {
        Scaffold { padding ->
            Column(
                Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text("Bolt Profit Assistant", style = MaterialTheme.typography.headlineMedium)
                Text("Analiză locală a ofertelor Bolt Driver", style = MaterialTheme.typography.bodyMedium)
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Statistici salvate", style = MaterialTheme.typography.titleLarge)
                        Text("Oferte analizate: ${rides.size}")
                        Text("Net estimat cumulat: ${String.format(Locale("ro", "RO"), "%.2f lei", netTotal)}")
                    }
                }
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Costuri și praguri", style = MaterialTheme.typography.titleLarge)
                        OutlinedTextField(consumption, { consumption = it; saved = false }, label = { Text("Consum (l/100 km)") }, singleLine = true)
                        OutlinedTextField(fuel, { fuel = it; saved = false }, label = { Text("Preț combustibil (lei/l)") }, singleLine = true)
                        OutlinedTextField(commission, { commission = it; saved = false }, label = { Text("Comision platformă (%)") }, singleLine = true)
                        OutlinedTextField(otherCost, { otherCost = it; saved = false }, label = { Text("Alte costuri (lei/km)") }, singleLine = true)
                        OutlinedTextField(minimum, { minimum = it; saved = false }, label = { Text("Prag minim net (lei/km)") }, singleLine = true)
                        OutlinedTextField(excellent, { excellent = it; saved = false }, label = { Text("Prag excelent net (lei/km)") }, singleLine = true)
                        Button(onClick = { persist() }, modifier = Modifier.fillMaxWidth()) { Text("Salvează setările") }
                        if (saved) Text("Setările au fost salvate pe acest telefon.", color = MaterialTheme.colorScheme.primary)
                    }
                }
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Activare monitorizare", style = MaterialTheme.typography.titleLarge)
                        Text("1. Activează serviciul Bolt Profit Assistant în Accesibilitate.\n2. Permite afișarea peste alte aplicații.\n3. Deschide Bolt Driver și așteaptă o ofertă.")
                        Button(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Deschide setările de accesibilitate")
                        }
                        OutlinedButton(onClick = {
                            context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                        }, modifier = Modifier.fillMaxWidth()) { Text("Permite afișarea peste alte aplicații") }
                    }
                }
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Istoric oferte", style = MaterialTheme.typography.titleLarge)
                        if (rides.isEmpty()) Text("Nu există încă oferte analizate.")
                        rides.take(30).forEach { ride ->
                            HorizontalDivider()
                            Text("${dateFormat.format(Date(ride.createdAt))}  •  ${String.format(Locale("ro", "RO"), "%.2f lei", ride.fareLei)}")
                            Text("${String.format(Locale("ro", "RO"), "%.2f km", ride.totalKm)}  •  ${String.format(Locale("ro", "RO"), "%.2f lei/km", ride.netLeiPerKm)}  •  ${ride.verdict}")
                        }
                    }
                }
                Text(
                    "Captura de ecran este procesată local pe dispozitiv pentru recunoașterea textului. Aplicația nu acceptă sau respinge curse și nu apasă butoane în Bolt.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}