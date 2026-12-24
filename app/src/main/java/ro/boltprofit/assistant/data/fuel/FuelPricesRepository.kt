package ro.boltprofit.assistant.data.fuel

import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query

enum class FuelType(val label: String) {
    GASOLINE_95("Benzină 95"),
    GASOLINE_98("Benzină 98"),
    DIESEL("Motorină"),
    LPG("GPL"),
    CNG("GNC"),
    ELECTRIC("Electric")
}

data class FuelStation(
    val id: String = "",
    val name: String = "",
    val brand: String = "",
    val address: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val createdBy: String = "",
    val createdAt: Timestamp? = null
)

data class FuelPriceReport(
    val id: String = "",
    val stationId: String = "",
    val stationName: String = "",
    val fuelType: String = FuelType.GASOLINE_95.name,
    val pricePerUnit: Double = 0.0,
    val unit: String = "L",
    val reportedBy: String = "",
    val reportedAt: Timestamp? = null
)

class FuelPricesRepository(
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(),
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
) {
    fun currentUserId(): String? = auth.currentUser?.uid

    suspend fun register(email: String, password: String) {
        require(email.isNotBlank() && password.length >= 6) { "Introdu un email valid și o parolă de minimum 6 caractere." }
        auth.createUserWithEmailAndPassword(email.trim(), password).result
    }

    suspend fun signIn(email: String, password: String) {
        require(email.isNotBlank() && password.isNotBlank()) { "Completează emailul și parola." }
        auth.signInWithEmailAndPassword(email.trim(), password).result
    }

    fun signOut() = auth.signOut()

    suspend fun addStation(name: String, brand: String, address: String, latitude: Double, longitude: Double): String {
        val uid = currentUserId() ?: error("Autentifică-te pentru a adăuga o stație.")
        require(name.isNotBlank() && address.isNotBlank()) { "Numele și adresa stației sunt obligatorii." }
        require(latitude in -90.0..90.0 && longitude in -180.0..180.0) { "Coordonate GPS invalide." }
        val doc = db.collection("stations").document()
        doc.set(mapOf(
            "name" to name.trim(), "brand" to brand.trim(), "address" to address.trim(),
            "latitude" to latitude, "longitude" to longitude, "createdBy" to uid, "createdAt" to Timestamp.now()
        )).awaitResult()
        return doc.id
    }

    suspend fun reportPrice(station: FuelStation, fuelType: FuelType, price: Double) {
        val uid = currentUserId() ?: error("Autentifică-te pentru a actualiza prețurile.")
        require(price in 0.01..20.0) { "Prețul trebuie să fie între 0,01 și 20 lei/unitate." }
        require(station.id.isNotBlank()) { "Stația selectată nu este validă." }
        db.collection("fuel_prices").add(mapOf(
            "stationId" to station.id, "stationName" to station.name, "fuelType" to fuelType.name,
            "pricePerUnit" to price, "unit" to if (fuelType == FuelType.ELECTRIC) "kWh" else "L",
            "reportedBy" to uid, "reportedAt" to Timestamp.now()
        )).awaitResult()
    }

    fun observeStations(onUpdate: (List<FuelStation>) -> Unit, onError: (Exception) -> Unit): ListenerRegistration =
        db.collection("stations").orderBy("name").addSnapshotListener { snapshot, error ->
            if (error != null) { onError(error); return@addSnapshotListener }
            onUpdate(snapshot?.documents.orEmpty().map { doc ->
                FuelStation(doc.id, doc.getString("name").orEmpty(), doc.getString("brand").orEmpty(),
                    doc.getString("address").orEmpty(), doc.getDouble("latitude") ?: 0.0,
                    doc.getDouble("longitude") ?: 0.0, doc.getString("createdBy").orEmpty(), doc.getTimestamp("createdAt"))
            })
        }

    fun observeLatestPrices(onUpdate: (List<FuelPriceReport>) -> Unit, onError: (Exception) -> Unit): ListenerRegistration =
        db.collection("fuel_prices").orderBy("reportedAt", Query.Direction.DESCENDING).limit(500)
            .addSnapshotListener { snapshot, error ->
                if (error != null) { onError(error); return@addSnapshotListener }
                onUpdate(snapshot?.documents.orEmpty().map { doc ->
                    FuelPriceReport(doc.id, doc.getString("stationId").orEmpty(), doc.getString("stationName").orEmpty(),
                        doc.getString("fuelType") ?: FuelType.GASOLINE_95.name, doc.getDouble("pricePerUnit") ?: 0.0,
                        doc.getString("unit") ?: "L", doc.getString("reportedBy").orEmpty(), doc.getTimestamp("reportedAt"))
                })
            }
}

private suspend fun com.google.android.gms.tasks.Task<*>.awaitResult() {
    kotlinx.coroutines.suspendCancellableCoroutine<Unit> { continuation ->
        addOnSuccessListener { if (continuation.isActive) continuation.resume(Unit) {} }
        addOnFailureListener { if (continuation.isActive) continuation.resumeWith(Result.failure(it)) }
        addOnCanceledListener { continuation.cancel() }
    }
}