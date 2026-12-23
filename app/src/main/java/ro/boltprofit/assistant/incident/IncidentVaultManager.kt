package ro.boltprofit.assistant.incident

import android.content.Context
import android.location.Location
import android.net.Uri
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.util.Date
import java.text.SimpleDateFormat
import java.util.Locale

object IncidentVaultManager {
    @Volatile private var activeIncidentDirectory: File? = null
    @Volatile private var lastEvidenceAt: Long = 0L

    @Synchronized
    fun createIncidentDirectory(context: Context): File {
        val now = System.currentTimeMillis()
        val current = activeIncidentDirectory
        if (current != null && current.exists() && now - lastEvidenceAt < 30L * 60L * 1000L) {
            lastEvidenceAt = now
            return current
        }
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
        val time = SimpleDateFormat("HH-mm-ss", Locale.US).format(Date(now))
        return File(context.filesDir, "incidents/$day/$time").apply {
            mkdirs()
            activeIncidentDirectory = this
            lastEvidenceAt = now
        }
    }

    fun latestIncidentDirectory(context: Context): File? {
        activeIncidentDirectory?.takeIf { it.exists() }?.let { return it }
        val root = File(context.filesDir, "incidents")
        return root.walkTopDown()
            .filter { it.isDirectory && it.listFiles()?.any { child -> child.isFile } == true }
            .maxByOrNull { it.lastModified() }
    }

    fun saveMetadata(context: Context, location: Location?, phase: String, provider: String?): File {
        val dir = createIncidentDirectory(context)
        val metadata = JSONObject().apply {
            put("latitude", location?.latitude ?: JSONObject.NULL)
            put("longitude", location?.longitude ?: JSONObject.NULL)
            put("accuracyMeters", location?.accuracy ?: JSONObject.NULL)
            put("timestampIso", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(Date()))
            put("phase", phase)
            put("activeProvider", provider ?: JSONObject.NULL)
        }
        return File(dir, "metadata.json").apply { writeText(metadata.toString(2)) }
    }

    fun shareBundle(context: Context, incidentDirectory: File): Uri? {
        val zip = File(incidentDirectory.parentFile, "incident-${incidentDirectory.name}.zip")
        java.util.zip.ZipOutputStream(zip.outputStream()).use { zipOut ->
            incidentDirectory.walkTopDown().filter { it.isFile }.forEach { file ->
                val entry = java.util.zip.ZipEntry(file.relativeTo(incidentDirectory).path)
                zipOut.putNextEntry(entry)
                file.inputStream().use { it.copyTo(zipOut) }
                zipOut.closeEntry()
            }
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.files", zip)
    }
}
