package com.ucab.unitywifiipsplugin

// En src/test/java/com/yourcompany/unitywifiipsplugin/UnityWifiBridgeTest.kt
import org.junit.Test
import org.junit.Assert.*
import kotlin.math.pow
import kotlin.math.sqrt

class UnityWifiBridgeLogicTest {

    // Necesitarías acceso a euclideanDistance, si es private, necesitarías hacerlo
    // internal o testearlo a través de un método público que lo use, o moverlo
    // a un objeto/clase accesible para test.
    // Para este ejemplo, asumamos que podemos llamarlo o tenemos una copia para test.
    private fun euclideanDistanceTest(fp1: Map<String, Int>, fp2: Map<String, Int>, defaultValue: Int = -100): Double {
        val allBssids = (fp1.keys + fp2.keys).distinct()
        var sumOfSquares = 0.0
        allBssids.forEach { bssid ->
            val rssi1 = fp1.getOrDefault(bssid, defaultValue)
            val rssi2 = fp2.getOrDefault(bssid, defaultValue)
            sumOfSquares += (rssi1 - rssi2).toDouble().pow(2)
        }
        return if (sumOfSquares > 0) sqrt(sumOfSquares) else 0.0
    }

    @Test
    fun euclideanDistance_calculatesCorrectly() {
        val fp1 = mapOf("bssid1" to -50, "bssid2" to -60)
        val fp2 = mapOf("bssid1" to -53, "bssid2" to -58) // (-3)^2 + (2)^2 = 9 + 4 = 13
        val expectedDistance = sqrt(13.0)
        assertEquals(expectedDistance, euclideanDistanceTest(fp1, fp2), 0.001)
    }

    @Test
    fun euclideanDistance_withMissingBssids() {
        val fp1 = mapOf("bssid1" to -50, "bssid2" to -70)
        val fp2 = mapOf("bssid1" to -50, "bssid3" to -80) // (-0)^2 + (-70 - (-100))^2 + (-100 - (-80))^2 = 0 + 30^2 + (-20)^2 = 900 + 400 = 1300
        val expectedDistance = sqrt(1300.0)
        assertEquals(expectedDistance, euclideanDistanceTest(fp1, fp2, -100), 0.001)
    }
}
