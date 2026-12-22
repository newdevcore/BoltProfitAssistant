package ro.boltprofit.assistant

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import kotlinx.coroutines.flow.Flow
import ro.boltprofit.assistant.core.RideInsights
import ro.boltprofit.assistant.data.AppDatabase
import ro.boltprofit.assistant.data.HotspotSampleEntity
import ro.boltprofit.assistant.data.RideRecord
import ro.boltprofit.assistant.incident.IncidentVaultManager
import ro.boltprofit.assistant.launcher.RidePulseIntents
import ro.boltprofit.assistant.radar.HotspotEngine
import ro.boltprofit.assistant.radar.HotspotSample
import ro.boltprofit.assistant.service.BoltAccessibilityService
import ro.boltprofit.assistant.service.IncidentAudioService
import ro.boltprofit.assistant.service.IncidentVideoService
import ro.boltprofit.assistant.service.LocationTelemetryService
import ro.boltprofit.assistant.service.OfferOverlay
import ro.boltprofit.assistant.state.RidePulsePhase
import ro.boltprofit.assistant.state.RidePulseState
import ro.boltprofit.assistant.widget.RidePulseWidgetProvider
import java.util.Locale

class RidePulseDashboardActivity : ComponentActivity() {
    private val requestPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true || result[Manifest.permission.ACCESS_COARSE_LOCATION] == true) {
            startLocationService()
        }
    }
    private val requestAudioPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startAudioService() else toast("Permisiunea pentru microfon a fost refuzată.")
    }
    private val screenCapture = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val service = Intent(this, IncidentVideoService::class.java).apply {
                action = IncidentVideoService.ACTION_START
                putExtra(IncidentVideoService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(IncidentVideoService.EXTRA_DATA, result.data)
            }
            ContextCompat.startForegroundService(this, service)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        RidePulseState.initialize(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                DashboardContent(this)
            }
        }
        handleWidgetAction(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWidgetAction(intent)
    }

    override fun onResume() {
        super.onResume()
        RidePulseWidgetProvider.updateAll(this)
    }

    private fun handleWidgetAction(intent: Intent?) {
        when (intent?.action) {
            ACTION_OPEN_UBER -> RidePulseIntents.launch(this, RidePulseIntents.UBER)
            ACTION_OPEN_BOLT -> RidePulseIntents.launch(this, RidePulseIntents.BOLT)
            ACTION_OPEN_WAZE -> RidePulseIntents.launch(this, RidePulseIntents.WAZE)
        }
    }

    private fun startLocationService() {
        if (!hasLocationPermission()) return
        ContextCompat.startForegroundService(this, Intent(this, LocationTelemetryService::class.java))
        toast("Monitorizarea GPS a pornit.")
    }

    private fun stopLocationService() {
        startService(Intent(this, LocationTelemetryService::class.java).setAction(LocationTelemetryService.ACTION_STOP))
        toast("Monitorizarea GPS a fost oprită.")
    }

    private fun finishShift() {
        RidePulseState.setPhase(RidePulsePhase.OFF_SHIFT)
        stopLocationService()
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun requestLocation() {
        if (hasLocationPermission()) startLocationService()
        else requestPermissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    private fun startAudio() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            startAudioService()
        } else {
            requestAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startAudioService() {
        ContextCompat.startForegroundService(this, Intent(this, IncidentAudioService::class.java).setAction(IncidentAudioService.ACTION_START))
    }

    private fun startScreenCapture() {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCapture.launch(manager.createScreenCaptureIntent())
    }

    private fun shareLatestIncident() {
        val directory = IncidentVaultManager.latestIncidentDirectory(this)
        if (directory == null) {
            toast("Nu există încă dovezi salvate.")
            return
        }
        val uri = IncidentVaultManager.shareBundle(this, directory)
        if (uri == null) {
            toast("Dosarul incidentului nu a putut fi arhivat.")
            return
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, "Partajează dovezile RidePulse"))
    }

    private fun captureIncidentMetadata() {
        if (!hasLocationPermission()) {
            requestLocation()
            return
        }
        LocationServices.getFusedLocationProviderClient(this).lastLocation
            .addOnSuccessListener { location ->
                val snapshot = RidePulseState.snapshot.value
                val file = IncidentVaultManager.saveMetadata(this, location, snapshot.phase.name, snapshot.activeProvider)
                toast("Metadatele incidentului au fost salvate: ${file.name}")
            }
            .addOnFailureListener { toast("Nu am putut citi ultima poziție GPS.") }
    }

    private fun openAccessibilitySettings() =
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    private fun openOverlaySettings() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } else toast("Permisiunea de suprapunere este deja activă.")
    }

    private fun enablePrivacyMode() {
        RidePulseState.setPhase(RidePulsePhase.PRIVACY_LOCKED)
        OfferOverlay.hide(this)
        startService(Intent(this, LocationTelemetryService::class.java).setAction(LocationTelemetryService.ACTION_STOP))
        toast("Mod confidențial activ. GPS-ul și overlay-ul au fost oprite; notificările terțe nu sunt ascunse automat de Android.")
    }

    private fun copyQuickReply(message: String) {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Răspuns rapid", message))
        toast("Mesaj copiat. Îl poți lipi în aplicația de transport.")
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    companion object {
        const val ACTION_OPEN_UBER = "ro.boltprofit.assistant.widget.OPEN_UBER"
        const val ACTION_OPEN_BOLT = "ro.boltprofit.assistant.widget.OPEN_BOLT"
        const val ACTION_OPEN_WAZE = "ro.boltprofit.assistant.widget.OPEN_WAZE"
    }

    @Composable
    private fun DashboardContent(activity: RidePulseDashboardActivity) {
        val snapshot by RidePulseState.snapshot.collectAsState()
        val ridesFlow: Flow<List<RideRecord>> = remember { AppDatabase.get(activity).rideDao().observeAll() }
        val rides by ridesFlow.collectAsState(initial = emptyList())
        val hotspotFlow: Flow<List<HotspotSampleEntity>> = remember { AppDatabase.get(activity).rideDao().observeHotspotSamples() }
        val hotspotSamples by hotspotFlow.collectAsState(initial = emptyList())
        var showCosts by remember { mutableStateOf(false) }
        var showHistory by remember { mutableStateOf(false) }

        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("RidePulse", style = MaterialTheme.typography.headlineLarge)
                Text("Asistent pentru șoferi Uber și Bolt", style = MaterialTheme.typography.bodyMedium)
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Stare cursă", style = MaterialTheme.typography.titleLarge)
                        Text(phaseLabel(snapshot.phase), style = MaterialTheme.typography.headlineSmall)
                        Text("Platformă activă: ${snapshot.activeProvider ?: "—"}")
                        Text(String.format(Locale("ro", "RO"), "%.1f km plătiți  •  %.1f km în gol", snapshot.paidKmToday, snapshot.deadheadKmToday))
                        Text(String.format(Locale("ro", "RO"), "%.2f lei valoare oferte acceptate  •  %.2f lei combustibil estimat", snapshot.grossEarningsLei, snapshot.fuelCostLei))
                        Text(String.format(Locale("ro", "RO"), "Oferte acceptate minus combustibil: %.2f lei (estimativ)", snapshot.netBeforeTaxLei))
                        if (snapshot.needsOfflineProvider != null) {
                            Text("Comutare asistată: deschide ${snapshot.needsOfflineProvider} și setează manual statusul Offline.")
                            Button(onClick = {
                                val pkg = if (snapshot.needsOfflineProvider == "UBER") RidePulseIntents.UBER else RidePulseIntents.BOLT
                                RidePulseIntents.launch(activity, pkg)
                                RidePulseState.clearOfflineReminder()
                            }) { Text("Deschide ${snapshot.needsOfflineProvider}") }
                        }
                    }
                }

                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Aplicații și navigație", style = MaterialTheme.typography.titleLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { RidePulseIntents.launch(activity, RidePulseIntents.UBER) }) { Text("Uber") }
                            Button(onClick = { RidePulseIntents.launch(activity, RidePulseIntents.BOLT) }) { Text("Bolt") }
                            Button(onClick = { RidePulseIntents.launch(activity, RidePulseIntents.WAZE) }) { Text("Waze") }
                        }
                        OutlinedButton(onClick = {
                            if (!RidePulseIntents.launchUberBoltSplit(activity)) activity.toast("Nu am putut porni Uber + Bolt în split-screen.")
                        }, modifier = Modifier.fillMaxWidth()) { Text("Uber + Bolt • stânga / dreapta") }
                        OutlinedButton(onClick = {
                            if (!RidePulseIntents.launchUberWazeSplit(activity)) activity.toast("Nu am putut porni Uber + Waze în split-screen.")
                        }, modifier = Modifier.fillMaxWidth()) { Text("Uber + Waze • split-screen") }
                        OutlinedButton(onClick = {
                            if (!RidePulseIntents.launchBoltWazeSplit(activity)) activity.toast("Nu am putut porni Bolt + Waze în split-screen.")
                        }, modifier = Modifier.fillMaxWidth()) { Text("Bolt + Waze • split-screen") }
                        OutlinedButton(onClick = {
                            when (RidePulseIntents.launchTripleTiling(activity)) {
                                RidePulseIntents.TripleTilingResult.LAUNCHED ->
                                    activity.toast("Am trimis cele trei ferestre către Android. Aranjarea depinde de suportul freeform al sistemului și al aplicațiilor.")
                                RidePulseIntents.TripleTilingResult.FREEFORM_DISABLED ->
                                    activity.toast("Tiling-ul în 3 ferestre necesită Freeform windows activat în Opțiunile pentru dezvoltatori. Split-screen-ul Android standard acceptă doar 2 aplicații.")
                                RidePulseIntents.TripleTilingResult.APP_MISSING ->
                                    activity.toast("Instalează Uber Driver, Bolt Driver și Waze înainte de a folosi acest preset.")
                                RidePulseIntents.TripleTilingResult.FAILED ->
                                    activity.toast("Android sau una dintre aplicații a refuzat lansarea în ferestre redimensionabile.")
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text("Uber + Bolt sus • Waze jos (3 ferestre)") }
                    }
                }

                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Control cursă", style = MaterialTheme.typography.titleLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { RidePulseState.setPhase(RidePulsePhase.IDLE_MULTI_APP) }) { Text("Disponibil") }
                            OutlinedButton(onClick = { RidePulseState.setPhase(RidePulsePhase.PICKUP_EN_ROUTE) }) { Text("Preluare") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { RidePulseState.setPhase(RidePulsePhase.ON_TRIP_PAID) }) { Text("Cursă plătită") }
                            OutlinedButton(onClick = { RidePulseState.setPhase(RidePulsePhase.DEADHEAD_RETURN) }) { Text("În gol") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { activity.finishShift() }) { Text("Încheie tura") }
                            OutlinedButton(onClick = { activity.enablePrivacyMode() }) { Text("Mod confidențial") }
                        }
                        Button(onClick = { activity.requestLocation() }, modifier = Modifier.fillMaxWidth()) {
                            Text("Pornește monitorizarea GPS")
                        }
                        OutlinedButton(onClick = { activity.stopLocationService() }, modifier = Modifier.fillMaxWidth()) {
                            Text("Oprește monitorizarea GPS")
                        }
                    }
                }

                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Permisiuni și asistență", style = MaterialTheme.typography.titleLarge)
                        OutlinedButton(onClick = { activity.openAccessibilitySettings() }, modifier = Modifier.fillMaxWidth()) {
                            Text("Activează detectarea ofertelor Uber/Bolt")
                        }
                        OutlinedButton(onClick = { activity.openOverlaySettings() }, modifier = Modifier.fillMaxWidth()) {
                            Text("Permite overlay-ul de rentabilitate")
                        }
                        OutlinedButton(onClick = { showCosts = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("Setări combustibil și comisioane")
                        }
                    }
                }

                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Mesaje rapide", style = MaterialTheme.typography.titleLarge)
                        Text("Mesajele sunt copiate în clipboard; nu sunt trimise automat.")
                        OutlinedButton(onClick = { activity.copyQuickReply("Bună ziua! Ajung la punctul de preluare în câteva minute.") }, modifier = Modifier.fillMaxWidth()) { Text("Ajung în câteva minute") }
                        OutlinedButton(onClick = { activity.copyQuickReply("Sunt la punctul de preluare. Vă rog să verificați locația.") }, modifier = Modifier.fillMaxWidth()) { Text("Sunt la punctul de preluare") }
                        OutlinedButton(onClick = { activity.copyQuickReply("Traficul este aglomerat. Vă țin la curent cu timpul estimat.") }, modifier = Modifier.fillMaxWidth()) { Text("Trafic aglomerat") }
                    }
                }

                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Dovezi incident", style = MaterialTheme.typography.titleLarge)
                        Button(onClick = { activity.captureIncidentMetadata() }, modifier = Modifier.fillMaxWidth()) { Text("Salvează poziția și metadatele") }
                        OutlinedButton(onClick = { activity.startAudio() }, modifier = Modifier.fillMaxWidth()) { Text("Pornește înregistrarea audio") }
                        OutlinedButton(onClick = {
                            ContextCompat.startForegroundService(activity, Intent(activity, IncidentAudioService::class.java).setAction(IncidentAudioService.ACTION_STOP))
                        }, modifier = Modifier.fillMaxWidth()) { Text("Oprește înregistrarea audio") }
                        OutlinedButton(onClick = { activity.startScreenCapture() }, modifier = Modifier.fillMaxWidth()) { Text("Înregistrează ecranul (video)") }
                        OutlinedButton(onClick = {
                            ContextCompat.startForegroundService(activity, Intent(activity, IncidentVideoService::class.java).setAction(IncidentVideoService.ACTION_STOP))
                        }, modifier = Modifier.fillMaxWidth()) { Text("Oprește video") }
                        OutlinedButton(onClick = {
                            activity.sendBroadcast(Intent(BoltAccessibilityService.ACTION_CAPTURE_INCIDENT_SCREENSHOT).setPackage(activity.packageName))
                            activity.toast("Cerere de captură trimisă serviciului Accessibility. Verifică dacă permisiunea este activă.")
                        }, modifier = Modifier.fillMaxWidth()) { Text("Salvează screenshot incident") }
                        OutlinedButton(onClick = { activity.shareLatestIncident() }, modifier = Modifier.fillMaxWidth()) { Text("Partajează dovezile salvate") }
                    }
                }

                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Zone și recomandări", style = MaterialTheme.typography.titleLarge)
                        Text("Zonele folosesc randamentul estimat al ofertelor acceptate, nu încasări GPS reale.", style = MaterialTheme.typography.bodySmall)
                        val hotspots = remember(hotspotSamples) {
                            HotspotEngine.compute(hotspotSamples.map {
                                HotspotSample(it.latitude, it.longitude, it.timestamp, it.valueLeiPerKm)
                            })
                        }
                        if (hotspots.isEmpty()) Text("Nu există încă suficiente eșantioane GPS din curse plătite. Sunt necesare cel puțin 3 observații în aceeași celulă orară.")
                        hotspots.take(5).forEach { Text("• ${HotspotEngine.label(it)}") }
                        RideInsights.recommendations(rides).take(4).forEach {
                            Text("${it.title}: ${it.message}")
                            Text(it.evidence, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Istoric oferte", style = MaterialTheme.typography.titleLarge)
                        Text("${rides.size} oferte salvate")
                        OutlinedButton(onClick = { showHistory = !showHistory }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (showHistory) "Ascunde istoricul" else "Arată ultimele oferte")
                        }
                        if (showHistory) rides.take(20).forEach { ride ->
                            Text(String.format(Locale("ro", "RO"), "%s • %.2f lei • %.1f km • %.2f lei/km • %s",
                                ride.platform, ride.fareLei, ride.totalKm, ride.netLeiPerKm, ride.decisionStatus))
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }

        if (showCosts) CostSettingsDialog(activity) { showCosts = false }
    }

    @Composable
    private fun CostSettingsDialog(activity: RidePulseDashboardActivity, onDismiss: () -> Unit) {
        val prefs = remember { activity.getSharedPreferences(BoltAccessibilityService.PREFS, MODE_PRIVATE) }
        var consumption by remember { mutableStateOf(prefs.getString("consumption", "7.0") ?: "7.0") }
        var fuel by remember { mutableStateOf(prefs.getString("fuel", "7.50") ?: "7.50") }
        var commissionBolt by remember { mutableStateOf(prefs.getString("commission_bolt", "0") ?: "0") }
        var other by remember { mutableStateOf(prefs.getString("other_cost", "0") ?: "0") }
        var minimum by remember { mutableStateOf(prefs.getString("minimum", "2.0") ?: "2.0") }
        var excellent by remember { mutableStateOf(prefs.getString("excellent", "3.0") ?: "3.0") }
        var weeklyKm by remember { mutableStateOf(prefs.getString("expected_weekly_km", "0") ?: "0") }
        var rentWeekly by remember { mutableStateOf(prefs.getString("rent_weekly", "0") ?: "0") }
        var rentMonthly by remember { mutableStateOf(prefs.getString("rent_monthly", "0") ?: "0") }
        var fleet by remember { mutableStateOf(prefs.getString("fleet_commission_weekly", "0") ?: "0") }
        var employment by remember { mutableStateOf(prefs.getString("employment_weekly", "0") ?: "0") }
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Costuri și praguri") },
            text = {
                Column(Modifier.height(440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CostField("Consum (l/100 km)", consumption) { consumption = it }
                    CostField("Preț combustibil (lei/l)", fuel) { fuel = it }
                    CostField("Comision Bolt (%)", commissionBolt) { commissionBolt = it }
                    CostField("Alte costuri (lei/km)", other) { other = it }
                    CostField("Prag minim (lei/km)", minimum) { minimum = it }
                    CostField("Prag excelent (lei/km)", excellent) { excellent = it }
                    CostField("Km estimați / săptămână", weeklyKm) { weeklyKm = it }
                    CostField("Chirie săptămânală (lei)", rentWeekly) { rentWeekly = it }
                    CostField("Chirie lunară (lei)", rentMonthly) { rentMonthly = it }
                    CostField("Comision flotă / săptămână (lei)", fleet) { fleet = it }
                    CostField("Contract / săptămână (lei)", employment) { employment = it }
                }
            },
            confirmButton = {
                Button(onClick = {
                    prefs.edit()
                        .putString("consumption", consumption)
                        .putString("fuel", fuel)
                        .putString("commission_bolt", commissionBolt)
                        .putString("other_cost", other)
                        .putString("minimum", minimum)
                        .putString("excellent", excellent)
                        .putString("expected_weekly_km", weeklyKm)
                        .putString("rent_weekly", rentWeekly)
                        .putString("rent_monthly", rentMonthly)
                        .putString("fleet_commission_weekly", fleet)
                        .putString("employment_weekly", employment)
                        .apply()
                    onDismiss()
                }) { Text("Salvează") }
            },
            dismissButton = { OutlinedButton(onClick = onDismiss) { Text("Anulează") } }
        )
    }

    @Composable
    private fun CostField(label: String, value: String, onChange: (String) -> Unit) {
        OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    }

    private fun phaseLabel(phase: RidePulsePhase): String = when (phase) {
        RidePulsePhase.OFF_SHIFT -> "În afara programului"
        RidePulsePhase.IDLE_MULTI_APP -> "Disponibil pe platforme"
        RidePulsePhase.PICKUP_EN_ROUTE -> "În drum spre pasager"
        RidePulsePhase.ON_TRIP_PAID -> "Cursă plătită activă"
        RidePulsePhase.DEADHEAD_RETURN -> "Deplasare fără pasager"
        RidePulsePhase.PRIVACY_LOCKED -> "Mod confidențial"
    }
}
