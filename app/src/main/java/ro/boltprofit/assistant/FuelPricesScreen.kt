package ro.boltprofit.assistant

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ro.boltprofit.assistant.data.fuel.FuelPricesRepository
import ro.boltprofit.assistant.data.fuel.FuelStation
import ro.boltprofit.assistant.data.fuel.FuelType
import ro.boltprofit.assistant.data.fuel.FuelPriceReport
import com.google.firebase.firestore.ListenerRegistration
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun FuelPricesScreen() {
    val repository = remember { FuelPricesRepository() }
    val scope = rememberCoroutineScope()
    var signedIn by remember { mutableStateOf(repository.currentUserId() != null) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var registerMode by remember { mutableStateOf(false) }
    var stations by remember { mutableStateOf(emptyList<FuelStation>()) }
    var reports by remember { mutableStateOf(emptyList<FuelPriceReport>()) }
    var selectedFuel by remember { mutableStateOf(FuelType.GASOLINE_95) }
    var selectedStation by remember { mutableStateOf<FuelStation?>(null) }
    var price by remember { mutableStateOf("") }
    var showAddStation by remember { mutableStateOf(false) }
    var stationName by remember { mutableStateOf("") }
    var stationBrand by remember { mutableStateOf("") }
    var stationAddress by remember { mutableStateOf("") }
    var stationLat by remember { mutableStateOf("") }
    var stationLon by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    DisposableEffect(signedIn) {
        var stationListener: ListenerRegistration? = null
        var priceListener: ListenerRegistration? = null
        if (signedIn) {
            stationListener = repository.observeStations({ stations = it }, { message = it.localizedMessage ?: "Eroare la încărcarea stațiilor." })
            priceListener = repository.observeLatestPrices({ reports = it }, { message = it.localizedMessage ?: "Eroare la încărcarea prețurilor." })
        } else {
            stations = emptyList()
            reports = emptyList()
        }
        onDispose { stationListener?.remove(); priceListener?.remove() }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Prețuri carburant", style = MaterialTheme.typography.headlineSmall)
        Text("Prețuri raportate de comunitatea RidePulse. Verifică data ultimei actualizări înainte de alimentare.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!signedIn) {
            OutlinedTextField(email, { email = it }, label = { Text("Email") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(password, { password = it }, label = { Text("Parolă (minim 6 caractere)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Button(
                enabled = !busy && email.isNotBlank() && password.length >= 6,
                onClick = {
                    busy = true
                    scope.launch {
                        try {
                            if (registerMode) repository.register(email, password) else repository.signIn(email, password)
                            signedIn = true
                            message = "Autentificare reușită."
                        } catch (e: Exception) { message = e.localizedMessage ?: "Autentificarea a eșuat." }
                        busy = false
                    }
                }, modifier = Modifier.fillMaxWidth()
            ) { Text(if (busy) "Se conectează…" else if (registerMode) "Creează cont" else "Autentificare") }
            TextButton(onClick = { registerMode = !registerMode }) {
                Text(if (registerMode) "Am deja cont – autentificare" else "Nu am cont – creează unul")
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Conectat la comunitate", color = MaterialTheme.colorScheme.primary)
                TextButton(onClick = { repository.signOut(); signedIn = false }) { Text("Deconectare") }
            }
            Text("Tip carburant", style = MaterialTheme.typography.titleMedium)
            var fuelMenu by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { fuelMenu = true }) { Text(selectedFuel.label + "  ▾") }
                DropdownMenu(expanded = fuelMenu, onDismissRequest = { fuelMenu = false }) {
                    FuelType.values().forEach { type ->
                        DropdownMenuItem(text = { Text(type.label) }, onClick = { selectedFuel = type; fuelMenu = false })
                    }
                }
            }
            Text("Stații și prețuri", style = MaterialTheme.typography.titleMedium)
            if (stations.isEmpty()) Text("Nu există încă stații. Adaugă prima stație.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            stations.forEach { station ->
                val latest = reports.firstOrNull { it.stationId == station.id && it.fuelType == selectedFuel.name }
                Card(Modifier.fillMaxWidth().clickable { selectedStation = station }, colors = CardDefaults.cardColors(containerColor = if (selectedStation?.id == station.id) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(station.name, style = MaterialTheme.typography.titleMedium)
                        if (station.brand.isNotBlank()) Text(station.brand, style = MaterialTheme.typography.bodySmall)
                        Text(station.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(if (latest == null) "Fără preț raportat pentru ${selectedFuel.label}" else String.format(Locale("ro","RO"), "%.3f lei/%s", latest.pricePerUnit, latest.unit), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                        if (latest?.reportedAt != null) Text("Actualizat: " + SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("ro","RO")).format(latest.reportedAt.toDate()), style = MaterialTheme.typography.labelSmall)
                        Text(if (selectedStation?.id == station.id) "Selectată pentru raportare" else "Atinge pentru selectare", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            OutlinedButton(onClick = { showAddStation = true }, modifier = Modifier.fillMaxWidth()) { Text("＋ Adaugă stație") }
            if (selectedStation != null) {
                HorizontalDivider()
                Text("Raportează preț – ${selectedStation!!.name}", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(price, { price = it }, label = { Text(if (selectedFuel == FuelType.ELECTRIC) "Preț lei/kWh" else "Preț lei/litru") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Button(enabled = price.replace(',', '.').toDoubleOrNull()?.let { it in 0.01..20.0 } == true, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            repository.reportPrice(selectedStation!!, selectedFuel, price.replace(',', '.').toDouble())
                            price = ""
                            message = "Prețul a fost raportat."
                        } catch (e: Exception) { message = e.localizedMessage ?: "Raportarea a eșuat." }
                        busy = false
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "Se salvează…" else "Trimite prețul") }
            }
        }
        if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
    }

    if (showAddStation) {
        AlertDialog(
            onDismissRequest = { showAddStation = false },
            title = { Text("Adaugă stație") },
            text = {
                Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(stationName, { stationName = it }, label = { Text("Nume stație *") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(stationBrand, { stationBrand = it }, label = { Text("Brand") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(stationAddress, { stationAddress = it }, label = { Text("Adresă completă *") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(stationLat, { stationLat = it }, label = { Text("Latitudine GPS") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(stationLon, { stationLon = it }, label = { Text("Longitudine GPS") }, modifier = Modifier.fillMaxWidth())
                    Text("Coordonatele GPS sunt necesare pentru hartă.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                Button(enabled = stationName.isNotBlank() && stationAddress.isNotBlank() && stationLat.toDoubleOrNull()?.let { it in -90.0..90.0 } == true && stationLon.toDoubleOrNull()?.let { it in -180.0..180.0 } == true && !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            repository.addStation(stationName, stationBrand, stationAddress, stationLat.toDouble(), stationLon.toDouble())
                            stationName = ""; stationBrand = ""; stationAddress = ""; stationLat = ""; stationLon = ""
                            showAddStation = false
                            message = "Stația a fost adăugată."
                        } catch (e: Exception) { message = e.localizedMessage ?: "Nu am putut adăuga stația." }
                        busy = false
                    }
                }) { Text("Salvează") }
            },
            dismissButton = { TextButton(onClick = { showAddStation = false }) { Text("Anulează") } }
        )
    }
}
