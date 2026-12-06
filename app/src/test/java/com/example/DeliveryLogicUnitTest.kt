package com.example

import com.example.data.model.DailyWorkStats
import com.example.data.model.DeliveryStatus
import com.example.data.model.DeliveryStop
import com.example.domain.AddressParser
import com.example.domain.KmlExporter
import com.example.domain.RouteOptimizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeliveryLogicUnitTest {

    @Test
    fun routeOptimizer_startsAtNearestStop_andBuildsCircularLoop() {
        // Origin: Milano Centro (45.4642, 9.1900)
        val originLat = 45.4642
        val originLng = 9.1900

        // Nearest stop is stopNear (45.4660, 9.1920)
        // Other stops form a square around Milano so a circular loop avoids crisscrossing
        val stopNear = DeliveryStop(id = "near", address = "Via A", latitude = 45.4660, longitude = 9.1920)
        val stopNorth = DeliveryStop(id = "north", address = "Via B", latitude = 45.4900, longitude = 9.1900)
        val stopEast = DeliveryStop(id = "east", address = "Via C", latitude = 45.4650, longitude = 9.2300)
        val stopSouth = DeliveryStop(id = "south", address = "Via D", latitude = 45.4400, longitude = 9.1900)

        val result = RouteOptimizer.optimizeCircularRoute(
            originLat = originLat,
            originLng = originLng,
            stops = listOf(stopSouth, stopEast, stopNorth, stopNear)
        )

        assertEquals(4, result.orderedStops.size)
        assertEquals("near", result.orderedStops.first().stop.id)
        assertTrue(result.deliveryPathKm > 0.0)
        assertTrue(result.totalCircularLoopKm >= result.deliveryPathKm)
    }

    @Test
    fun addressParser_extractsItalianStreetAndCap() {
        val sampleLabel = """
            BRT CORRIERE ESPRESSO
            TRACKING: 123456789012
            DESTINATARIO: Giulia Bianchi
            Via Giuseppe Garibaldi 48
            20121 Milano MI
            PESO: 2.5 KG
        """.trimIndent()

        val parsed = AddressParser.parse(sampleLabel)
        assertEquals("Via Giuseppe Garibaldi 48, 20121 Milano MI", parsed.address)
        assertEquals("Giulia Bianchi", parsed.recipientName)
    }

    @Test
    fun kmlExporter_producesValidKml22WithEscaping() {
        val pending = listOf(
            DeliveryStop(
                id = "s1",
                address = "Via Roma 10 & Co",
                recipientName = "Mario <Rossi>",
                latitude = 45.4642,
                longitude = 9.1900,
                status = DeliveryStatus.PENDING.name,
                distanceFromPrevKm = 1.5
            )
        )
        val completed = listOf(
            DeliveryStop(
                id = "s2",
                address = "Corso Buenos Aires 50",
                recipientName = "Anna Verdi",
                latitude = 45.4780,
                longitude = 9.2100,
                status = DeliveryStatus.COMPLETED.name,
                distanceFromPrevKm = 2.3,
                dateKey = "2026-12-06",
                completedDateKey = "2026-12-06"
            )
        )
        val stats = listOf(
            DailyWorkStats(
                id = "2026-12-06",
                dateKey = "2026-12-06",
                workSeconds = 7200L,
                totalDistanceKm = 15.4,
                completedCount = 3L
            )
        )

        val kml = KmlExporter.generateKml(45.4642, 9.1900, pending, completed, stats)
        assertTrue(kml.contains("<kml xmlns=\"http://www.opengis.net/kml/2.2\">"))
        assertTrue(kml.contains("Via Roma 10 &amp; Co"))
        assertTrue(kml.contains("Mario &lt;Rossi&gt;"))
        assertTrue(kml.contains("<LineString>"))
        assertTrue(kml.contains("15.40 km"))
    }
}
