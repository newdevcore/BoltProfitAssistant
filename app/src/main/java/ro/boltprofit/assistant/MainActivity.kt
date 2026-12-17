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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent { AppScreen() } }
}
@Composable private fun AppScreen() {
    val context = LocalContext.current
    var consumption by remember { mutableStateOf("7.0") }
    var fuel by remember { mutableStateOf("7.50") }
    var commission by remember { mutableStateOf("0") }
    var minimum by remember { mutableStateOf("2.0") }
    var excellent by remember { mutableStateOf("3.0") }
    MaterialTheme(colorScheme = darkColorScheme(primary = androidx.compose.ui.graphics.Color(0xFF16A36A))) {
        Scaffold { padding -> Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Bolt Profit Assistant", style = MaterialTheme.typography.headlineMedium)
            Text("Calculator automat pentru ofertele Bolt Driver", style = MaterialTheme.typography.bodyMedium)
            Card { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Configurare vehicul", style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(consumption, { consumption = it }, label = { Text("Consum (l/100 km)") }, singleLine = true)
                OutlinedTextField(fuel, { fuel = it }, label = { Text("Preț combustibil (lei/l)") }, singleLine = true)
                OutlinedTextField(commission, { commission = it }, label = { Text("Comision Bolt (%) – dacă prețul este brut") }, singleLine = true)
                OutlinedTextField(minimum, { minimum = it }, label = { Text("Prag minim (lei/km)") }, singleLine = true)
                OutlinedTextField(excellent, { excellent = it }, label = { Text("Prag excelent (lei/km)") }, singleLine = true)
                Text("În această versiune, valorile sunt interfață inițială; persistența setărilor și conectarea lor la serviciu urmează în etapa următoare.", style = MaterialTheme.typography.bodySmall)
            } }
            Button(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, modifier = Modifier.fillMaxWidth()) { Text("Activează detectarea Bolt") }
            OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) }, modifier = Modifier.fillMaxWidth()) { Text("Permite afișarea peste alte aplicații") }
            Text("Permisiunile sunt acordate manual de utilizator în setările Android. Aplicația nu acceptă curse și nu interacționează cu butoanele Bolt.", style = MaterialTheme.typography.bodySmall)
        } }
    }
}