package com.ucab.unitywifiipsplugin

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresPermission
import androidx.core.content.ContextCompat
import com.ucab.unitywifiipsplugin.data.FingerprintRepository
import com.ucab.unitywifiipsplugin.data.db.AppDatabase
import kotlinx.coroutines.*
import org.json.JSONObject
import kotlin.coroutines.suspendCoroutine
import kotlin.math.pow
import kotlin.math.sqrt

// Asegúrate de que las rutas de importación para tus clases de Room sean correctas
// import com.yourcompany.unitywifiipsplugin.data.FingerprintRepository
// import com.yourcompany.unitywifiipsplugin.data.db.AppDatabase

class UnityWifiBridge {

    companion object {
        private const val TAG = "UnityWifiBridge"
        @Volatile private var wifiManager: WifiManager? = null
        @Volatile private var repository: FingerprintRepository? = null
        @Volatile private var applicationContext: Context? = null

        private val job = SupervisorJob()
        private val scope = CoroutineScope(Dispatchers.IO + job) // Usar IO para DB y escaneo

        private var unityCallbackGameObject: String? = null
        private var unityCallbackMethodName: String? = null

        @JvmStatic
        fun initialize(context: Context): Boolean {
            if (applicationContext != null) {
                Log.d(TAG, "Bridge already initialized.")
                return true
            }
            try {
                applicationContext = context.applicationContext
                wifiManager = applicationContext?.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                if (wifiManager == null) {
                    Log.e(TAG, "Failed to get WifiManager.")
                    return false
                }
                // Asegúrate de que AppDatabase y FingerprintRepository estén en el mismo módulo o sean accesibles
                val fingerprintDao = AppDatabase.getInstance(applicationContext!!).fingerprintDao()
                repository = FingerprintRepository(fingerprintDao)
                Log.d(TAG, "UnityWifiBridge initialized successfully.")
                return true
            } catch (e: Exception) {
                Log.e(TAG, "Error during initialization: ${e.message}", e)
                return false
            }
        }

        @JvmStatic
        fun setUnityCallback(gameObject: String, methodName: String) {
            unityCallbackGameObject = gameObject
            unityCallbackMethodName = methodName
            Log.d(TAG, "Unity callback set to GameObject: $gameObject, Method: $methodName")
        }

        @JvmStatic
        fun requestLocationPrediction() {
            val currentContext = applicationContext
            val currentWifiManager = wifiManager
            val currentRepository = repository

            if (currentContext == null || currentWifiManager == null || currentRepository == null) {
                Log.e(TAG, "Bridge not initialized. Call initialize() first.")
                sendResultToUnity(createErrorJson("Plugin not initialized"))
                return
            }
            if (unityCallbackGameObject == null || unityCallbackMethodName == null) {
                Log.e(TAG, "Unity callback not set. Call setUnityCallback() first.")
                // No podemos enviar error a Unity si el callback no está seteado.
                return
            }

            if (ContextCompat.checkSelfPermission(currentContext, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                Log.w(TAG, "ACCESS_FINE_LOCATION permission not granted.")
                sendResultToUnity(createErrorJson("Location permission not granted by Unity app"))
                return
            }

            if (!currentWifiManager.isWifiEnabled) {
                Log.w(TAG, "WiFi is disabled.")
                sendResultToUnity(createErrorJson("WiFi is disabled"))
                return
            }

            Log.d(TAG, "Starting location prediction process...")
            scope.launch { // Iniciar en una corrutina para no bloquear el hilo de Unity
                performScanAndPredict(currentContext, currentWifiManager, currentRepository)
            }
        }
        @Suppress("DEPRECATION")
        private suspend fun performScanAndPredict(
            context: Context,
            wifiMgr: WifiManager,
            repo: FingerprintRepository
        ) {
            // Especifica explícitamente el tipo para suspendCoroutine
            val scanResults: List<android.net.wifi.ScanResult>? = suspendCoroutine { continuation ->
                val wifiScanReceiver = object : BroadcastReceiver() {
                    // La anotación @RequiresPermission es buena aquí para el análisis estático,
                    // aunque ya estamos verificando el permiso en tiempo de ejecución.
                    // Asegúrate de que los permisos coincidan con los que realmente necesitas.
                    @androidx.annotation.RequiresPermission(allOf = [Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_WIFI_STATE])
                    override fun onReceive(ctx: Context?, intent: Intent?) {
                        try { // Envuelve en try-catch para desregistrar de forma segura
                            context.unregisterReceiver(this)
                        } catch (e: IllegalArgumentException) {
                            Log.w(TAG, "Receiver already unregistered or not registered.", e)
                        }
                        Log.d(TAG, "Scan results received from BroadcastReceiver.")

                        if (ContextCompat.checkSelfPermission(
                                context, Manifest.permission.ACCESS_FINE_LOCATION
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            Log.w(TAG, "ACCESS_FINE_LOCATION permission revoked mid-scan.")
                            // Resume con null, el tipo es List<ScanResult>?
                            continuation.resumeWith(Result.success(null as List<android.net.wifi.ScanResult>?))
                            return
                        }

                        val success = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            intent?.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false) ?: false
                        } else {
                            // Para versiones < M, el éxito del escaneo es más implícito.
                            // Si se recibe SCAN_RESULTS_AVAILABLE_ACTION, generalmente se considera un éxito
                            // y se procede a obtener los resultados.
                            true
                        }

                        // Acceso seguro a scanResults después de la verificación de permisos.
                        // WifiManager.getScanResults() puede devolver null si el permiso no está,
                        // pero ya lo hemos verificado. Aún así, es bueno ser defensivo.
                        val results: List<android.net.wifi.ScanResult>? = try {
                            wifiMgr.scanResults
                        } catch (se: SecurityException) {
                            Log.e(TAG, "SecurityException while getting scan results.", se)
                            null
                        }


                        if (success || !results.isNullOrEmpty()) {
                            // results ya es List<ScanResult>? o List<ScanResult>
                            // Si results es List<ScanResult>, se ajusta a List<ScanResult>?
                            // Si results es null, también se ajusta.
                            continuation.resumeWith(Result.success(results))
                        } else {
                            Log.w(TAG, "Scan failed (EXTRA_RESULTS_UPDATED false) or no results found.")
                            // Resume con null, el tipo es List<ScanResult>?
                            continuation.resumeWith(Result.success(null as List<android.net.wifi.ScanResult>?))
                        }
                    }
                }
                val intentFilter = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)

                // Registrar el receiver
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.registerReceiver(wifiScanReceiver, intentFilter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    context.registerReceiver(wifiScanReceiver, intentFilter)
                }


                Log.d(TAG, "Starting WiFi scan via WifiManager...")
                // @RequiresPermission es para análisis estático, la verificación en tiempo de ejecución está arriba.
                // Sin embargo, para satisfacer a Lint aquí también si es necesario:
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CHANGE_WIFI_STATE) != PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_WIFI_STATE) != PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                    Log.e(TAG, "Cannot start scan, missing permissions for startScan().")
                    try { context.unregisterReceiver(wifiScanReceiver) } catch (e: IllegalArgumentException) { /* Ignorar */ }
                    continuation.resumeWith(Result.success(null as List<android.net.wifi.ScanResult>?)) // No se pudo iniciar el escaneo
                    return@suspendCoroutine // Salir de la lambda de suspendCoroutine
                }

                val scanStarted = wifiMgr.startScan() // Esta llamada requiere CHANGE_WIFI_STATE y ACCESS_WIFI_STATE
                if (!scanStarted) {
                    Log.e(TAG, "wifiManager.startScan() returned false.")
                    try {
                        context.unregisterReceiver(wifiScanReceiver)
                    } catch (e: IllegalArgumentException) {
                        Log.w(TAG, "Attempted to unregister a non-registered receiver (scan start failed).")
                    }
                    // Resume con null, el tipo es List<ScanResult>?
                    continuation.resumeWith(Result.success(null as List<android.net.wifi.ScanResult>?)) // No se pudo iniciar el escaneo
                }
                // El resultado se enviará a través de la continuación cuando onReceive se dispare.
            }

            // ... el resto de tu lógica de predicción ...
            if (scanResults == null) {
                Log.w(TAG, "WiFi scan failed or returned no results after suspendCoroutine.")
                sendResultToUnity(createErrorJson("WiFi scan failed or no results"))
                return
            }

            // ... (procesar scanResults como antes)
            val currentFingerprint = mutableMapOf<String, Int>()
            scanResults.forEach { result ->
                result.BSSID?.let { bssid ->
                    currentFingerprint[bssid] = result.level
                }
            }
            Log.d(TAG, "Current scan processed: ${currentFingerprint.size} APs found.")

            if (currentFingerprint.isEmpty()) {
                Log.w(TAG, "No APs found in current scan for prediction.")
                sendResultToUnity(createPredictionJson(null, 0.0, "No Wi-Fi APs found in current scan"))
                return
            }

            // ... (resto de la lógica con el repositorio y envío a Unity)
            val savedFingerprintsMap = try {
                repo.getAllFingerprintsMap()
            } catch (e: Exception) {
                Log.e(TAG, "Error fetching saved fingerprints from Room: ${e.message}", e)
                sendResultToUnity(createErrorJson("Database error fetching saved locations"))
                return
            }

            if (savedFingerprintsMap.isEmpty()) {
                Log.w(TAG, "No saved locations in Room DB to compare against.")
                sendResultToUnity(createPredictionJson(null, 0.0, "No saved locations in database"))
                return
            }

            var bestMatchLocation: String? = null
            var minDistance = Double.MAX_VALUE

            savedFingerprintsMap.forEach { (locationName, savedFp) ->
                val distance = euclideanDistance(currentFingerprint, savedFp)
                Log.d(TAG, "Comparing with '$locationName', distance: $distance")
                if (distance < minDistance) {
                    minDistance = distance
                    bestMatchLocation = locationName
                }
            }

            if (bestMatchLocation != null) {
                Log.i(TAG, "Prediction successful: '$bestMatchLocation' with distance $minDistance.")
                sendResultToUnity(createPredictionJson(bestMatchLocation, minDistance, "Location predicted successfully"))
            } else {
                Log.w(TAG, "No matching location found after comparison.")
                sendResultToUnity(createPredictionJson(null, 0.0, "No saved location matches the current scan"))
            }
        }

        @JvmStatic
        fun saveFingerprintData(locationName: String, fingerprintJson: String): Boolean {
            val currentRepository = repository
            if (applicationContext == null || currentRepository == null) {
                Log.e(TAG, "Bridge not initialized for saving. Call initialize() first.")
                return false
            }
            if (locationName.isBlank()) {
                Log.e(TAG, "Location name cannot be blank for saving.")
                return false
            }

            return try {
                val fingerprintMap = mutableMapOf<String, Int>()
                val jsonObject = JSONObject(fingerprintJson)
                val keys = jsonObject.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (jsonObject.get(key) is Int) {
                        fingerprintMap[key] = jsonObject.getInt(key)
                    } else {
                        Log.w(TAG, "Invalid RSSI value for BSSID $key, skipping.")
                    }
                }

                if (fingerprintMap.isEmpty()) {
                    Log.w(TAG, "Parsed fingerprint data is empty.")
                    return false
                }

                scope.launch { // Guardar en un hilo de fondo
                    try {
                        currentRepository.saveFingerprint(locationName, fingerprintMap)
                        Log.i(TAG, "Fingerprint for '$locationName' saved successfully.")
                        // Opcional: enviar un callback a Unity sobre el éxito del guardado
                    } catch (e: Exception) {
                        Log.e(TAG, "Error saving fingerprint to Room: ${e.message}", e)
                    }
                }
                true
            } catch (e: Exception) {
                Log.e(TAG, "Error parsing fingerprint JSON or initiating save: ${e.message}", e)
                false
            }
        }


        private fun sendResultToUnity(jsonResult: String) {
            val cbGameObject = unityCallbackGameObject
            val cbMethodName = unityCallbackMethodName

            if (cbGameObject != null && cbMethodName != null && applicationContext != null) {
                Log.d(TAG, "Attempting to send result to Unity: GameObject='$cbGameObject', Method='$cbMethodName', Data='$jsonResult'")
                try {
                    // Esta es la forma estándar de enviar mensajes de Android a Unity.
                    // La clase com.unity3d.player.UnityPlayer debe estar en el classpath.
                    // Unity normalmente se encarga de esto cuando se incluye un AAR.
                    val unityPlayerClass = Class.forName("com.unity3d.player.UnityPlayer")
                    // UnitySendMessage es un método estático
                    val sendMessageMethod = unityPlayerClass.getMethod("UnitySendMessage", String::class.java, String::class.java, String::class.java)
                    sendMessageMethod.invoke(null, cbGameObject, cbMethodName, jsonResult)
                    Log.d(TAG, "Message sent to Unity successfully.")
                } catch (e: ClassNotFoundException) {
                    Log.e(TAG, "UnityPlayer class not found. Ensure plugin is in a Unity project and running on Android.", e)
                } catch (e: NoSuchMethodException) {
                    Log.e(TAG, "UnitySendMessage method not found.", e)
                } catch (e: Exception) {
                    Log.e(TAG, "Error sending message to Unity: ${e.message}", e)
                }
            } else {
                Log.e(TAG, "Cannot send result to Unity: Callback (GameObject/Method) not set or context is null.")
            }
        }

        private fun createPredictionJson(locationName: String?, distance: Double, message: String): String {
            return JSONObject().apply {
                put("status", if (locationName != null) "match" else "no_match")
                put("predictedLocation", locationName ?: JSONObject.NULL)
                // Considera si 'distance' es útil si no hay match. Podría ser un score de "no confianza".
                put("confidenceScoreOrDistance", if (locationName != null) distance else -1.0)
                put("message", message)
            }.toString()
        }

        private fun createErrorJson(errorMessage: String): String {
            return JSONObject().apply {
                put("status", "error")
                put("message", errorMessage)
            }.toString()
        }

        private fun euclideanDistance(fp1: Map<String, Int>, fp2: Map<String, Int>, defaultValue: Int = -100): Double {
            val allBssids = (fp1.keys + fp2.keys).distinct()
            var sumOfSquares = 0.0
            allBssids.forEach { bssid ->
                val rssi1 = fp1.getOrDefault(bssid, defaultValue)
                val rssi2 = fp2.getOrDefault(bssid, defaultValue)
                sumOfSquares += (rssi1 - rssi2).toDouble().pow(2)
            }
            return if (sumOfSquares > 0) sqrt(sumOfSquares) else 0.0
        }

        @JvmStatic
        fun clearAllData(): Boolean {
            val currentRepository = repository
            if (applicationContext == null || currentRepository == null) {
                Log.e(TAG, "Bridge not initialized for clearing data.")
                return false
            }
            scope.launch {
                try {
                    currentRepository.clearAllData()
                    Log.i(TAG, "All data cleared from Room.")
                    // Opcional: enviar callback a Unity
                } catch (e: Exception) {
                    Log.e(TAG, "Error clearing data: ${e.message}", e)
                }
            }
            return true
        }
    }
}
