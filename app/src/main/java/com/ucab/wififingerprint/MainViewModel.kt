package com.ucab.wififingerprint

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.viewModelScope
import com.ucab.wififingerprint.data.FingerprintRepository
import com.ucab.wififingerprint.data.db.AppDatabase
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
open class MainViewModel(application: Application) : AndroidViewModel(application) {
    companion object {
        private const val TAG = "MainViewModel"
    }

    private val repository: FingerprintRepository
    // Para mostrar todas las huellas guardadas (si lo necesitas en la UI)
    val fingerprints: LiveData<Map<String, Map<String, Int>>>

    // Estado para el escaneo actual, observado por la UI de Compose
    private val _currentScan = MutableStateFlow<Map<String, Int>>(emptyMap())
    val currentScan: StateFlow<Map<String, Int>> = _currentScan.asStateFlow()
    private val _scanResultsText = MutableStateFlow("Presiona 'Escanear WiFi' para comenzar")
    val scanResultsText: StateFlow<String> = _scanResultsText.asStateFlow()

    private val _isScanningState = MutableStateFlow(false)
    val isScanningState: StateFlow<Boolean> = _isScanningState.asStateFlow()

    // Para las ubicaciones guardadas que la UI utiliza para la predicción y habilitar botones.
    // Se carga al iniciar el ViewModel y se actualiza al guardar una nueva ubicación.
    val savedLocations = mutableMapOf<String, Map<String, Int>>()

    init {
        Log.d(TAG, "MainViewModel initializing...")
        try {
            val fingerprintDao = AppDatabase.getInstance(application).fingerprintDao()
            repository = FingerprintRepository(fingerprintDao)
            fingerprints = repository.allFingerprints // Para observación continua si es necesario en otra parte

            // Cargar las ubicaciones guardadas al iniciar
            loadSavedFingerprints()

            Log.d(TAG, "MainViewModel initialized successfully.")
        } catch (e: Exception) {
            Log.e(TAG, "Error initializing MainViewModel. THIS IS LIKELY THE CAUSE OF THE CRASH.", e)
            // Considera si quieres que la app crashee o manejarlo de otra forma.
            // Por ahora, se relanza para que el error sea visible.
            throw RuntimeException("Failed to initialize MainViewModel due to: ${e.message}", e)
        }
    }

    private fun loadSavedFingerprints() {
        viewModelScope.launch {
            try {
                Log.d(TAG, "Loading saved fingerprints from repository...")
                val loadedFingerprints = repository.getAllFingerprintsMap()
                if (loadedFingerprints.isNotEmpty()) {
                    savedLocations.putAll(loadedFingerprints)
                    Log.d(TAG, "Loaded ${loadedFingerprints.size} saved locations into savedLocations map.")
                } else {
                    Log.d(TAG, "No saved locations found in the database.")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error loading saved fingerprints: ", e)
                // Decide cómo manejar este error. ¿Mostrar un mensaje al usuario? ¿Intentar de nuevo?
            }
        }
    }

    /**
     * Actualiza el estado de [_currentScan] con los resultados de un nuevo escaneo WiFi.
     * La UI observará los cambios en [currentScan].
     */
    fun updateScanResultsText(newText: String) {
        _scanResultsText.value = newText
    }
    fun setScanning(isScanning: Boolean) {
        _isScanningState.value = isScanning
    }
    fun updateCurrentScan(newScan: Map<String, Int>) {
        _currentScan.value = newScan
        Log.d(TAG, "ViewModel currentScan actualizada con ${newScan.size} redes.")
    }

    /**
     * Guarda la huella digital (scan actual) para un nombre de ubicación dado en la BD
     * y actualiza el mapa local `savedLocations`.
     */
    fun saveFingerprintAndLocationUi(locationName: String, scanToSave: Map<String, Int>): Boolean {
        if (locationName.isBlank() || scanToSave.isEmpty()) {
            Log.w(TAG, "Attempted to save empty location name or scan data.")
            return false
        }
        viewModelScope.launch {
            Log.d(TAG, "Saving fingerprint for location: $locationName")
            try {
                repository.saveFingerprint(locationName, scanToSave)
                savedLocations[locationName] = HashMap(scanToSave)
                Log.d(TAG, "Save operation for $locationName completed.")
            } catch (e: Exception) {
                Log.e(TAG, "Error saving fingerprint for $locationName", e)
            }
        }
        return true
    }

    fun saveLocationUiHelper(name: String, scanData: Map<String, Int>): Boolean {
        return saveFingerprintAndLocationUi(name, scanData)
    }

    fun clearAllFingerprints() {
        viewModelScope.launch {
            Log.d(TAG, "Clearing all fingerprints...")
            try {
                repository.clearAllData()
                _currentScan.value = emptyMap()
                savedLocations.clear()
                // ✅ Actualizamos el texto en la UI también
                _scanResultsText.value = "Todos los datos han sido borrados."
                Log.d(TAG, "Clear all data operation completed.")
            } catch (e: Exception) {
                Log.e(TAG, "Error clearing fingerprints", e)
            }
        }
    }
}

