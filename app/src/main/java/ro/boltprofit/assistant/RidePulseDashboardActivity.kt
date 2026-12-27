package ro.boltprofit.assistant

import android.Manifest
import android.app.Activity
import android.content.ComponentName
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
import androidx.lifecycle.lifecycleScope
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocalTaxi
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewWeek
import androidx.compose.material.icons.filled.Visibility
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import ro.boltprofit.assistant.core.RideInsights
import ro.boltprofit.assistant.data.AppDatabase
import ro.boltprofit.assistant.data.HotspotSampleEntity
import ro.boltprofit.assistant.data.RideRecord
import ro.boltprofit.assistant.data.TripRecorderSessionEntity
import ro.boltprofit.assistant.incident.IncidentVaultManager
import ro.boltprofit.assistant.launcher.RidePulseIntents
import ro.boltprofit.assistant.radar.HotspotEngine
import ro.boltprofit.assistant.radar.HotspotSample
import ro.boltprofit.assistant.service.BoltAccessibilityService
import ro.boltprofit.assistant.service.IncidentAudioService
import ro.boltprofit.assistant.service.IncidentVideoService
import ro.boltprofit.assistant.service.LocationTelemetryService
import ro.boltprofit.assistant.service.TripRecorderService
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
    private val offerCaptureConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val service = Intent(this, ro.boltprofit.assistant.service.RidePulseCaptureService::class.java).apply {
                action = ro.boltprofit.assistant.service.RidePulseCaptureService.ACTION_START
                putExtra(ro.boltprofit.assistant.service.RidePulseCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ro.boltprofit.assistant.service.RidePulseCaptureService.EXTRA_DATA, result.data)
            }
            try {
                ContextCompat.startForegroundService(this, service)
                beginShiftAfterCaptureConsent()
            } catch (error: Exception) {
                toast("Nu am putut porni capturarea OCR: ${error.message ?: "eroare Android"}")
            }
        } else {
            toast("Capturarea ecranului este necesară pentru detectarea ofertelor când Bolt/Uber nu sunt în prim-plan.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        RidePulseState.initialize(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                var showCostSettings by remember { mutableStateOf(false) }
                val hotspotSamples = AppDatabase.get(this@RidePulseDashboardActivity)
                    .rideDao().observeHotspotSamples().collectAsState(initial = emptyList()).value
                val hotspotInsights = remember(hotspotSamples) {
                    HotspotEngine.compute(hotspotSamples.map {
                        HotspotSample(it.latitude, it.longitude, it.timestamp, it.valueLeiPerKm)
                    })
                }
                CleanRidePulseHome(
                    snapshot = RidePulseState.snapshot.collectAsState().value,
                    onStartShift = { startShiftWithPermissionChecks() },
                    onStopShift = { finishShift() },
                    onUber = { RidePulseIntents.launch(this, RidePulseIntents.UBER) },
                    onBolt = { RidePulseIntents.launch(this, RidePulseIntents.BOLT) },
                    onWaze = { RidePulseIntents.launch(this, RidePulseIntents.WAZE) },
                    onTripRecorder = { armTripRecorderAfterConsent() },
                    onPrivacy = { enablePrivacyMode() },
                    onSettings = { showCostSettings = true },
                    onOfferDetectionSettings = { openAccessibilitySettings() },
                    onHistory = { toast("Istoricul detaliat este disponibil în următoarea secțiune de activitate.") },
                    hotspotInsights = hotspotInsights,
                    onHotspotNavigate = { lat, lon -> openHotspotOnMap(lat, lon) }
                )
                if (showCostSettings) {
                    CostSettingsDialog(this@RidePulseDashboardActivity) { showCostSettings = false }
                }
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

    private fun openHotspotOnMap(latitude: Double, longitude: Double) {
        val uri = Uri.parse("geo:$latitude,$longitude?q=$latitude,$longitude(RidePulse%20-%20randament%20observat)")
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: Exception) {
            toast("Nu există o aplicație de hărți disponibilă.")
        }
    }

    private fun handleWidgetAction(intent: Intent?) {
        when (intent?.action) {
            ACTION_OPEN_UBER -> RidePulseIntents.launch(this, RidePulseIntents.UBER)
            ACTION_OPEN_BOLT -> RidePulseIntents.launch(this, RidePulseIntents.BOLT)
            ACTION_OPEN_WAZE -> RidePulseIntents.launch(this, RidePulseIntents.WAZE)
        }
    }

    private fun armTripRecorderAfterConsent() {
        val required = arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.ACCESS_FINE_LOCATION)
        val missing = required.filter {
            ContextCompat.checkSelfPermission(this, it) != android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            requestTripRecorderPermissions.launch(missing.toTypedArray())
            return
        }
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                val dao = AppDatabase.get(this@RidePulseDashboardActivity).rideDao()
                val ride = dao.latestAcceptedRide(System.currentTimeMillis() - 4 * 60 * 60 * 1000L) ?: return@withContext null
                val pickup = ride.pickupAddress?.takeIf { it.isNotBlank() } ?: return@withContext null
                val destination = ride.destinationAddress?.takeIf { it.isNotBlank() } ?: return@withContext null
                if (dao.getTripSessionForRide(ride.id) != null) return@withContext null
                val now = System.currentTimeMillis()
                val sessionId = dao.insertTripSession(
                    TripRecorderSessionEntity(
                        rideRecordId = ride.id,
                        tripCode = "PENDING",
                        platform = ride.platform,
                        pickupAddress = pickup,
                        destinationAddress = destination,
                        consentConfirmedAt = now
                    )
                )
                val code = "RP-" + java.text.SimpleDateFormat("yyyyMMdd", Locale.US).format(java.util.Date(now)) +
                    "-" + sessionId.toString().padStart(4, '0')
                dao.setTripCode(sessionId, code)
                Triple(sessionId, pickup, destination) to code
            }
            if (result == null) {
                toast("Nu există o cursă acceptată cu adrese OCR pentru preluare și destinație. Verifică oferta recunoscută.")
                return@launch
            }
            val (session, code) = result
            val start = Intent(this@RidePulseDashboardActivity, TripRecorderService::class.java).apply {
                action = TripRecorderService.ACTION_ARM
                putExtra(TripRecorderService.EXTRA_SESSION_ID, session.first)
                putExtra(TripRecorderService.EXTRA_PICKUP_ADDRESS, session.second)
                putExtra(TripRecorderService.EXTRA_DESTINATION_ADDRESS, session.third)
            }
            try {
                ContextCompat.startForegroundService(this@RidePulseDashboardActivity, start)
                toast("Trip Recorder armat: $code. Audio începe doar la sosirea GPS la preluare.")
            } catch (error: Exception) {
                toast("Nu am putut porni Trip Recorder: ${error.message ?: "eroare Android"}")
            }
        }
    }

    private val requestTripRecorderPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val audio = result[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val location = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (audio && location) armTripRecorderAfterConsent()
        else toast("Trip Recorder necesită permisiuni pentru microfon și locație precisă.")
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
        startService(
            Intent(this, ro.boltprofit.assistant.service.RidePulseCaptureService::class.java)
                .setAction(ro.boltprofit.assistant.service.RidePulseCaptureService.ACTION_STOP)
        )
        OfferOverlay.hide(this)
        toast("Monitorizarea ofertelor RidePulse a fost oprită.")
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

    private fun isOfferAccessibilityEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        val expected = ComponentName(this, BoltAccessibilityService::class.java)
        return enabled.split(':').any { entry ->
            ComponentName.unflattenFromString(entry) == expected
        }
    }

    /** Do not start a shift silently when the two permissions required for offer HUD are missing. */
    private fun startShiftWithPermissionChecks() {
        if (!isOfferAccessibilityEnabled()) {
            toast("Activează RidePulse în Accesibilitate pentru a detecta ofertele Uber și Bolt.")
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            toast("Permite RidePulse să se afișeze peste alte aplicații pentru a vedea overlay-ul ofertelor.")
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
            return
        }
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        offerCaptureConsent.launch(manager.createScreenCaptureIntent())
    }

    private fun beginShiftAfterCaptureConsent() {
        RidePulseState.setPhase(RidePulsePhase.IDLE_MULTI_APP)
        requestLocation()
        toast("RidePulse monitorizează ofertele directe Uber și Bolt prin OCR.")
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

    private fun loadQuickMessages(): List<String> {
        val raw = getSharedPreferences("ridepulse_quick_messages", MODE_PRIVATE)
            .getString("messages", null)
        return raw?.replace("\\n", "\n")?.split("\n")?.map { it.trim() }?.filter { it.isNotEmpty() }
            ?: listOf(
                "Bună ziua! Ajung la punctul de preluare în câteva minute.",
                "Sunt la punctul de preluare. Vă rog să verificați locația.",
                "Traficul este aglomerat. Vă țin la curent cu timpul estimat."
            )
    }

    private fun saveQuickMessages(messages: List<String>) {
        getSharedPreferences("ridepulse_quick_messages", MODE_PRIVATE).edit()
            .putString("messages", messages.joinToString("\n"))
            .apply()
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
        val tripSessionsFlow = remember { AppDatabase.get(activity).rideDao().observeTripSessions() }
        val tripSessions by tripSessionsFlow.collectAsState(initial = emptyList())
        val tripSessionByRide = remember(tripSessions) { tripSessions.associateBy { it.rideRecordId } }
        val hotspotFlow: Flow<List<HotspotSampleEntity>> = remember { AppDatabase.get(activity).rideDao().observeHotspotSamples() }
        val hotspotSamples by hotspotFlow.collectAsState(initial = emptyList())
        var selectedPage by remember { mutableStateOf(0) }
        var activityFilter by remember { mutableStateOf("TOATE") }
        var showCosts by remember { mutableStateOf(false) }
        var showHistory by remember { mutableStateOf(false) }
        var showIncidentTools by remember { mutableStateOf(false) }
        var showTripRecorderConsent by remember { mutableStateOf(false) }
        var showQuickMessageManager by remember { mutableStateOf(false) }
        var showQuickMessageEditor by remember { mutableStateOf(false) }
        var quickMessages by remember { mutableStateOf(activity.loadQuickMessages()) }
        var editingQuickMessage by remember { mutableStateOf(-1) }
        var quickMessageDraft by remember { mutableStateOf("") }
        var showInsights by remember { mutableStateOf(false) }
        var showCaptureDiagnostics by remember { mutableStateOf(false) }
        var captureDiagnosticsText by remember { mutableStateOf("") }
        val accent = androidx.compose.ui.graphics.Color(0xFFC5AEFF)
        val ink = androidx.compose.ui.graphics.Color(0xFF121119)
        val panel = androidx.compose.ui.graphics.Color(0xFF211F2A)
        val muted = androidx.compose.ui.graphics.Color(0xFFAAA5B8)
        val white = androidx.compose.ui.graphics.Color(0xFFF7F5FC)

        androidx.compose.material3.Scaffold(
            containerColor = ink,
            bottomBar = {
                Surface(
                    color = androidx.compose.ui.graphics.Color(0xFF1D1B25),
                    tonalElevation = 0.dp,
                    shadowElevation = 12.dp
                ) {
                    val destinations = listOf(
                        Triple("Acasă", androidx.compose.material.icons.Icons.Filled.Home, 0),
                        Triple("Aplicații", androidx.compose.material.icons.Icons.Filled.Apps, 1),
                        Triple("Activitate", androidx.compose.material.icons.Icons.Filled.ShowChart, 2),
                        Triple("Setări", androidx.compose.material.icons.Icons.Filled.Tune, 3),
                        Triple("Carburant", androidx.compose.material.icons.Icons.Filled.LocalGasStation, 4)
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        destinations.forEach { (label, icon, index) ->
                            val selected = selectedPage == index
                            Column(
                                modifier = Modifier.weight(1f)
                                    .clickable { selectedPage = index }
                                    .padding(vertical = 5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Surface(
                                    color = if (selected) accent else androidx.compose.ui.graphics.Color.Transparent,
                                    shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
                                ) {
                                    androidx.compose.material3.Icon(
                                        icon,
                                        contentDescription = label,
                                        tint = if (selected) ink else muted,
                                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 5.dp)
                                    )
                                }
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) accent else muted,
                                    fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier.fillMaxSize().padding(innerPadding)
                    .padding(horizontal = 18.dp, vertical = 14.dp)
            ) {
                Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("RidePulse", style = MaterialTheme.typography.headlineMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = white)
                        Text("ASISTENTUL TĂU DE CONDUS", style = MaterialTheme.typography.labelSmall, color = muted, letterSpacing = 1.1.sp)
                    }
                    Surface(color = if (snapshot.phase == RidePulsePhase.OFF_SHIFT) androidx.compose.ui.graphics.Color(0xFF393541) else androidx.compose.ui.graphics.Color(0xFF263D35), shape = androidx.compose.foundation.shape.RoundedCornerShape(50)) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(color = if (snapshot.phase == RidePulsePhase.OFF_SHIFT) muted else androidx.compose.ui.graphics.Color(0xFF62D6A0), shape = androidx.compose.foundation.shape.CircleShape, modifier = Modifier.height(7.dp).width(7.dp)) {}
                            Text(if (snapshot.phase == RidePulsePhase.OFF_SHIFT) "TURĂ OPRITĂ" else "TURĂ ACTIVĂ", color = if (snapshot.phase == RidePulsePhase.OFF_SHIFT) muted else androidx.compose.ui.graphics.Color(0xFF82E0B4), style = MaterialTheme.typography.labelSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    when (selectedPage) {
                        0 -> {
                            PageIntro("Bun venit în RidePulse", "Privire de ansamblu asupra turei tale.")
                            Card(shape = androidx.compose.foundation.shape.RoundedCornerShape(26.dp), colors = CardDefaults.cardColors(containerColor = panel)) {
                                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.DirectionsCar, null, tint = accent)
                                            Text("STAREA CURENTĂ", color = muted, style = MaterialTheme.typography.labelMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                        }
                                        Text(snapshot.activeProvider ?: "Nicio platformă", color = muted, style = MaterialTheme.typography.labelSmall)
                                    }
                                    Text(phaseLabel(snapshot.phase), style = MaterialTheme.typography.headlineSmall, color = white, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                    androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        MetricTile("KM PLĂTIȚI", String.format(Locale("ro", "RO"), "%.1f", snapshot.paidKmToday), "km", Modifier.weight(1f), accent)
                                        MetricTile("KM ÎN GOL", String.format(Locale("ro", "RO"), "%.1f", snapshot.deadheadKmToday), "km", Modifier.weight(1f), accent)
                                    }
                                    androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        MetricTile("ÎNCASĂRI", String.format(Locale("ro", "RO"), "%.2f", snapshot.grossEarningsLei), "lei", Modifier.weight(1f), accent)
                                        MetricTile("COMBUSTIBIL", String.format(Locale("ro", "RO"), "%.2f", snapshot.fuelCostLei), "lei", Modifier.weight(1f), accent)
                                    }
                                    Surface(color = androidx.compose.ui.graphics.Color(0xFF332D42), shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)) {
                                        Row(Modifier.fillMaxWidth().padding(15.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Column {
                                                Text("RĂMAS DUPĂ COMBUSTIBIL", style = MaterialTheme.typography.labelSmall, color = muted)
                                                Text(String.format(Locale("ro", "RO"), "%.2f lei", snapshot.netBeforeTaxLei), style = MaterialTheme.typography.headlineSmall, color = white, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                            }
                                            androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.AccountBalanceWallet, null, tint = accent, modifier = Modifier.height(32.dp))
                                        }
                                    }
                                }
                            }
                            PageSectionTitle("Acțiuni rapide", "Comenzile pe care le folosești cel mai des.")
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                QuickAction("Uber", androidx.compose.material.icons.Icons.Filled.LocalTaxi, Modifier.weight(1f)) { RidePulseIntents.launch(activity, RidePulseIntents.UBER) }
                                QuickAction("Bolt", androidx.compose.material.icons.Icons.Filled.FlashOn, Modifier.weight(1f)) { RidePulseIntents.launch(activity, RidePulseIntents.BOLT) }
                                QuickAction("Waze", androidx.compose.material.icons.Icons.Filled.Navigation, Modifier.weight(1f)) { RidePulseIntents.launch(activity, RidePulseIntents.WAZE) }
                            }
                            Button(onClick = { activity.requestLocation() }, modifier = Modifier.fillMaxWidth().height(54.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)) {
                                androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.MyLocation, null)
                                Spacer(Modifier.height(0.dp))
                                Text("  Pornește monitorizarea GPS")
                            }
                            OutlinedButton(
                                onClick = { showTripRecorderConsent = true },
                                modifier = Modifier.fillMaxWidth().height(54.dp),
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
                            ) {
                                androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Mic, null)
                                Text("  Pregătește Trip Recorder")
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text("Mesaje rapide", color = white, style = MaterialTheme.typography.titleLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                                    Text("Răspunsuri pregătite pentru pasageri", color = muted, style = MaterialTheme.typography.bodySmall)
                                }
                                Surface(
                                    onClick = { selectedPage = 3; showQuickMessageManager = true },
                                    color = androidx.compose.ui.graphics.Color(0xFF302B3D),
                                    shape = androidx.compose.foundation.shape.CircleShape
                                ) {
                                    androidx.compose.material3.Icon(
                                        androidx.compose.material.icons.Icons.Filled.Edit,
                                        contentDescription = "Editează mesajele",
                                        tint = accent,
                                        modifier = Modifier.padding(11.dp)
                                    )
                                }
                            }
                            if (quickMessages.isEmpty()) {
                                InfoCard("Niciun mesaj salvat", "Adaugă răspunsuri din Setări pentru a le avea la îndemână în timpul turei.")
                            } else {
                                quickMessages.forEachIndexed { index, message ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        Card(
                                            onClick = { activity.copyQuickReply(message) },
                                            modifier = Modifier.fillMaxWidth(0.91f),
                                            shape = androidx.compose.foundation.shape.RoundedCornerShape(
                                                topStart = 20.dp,
                                                topEnd = 20.dp,
                                                bottomStart = 20.dp,
                                                bottomEnd = 5.dp
                                            ),
                                            border = androidx.compose.foundation.BorderStroke(
                                                1.dp,
                                                androidx.compose.ui.graphics.Color(0xFF65548B)
                                            ),
                                            colors = CardDefaults.cardColors(
                                                containerColor = androidx.compose.ui.graphics.Color(0xFF302943)
                                            )
                                        ) {
                                            Column(Modifier.fillMaxWidth().padding(start = 15.dp, top = 12.dp, end = 12.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                                Text(message, color = white, style = MaterialTheme.typography.bodyMedium)
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                                                    Text("MESAJ PREGĂTIT", color = androidx.compose.ui.graphics.Color(0xFFBDA9F5), style = MaterialTheme.typography.labelSmall, letterSpacing = 0.7.sp)
                                                    Spacer(Modifier.width(8.dp))
                                                    androidx.compose.material3.Icon(
                                                        androidx.compose.material.icons.Icons.Filled.ContentCopy,
                                                        contentDescription = "Copiază mesajul",
                                                        tint = androidx.compose.ui.graphics.Color(0xFFBDA9F5),
                                                        modifier = Modifier.height(16.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            Button(onClick = { showIncidentTools = true }, modifier = Modifier.fillMaxWidth().height(54.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)) {
                                androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Security, null)
                                Text("  Instrumente incidente")
                            }
                            if (snapshot.needsOfflineProvider != null) {
                                InfoCard("Acțiune necesară", "Deschide ${snapshot.needsOfflineProvider} și setează manual statusul Offline.") {
                                    Button(onClick = {
                                        val pkg = if (snapshot.needsOfflineProvider == "UBER") RidePulseIntents.UBER else RidePulseIntents.BOLT
                                        RidePulseIntents.launch(activity, pkg)
                                        RidePulseState.clearOfflineReminder()
                                    }) { Text("Deschide platforma") }
                                }
                            }
                        }
                        1 -> {
                            PageIntro("Aplicații", "Deschide platformele sau pornește un mod de lucru împărțit.")
                            PlatformCard("Uber Driver", "Deschide aplicația de șofer Uber", androidx.compose.material.icons.Icons.Filled.LocalTaxi, accent) { RidePulseIntents.launch(activity, RidePulseIntents.UBER) }
                            PlatformCard("Bolt Driver", "Deschide aplicația de șofer Bolt", androidx.compose.material.icons.Icons.Filled.FlashOn, accent) { RidePulseIntents.launch(activity, RidePulseIntents.BOLT) }
                            PlatformCard("Waze", "Navigație și trafic în timp real", androidx.compose.material.icons.Icons.Filled.Navigation, accent) { RidePulseIntents.launch(activity, RidePulseIntents.WAZE) }
                            PageSectionTitle("Mod ecran împărțit", "Alege combinația de aplicații potrivită.")
                            SplitAction("Uber + Bolt", "Ambele platforme una lângă alta", androidx.compose.material.icons.Icons.Filled.ViewWeek) {
                                if (!RidePulseIntents.launchUberBoltSplit(activity)) activity.toast("Verifică instalarea Uber/Bolt și activează serviciul RidePulse Accessibility.")
                            }
                            SplitAction("Uber + Waze", "Platformă și navigație", androidx.compose.material.icons.Icons.Filled.Route) {
                                if (!RidePulseIntents.launchUberWazeSplit(activity)) activity.toast("Verifică instalarea Uber/Waze și activează serviciul RidePulse Accessibility.")
                            }
                            SplitAction("Bolt + Waze", "Platformă și navigație", androidx.compose.material.icons.Icons.Filled.Route) {
                                if (!RidePulseIntents.launchBoltWazeSplit(activity)) activity.toast("Verifică instalarea Bolt/Waze și activează serviciul RidePulse Accessibility.")
                            }
                            InfoCard("Limitare Android", "Pe Pixel 6, Android standard permite două aplicații simultan în split-screen, nu trei ferestre.")
                        }
                        2 -> {
                            PageIntro("Activitate", "Istoric, performanță și zone cu potențial.")
                            val acceptedCount = rides.count { it.decisionStatus == "ACCEPTATĂ" }
                            val rejectedCount = rides.count { it.decisionStatus == "REFUZATĂ" }
                            val ignoredCount = rides.count { it.decisionStatus in setOf("IGNORATĂ", "NECONFIRMATĂ", "NEACCEPTATĂ", "ÎN AȘTEPTARE") }
                            val visibleRides = rides.filter { ride ->
                                when (activityFilter) {
                                    "ACCEPTATE" -> ride.decisionStatus == "ACCEPTATĂ"
                                    "REFUZATE" -> ride.decisionStatus == "REFUZATĂ"
                                    "IGNORATE" -> ride.decisionStatus in setOf("IGNORATĂ", "NECONFIRMATĂ", "NEACCEPTATĂ", "ÎN AȘTEPTARE")
                                    else -> true
                                }
                            }
                            Card(shape = androidx.compose.foundation.shape.RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = panel)) {
                                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("Istoricul comenzilor", color = white, style = MaterialTheme.typography.titleLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                                    Text("Toate ofertele detectate, inclusiv cele acceptate, refuzate și ignorate.", color = muted, style = MaterialTheme.typography.bodySmall)
                                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        MetricTile("TOATE", "${rides.size}", "oferte", Modifier.weight(1f), accent)
                                        MetricTile("ACCEPTATE", "${acceptedCount}", "", Modifier.weight(1f), androidx.compose.ui.graphics.Color(0xFF65D6A3))
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        MetricTile("REFUZATE", "${rejectedCount}", "", Modifier.weight(1f), androidx.compose.ui.graphics.Color(0xFFFF8B83))
                                        MetricTile("IGNORATE", "${ignoredCount}", "", Modifier.weight(1f), androidx.compose.ui.graphics.Color(0xFFFFC46B))
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf("TOATE", "ACCEPTATE", "REFUZATE", "IGNORATE").forEach { filter ->
                                            if (activityFilter == filter) {
                                                Button(onClick = { activityFilter = filter }, modifier = Modifier.weight(1f)) {
                                                    Text(if (filter == "TOATE") "Toate" else filter.lowercase().replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelSmall)
                                                }
                                            } else {
                                                OutlinedButton(onClick = { activityFilter = filter }, modifier = Modifier.weight(1f)) {
                                                    Text(if (filter == "TOATE") "Toate" else filter.lowercase().replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelSmall)
                                                }
                                            }
                                        }
                                    }
                                    if (visibleRides.isEmpty()) {
                                        Text("Nu există comenzi în categoria selectată.", color = muted)
                                    } else visibleRides.forEach { ride ->
                                        Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                val statusLabel = when (ride.decisionStatus) {
                                                    "ACCEPTATĂ" -> "ACCEPTATĂ"
                                                    "REFUZATĂ" -> "REFUZATĂ"
                                                    "NECONFIRMATĂ", "IGNORATĂ" -> "IGNORATĂ"
                                                    "NEACCEPTATĂ" -> "EXPIRATĂ / DISPĂRUTĂ"
                                                    "ÎN AȘTEPTARE" -> "ÎN AȘTEPTARE"
                                                    else -> ride.decisionStatus
                                                }
                                                Text("${ride.platform} · ${statusLabel}", color = white, style = MaterialTheme.typography.bodyMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                                                Text(String.format(Locale("ro", "RO"), "%.1f km · %.2f lei/km", ride.totalKm, ride.netLeiPerKm), color = muted, style = MaterialTheme.typography.bodySmall)
                                                Text(java.text.SimpleDateFormat("dd.MM.yyyy · HH:mm", Locale("ro", "RO")).format(java.util.Date(ride.createdAt)), color = muted, style = MaterialTheme.typography.labelSmall)
                                                tripSessionByRide[ride.id]?.let { session ->
                                                    Text("${session.tripCode} · ${session.status}", color = accent, style = MaterialTheme.typography.labelSmall)
                                                }
                                            }
                                            Text(String.format(Locale("ro", "RO"), "%.2f lei", ride.fareLei), color = accent, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                        }
                                        androidx.compose.material3.HorizontalDivider(color = androidx.compose.ui.graphics.Color(0xFF393543))
                                    }
                                }
                            }
                            PageSectionTitle("Analiză zone", "Recomandări bazate pe ofertele și observațiile GPS.")
                            val hotspots = remember(hotspotSamples) {
                                HotspotEngine.compute(hotspotSamples.map { HotspotSample(it.latitude, it.longitude, it.timestamp, it.valueLeiPerKm) })
                            }
                            if (hotspots.isEmpty()) InfoCard("Date insuficiente", "Sunt necesare cel puțin 3 observații în aceeași celulă orară pentru a evidenția o zonă.")
                            hotspots.take(5).forEach { InfoCard(HotspotEngine.label(it), "Zonă identificată din observațiile GPS.") }
                            RideInsights.recommendations(rides).take(4).forEach { InfoCard(it.title, "${it.message}\n${it.evidence}") }
                        }
                        4 -> FuelPricesScreen()
                        else -> {
                            PageIntro("Setări și instrumente", "Configurează monitorizarea și funcțiile auxiliare.")
                            SettingsAction("Controlul turei", "Disponibil, preluare, cursă și încheiere", androidx.compose.material.icons.Icons.Filled.Tune) {
                                showHistory = !showHistory
                            }
                            Card(shape = androidx.compose.foundation.shape.RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = panel)) {
                                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                    Text("STATUSUL TUREI", color = muted, style = MaterialTheme.typography.labelSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = { RidePulseState.setPhase(RidePulsePhase.IDLE_MULTI_APP) }, modifier = Modifier.weight(1f)) { Text("Disponibil") }
                                        OutlinedButton(onClick = { RidePulseState.setPhase(RidePulsePhase.PICKUP_EN_ROUTE) }, modifier = Modifier.weight(1f)) { Text("Preluare") }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(onClick = { RidePulseState.setPhase(RidePulsePhase.ON_TRIP_PAID) }, modifier = Modifier.weight(1f)) { Text("Cursă plătită") }
                                        OutlinedButton(onClick = { RidePulseState.setPhase(RidePulsePhase.DEADHEAD_RETURN) }, modifier = Modifier.weight(1f)) { Text("În gol") }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = { activity.finishShift() }, modifier = Modifier.weight(1f)) { Text("Încheie tura") }
                                        OutlinedButton(onClick = { activity.enablePrivacyMode() }, modifier = Modifier.weight(1f)) { Text("Confidențial") }
                                    }
                                }
                            }
                            InfoCard("Diagnostic detectare oferte", "Verifică dacă ecranul este capturat, dacă OCR-ul rulează și dacă parserul recunoaște ofertele.") {
                                OutlinedButton(onClick = {
                                    val p = activity.getSharedPreferences("ridepulse_diagnostics", MODE_PRIVATE)
                                    fun value(key: String) = p.getString(key, "—") ?: "—"
                                    captureDiagnosticsText = listOf(
                                        "Captură: " + value("capture_state"),
                                        "Ultimul cadru: " + value("last_frame_at"),
                                        "Ultimul OCR: " + value("last_ocr_at"),
                                        "Caractere OCR: " + value("last_ocr_chars"),
                                        "Ultima trimitere: " + value("last_forward_at"),
                                        "Parser: " + value("last_parser_result"),
                                        "Eroare: " + value("capture_error")
                                    ).joinToString("\n")
                                    showCaptureDiagnostics = true
                                }, modifier = Modifier.fillMaxWidth()) { Text("Verifică starea capturii și OCR") }
                            }
                            SettingsAction("Detectarea ofertelor", "Permisiunea Accessibility pentru Uber și Bolt", androidx.compose.material.icons.Icons.Filled.Visibility) { activity.openAccessibilitySettings() }
                            SettingsAction("Overlay rentabilitate", "Permite afișarea informațiilor peste aplicații", androidx.compose.material.icons.Icons.Filled.Layers) { activity.openOverlaySettings() }
                            SettingsAction("Costuri și praguri", "Consum, combustibil, comisioane și chirie", androidx.compose.material.icons.Icons.Filled.Payments) { showCosts = true }
                            SettingsAction("Monitorizare GPS", "Pornește sau oprește colectarea poziției", androidx.compose.material.icons.Icons.Filled.MyLocation) { activity.requestLocation() }
                            SettingsAction("Mesaje rapide", "Adaugă, editează sau șterge răspunsurile de pe Acasă", androidx.compose.material.icons.Icons.Filled.Forum) {
                                showQuickMessageManager = true
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
        if (showTripRecorderConsent) {
            AlertDialog(
                onDismissRequest = { showTripRecorderConsent = false },
                title = { Text("RidePulse Trip Recorder") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Înregistrarea audio și traseul GPS sunt asociate ultimei curse acceptate care are punct de preluare și destinație recunoscute prin OCR.")
                        Text("Audio pornește automat numai după confirmarea sosirii la preluare prin GPS. Înregistrarea este vizibilă prin notificare permanentă și se oprește la destinație dacă aceasta poate fi localizată.")
                        Text("Înainte să continui, informează pasagerul și obține consimțământul explicit al tuturor persoanelor care pot fi înregistrate. Nu porni funcția fără acest consimțământ.", color = androidx.compose.ui.graphics.Color(0xFFFFC5A8))
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        showTripRecorderConsent = false
                        activity.armTripRecorderAfterConsent()
                    }) { Text("Am informat pasagerul și am consimțământul") }
                },
                dismissButton = {
                    OutlinedButton(onClick = { showTripRecorderConsent = false }) { Text("Anulează") }
                }
            )
        }

        if (showCaptureDiagnostics) {
            AlertDialog(
                onDismissRequest = { showCaptureDiagnostics = false },
                title = { Text("Diagnostic RidePulse") },
                text = { Text(captureDiagnosticsText) },
                confirmButton = { TextButton(onClick = { showCaptureDiagnostics = false }) { Text("Închide") } }
            )
        }
        if (showCosts) CostSettingsDialog(activity) { showCosts = false }

        if (showIncidentTools) {
            AlertDialog(
                onDismissRequest = { showIncidentTools = false },
                title = { Text("Instrumente incidente") },
                text = {
                    Column(Modifier.height(390.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text("Folosește aceste funcții numai cu respectarea legii și a consimțământului persoanelor înregistrate.", style = MaterialTheme.typography.bodySmall)
                        Button(onClick = { activity.captureIncidentMetadata() }, modifier = Modifier.fillMaxWidth()) { Text("Salvează poziția și metadatele") }
                        OutlinedButton(onClick = { activity.startAudio() }, modifier = Modifier.fillMaxWidth()) { Text("Pornește înregistrarea audio") }
                        OutlinedButton(onClick = { ContextCompat.startForegroundService(activity, Intent(activity, IncidentAudioService::class.java).setAction(IncidentAudioService.ACTION_STOP)) }, modifier = Modifier.fillMaxWidth()) { Text("Oprește înregistrarea audio") }
                        OutlinedButton(onClick = { activity.startScreenCapture() }, modifier = Modifier.fillMaxWidth()) { Text("Înregistrează ecranul (video)") }
                        OutlinedButton(onClick = { ContextCompat.startForegroundService(activity, Intent(activity, IncidentVideoService::class.java).setAction(IncidentVideoService.ACTION_STOP)) }, modifier = Modifier.fillMaxWidth()) { Text("Oprește video") }
                        OutlinedButton(onClick = {
                            activity.sendBroadcast(Intent(BoltAccessibilityService.ACTION_CAPTURE_INCIDENT_SCREENSHOT).setPackage(activity.packageName))
                            activity.toast("Cerere de captură trimisă serviciului Accessibility.")
                        }, modifier = Modifier.fillMaxWidth()) { Text("Salvează screenshot incident") }
                        OutlinedButton(onClick = { activity.shareLatestIncident() }, modifier = Modifier.fillMaxWidth()) { Text("Partajează dovezile salvate") }
                    }
                },
                confirmButton = { OutlinedButton(onClick = { showIncidentTools = false }) { Text("Închide") } }
            )
        }

        if (showQuickMessageManager) {
            AlertDialog(
                onDismissRequest = { showQuickMessageManager = false },
                title = { Text("Gestionează mesajele rapide") },
                text = {
                    Column(Modifier.height(380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        quickMessages.forEachIndexed { index, message ->
                            Card(colors = CardDefaults.cardColors(containerColor = panel), shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)) {
                                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Text(message, color = white, style = MaterialTheme.typography.bodyMedium)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = {
                                            editingQuickMessage = index
                                            quickMessageDraft = message
                                            showQuickMessageEditor = true
                                        }, modifier = Modifier.weight(1f)) { Text("Editează") }
                                        OutlinedButton(onClick = {
                                            quickMessages = quickMessages.toMutableList().also { it.removeAt(index) }
                                            activity.saveQuickMessages(quickMessages)
                                        }, modifier = Modifier.weight(1f)) { Text("Șterge") }
                                    }
                                }
                            }
                        }
                        Button(onClick = {
                            editingQuickMessage = -1
                            quickMessageDraft = ""
                            showQuickMessageEditor = true
                        }, modifier = Modifier.fillMaxWidth()) { Text("Adaugă mesaj") }
                    }
                },
                confirmButton = { OutlinedButton(onClick = { showQuickMessageManager = false }) { Text("Gata") } }
            )
        }

        if (showQuickMessageEditor) {
            AlertDialog(
                onDismissRequest = { showQuickMessageEditor = false },
                title = { Text(if (editingQuickMessage < 0) "Mesaj nou" else "Editează mesajul") },
                text = {
                    OutlinedTextField(
                        value = quickMessageDraft,
                        onValueChange = { quickMessageDraft = it },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3,
                        label = { Text("Textul mesajului") }
                    )
                },
                confirmButton = {
                    Button(onClick = {
                        val value = quickMessageDraft.trim()
                        if (value.isNotEmpty()) {
                            quickMessages = quickMessages.toMutableList().also {
                                if (editingQuickMessage < 0) it.add(value) else it[editingQuickMessage] = value
                            }
                            activity.saveQuickMessages(quickMessages)
                        }
                        showQuickMessageEditor = false
                    }) { Text("Salvează") }
                },
                dismissButton = { OutlinedButton(onClick = { showQuickMessageEditor = false }) { Text("Anulează") } }
            )
        }
    }

    @Composable
    private fun PageIntro(title: String, subtitle: String) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, color = androidx.compose.ui.graphics.Color.White, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = androidx.compose.ui.graphics.Color(0xFFAAA5B8))
        }
    }

    @Composable
    private fun PageSectionTitle(title: String, subtitle: String) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = androidx.compose.ui.graphics.Color.White, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = androidx.compose.ui.graphics.Color(0xFFAAA5B8))
        }
    }

    @Composable
    private fun QuickAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
        Card(onClick = onClick, modifier = modifier, shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color(0xFF2B2736))) {
            Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                androidx.compose.material3.Icon(icon, contentDescription = null, tint = androidx.compose.ui.graphics.Color(0xFFC5AEFF), modifier = Modifier.height(25.dp))
                Text(label, color = androidx.compose.ui.graphics.Color.White, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            }
        }
    }

    @Composable
    private fun PlatformCard(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, accent: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
        Card(onClick = onClick, shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color(0xFF24212D))) {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(color = androidx.compose.ui.graphics.Color(0xFF373044), shape = androidx.compose.foundation.shape.RoundedCornerShape(15.dp)) {
                    androidx.compose.material3.Icon(icon, null, tint = accent, modifier = Modifier.padding(12.dp).height(25.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(title, color = androidx.compose.ui.graphics.Color.White, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    Text(subtitle, color = androidx.compose.ui.graphics.Color(0xFFAAA5B8), style = MaterialTheme.typography.bodySmall)
                }
                androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.ArrowForward, null, tint = accent)
            }
        }
    }

    @Composable
    private fun SplitAction(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
        Card(onClick = onClick, shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color(0xFF24212D))) {
            Row(Modifier.fillMaxWidth().padding(15.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Icon(icon, null, tint = androidx.compose.ui.graphics.Color(0xFFC5AEFF), modifier = Modifier.height(26.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, color = androidx.compose.ui.graphics.Color.White, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    Text(subtitle, color = androidx.compose.ui.graphics.Color(0xFFAAA5B8), style = MaterialTheme.typography.bodySmall)
                }
                androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.ChevronRight, null, tint = androidx.compose.ui.graphics.Color(0xFFAAA5B8))
            }
        }
    }

    @Composable
    private fun SettingsAction(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
        SplitAction(title, subtitle, icon, onClick)
    }

    @Composable
    private fun InfoCard(title: String, body: String, action: (@Composable () -> Unit)? = null) {
        Card(shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color(0xFF24212D))) {
            Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, color = androidx.compose.ui.graphics.Color.White, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                Text(body, color = androidx.compose.ui.graphics.Color(0xFFAAA5B8), style = MaterialTheme.typography.bodySmall)
                action?.invoke()
            }
        }
    }

    @Composable
    private fun MetricTile(label: String, value: String, unit: String, modifier: Modifier, accent: androidx.compose.ui.graphics.Color) {
        Surface(modifier = modifier, color = androidx.compose.ui.graphics.Color(0xFF302D3A), shape = androidx.compose.foundation.shape.RoundedCornerShape(17.dp)) {
            Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = androidx.compose.ui.graphics.Color(0xFFB8B4C5))
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(value, style = MaterialTheme.typography.titleLarge, color = androidx.compose.ui.graphics.Color.White, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    Text(unit, style = MaterialTheme.typography.labelSmall, color = accent, modifier = Modifier.padding(bottom = 3.dp))
                }
            }
        }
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
