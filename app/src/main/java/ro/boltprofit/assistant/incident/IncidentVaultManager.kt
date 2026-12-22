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
    fun createIncidentDirectory(context: Context): File {
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val time = SimpleDateFormat("HH-mm-ss", Locale.US).format(Date())
        return File(context.filesDir, "incidents/$day/$time").apply { mkdirs() }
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
