package com.example.RayFindAlpha

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

// Server address and key come from local.properties (RAYFIND_API_URL, RAYFIND_API_KEY). See README.
private val BASE_URL = BuildConfig.RAYFIND_API_URL.trimEnd('/')
private val API_KEY = BuildConfig.RAYFIND_API_KEY // set RAYFIND_API_KEY in local.properties; must match config.php on the server

/** A calculated tower position, as produced by the app's own trilateration. */
data class GeoPoint(val lat: Double, val lng: Double)

/**
 * One recorded point: where the phone was, and what cell it saw. No timestamp is sent;
 * the server records only the date. Android reports Int.MAX_VALUE for "unavailable" (the server treats it as null).
 */
data class TowerSample(
    val lat: Double,
    val lng: Double,
    val ci: Long,
    val rsrp: Int?,
    val pci: Int?,
    val tac: Int?,
    val earfcn: Int?,
    val band: Int?,
    val mcc: Int?,
    val mnc: Int?,
    val operator: String?
)

/**
 * Builds a TowerSample from the "Raw Cell Info" text. Android masks mCi and mTac in toString(),
 * so CI comes from the stored cell id and TAC from the "tacReal=" suffix MainViewModel adds.
 */
fun sampleFromRaw(lat: Double, lng: Double, ci: Long, raw: String): TowerSample {
    fun int(re: String): Int? = Regex(re).find(raw)?.groupValues?.get(1)?.toIntOrNull()
    val op = Regex("""mAlphaLong=(.*?) mAlphaShort""").find(raw)?.groupValues?.get(1)?.trim()
    return TowerSample(
        lat = lat, lng = lng, ci = ci,
        rsrp = int("""rsrp=(-?\d+)"""),
        pci = int("""mPci=(\d+)"""),
        tac = int("""tacReal=(\d+)""") ?: int("""mTac=(\d+)"""),
        earfcn = int("""mEarfcn=(\d+)"""),
        band = int("""mBands=\[(\d+)"""),
        mcc = int("""mMcc=(\d+)"""),
        mnc = int("""mMnc=(\d+)"""),
        operator = op?.takeIf { it.isNotEmpty() }
    )
}

object TowerUploader {

    private fun cellJson(s: TowerSample): JSONObject {
        val nul = JSONObject.NULL
        return JSONObject().apply {
            put("ci", s.ci)
            put("mcc", s.mcc ?: nul)
            put("mnc", s.mnc ?: nul)
            put("tac", s.tac ?: nul)
            put("pci", s.pci ?: nul)
            put("earfcn", s.earfcn ?: nul)
            put("band", s.band ?: nul)
            put("operator", s.operator ?: nul)
        }
    }

    /** Sends the calculated position and its cell info (no sample points). Returns null on success, else an error. */
    suspend fun uploadTower(estimate: GeoPoint, cell: TowerSample, hashKey: String, method: String): String? {
        val body = JSONObject().apply {
            put("hash_key", hashKey)
            put("method", method)
            put("cell", cellJson(cell))
            put("estimate", JSONObject().apply {
                put("lat", estimate.lat)
                put("lng", estimate.lng)
            })
        }
        return post("$BASE_URL/submit.php", body)
    }

    /** Sends waypoints (GPS + cell info + signal) with no HashKey and no timestamp. Returns null on success, else an error. */
    suspend fun uploadWaypoints(samples: List<TowerSample>): String? {
        for (chunk in samples.chunked(500)) {
            val arr = JSONArray()
            chunk.forEach { s ->
                arr.put(cellJson(s).apply {
                    put("lat", s.lat)
                    put("lng", s.lng)
                    put("rsrp", s.rsrp ?: JSONObject.NULL)
                })
            }
            val err = post("$BASE_URL/submit_waypoints.php", JSONObject().put("waypoints", arr))
            if (err != null) return err
        }
        return null
    }

    private suspend fun post(url: String, body: JSONObject): String? = withContext(Dispatchers.IO) {
        if (API_KEY.isBlank()) {
            return@withContext "Uploads are off: no server API key in this build (set RAYFIND_API_KEY in local.properties)."
        }
        try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 20_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("X-API-Key", API_KEY)
            }
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            conn.disconnect()
            if (code in 200..299) null else "Server error $code: $text"
        } catch (e: Exception) {
            "Upload failed: ${e.message}"
        }
    }
}

// AndroidManifest.xml needs (above <application>):
//   <uses-permission android:name="android.permission.INTERNET" />
