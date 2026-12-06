package com.example.domain

import com.example.data.model.DailyWorkStats
import com.example.data.model.DeliveryStop
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object KmlExporter {

    private fun escapeXml(input: String): String =
        input
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")

    private fun formatIsoTimestamp(date: Date): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(date)
    }

    fun generateKml(
        originLat: Double?,
        originLng: Double?,
        pendingRoute: List<DeliveryStop>,
        completedDeliveries: List<DeliveryStop>,
        dailyStats: List<DailyWorkStats>
    ): String {
        val sb = StringBuilder()
        val exportDateStr = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ITALY).format(Date())

        val totalKmAllDays = dailyStats.sumOf { it.totalDistanceKm }
        val totalHoursAllDays = dailyStats.sumOf { it.workSeconds } / 3600.0

        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine("""<kml xmlns="http://www.opengis.net/kml/2.2">""")
        sb.appendLine("  <Document>")
        sb.appendLine("    <name>${escapeXml("GiroConsegne - Esportazione $exportDateStr")}</name>")
        sb.appendLine(
            "    <description>${
                escapeXml(
                    "Esportazione percorso circolare, cronologia consegne (${completedDeliveries.size}) e statistiche giornaliere (Km totali: ${
                        String.format(Locale.US, "%.2f", totalKmAllDays)
                    } km, Ore totali: ${
                        String.format(Locale.US, "%.2f", totalHoursAllDays)
                    } h)."
                )
            }</description>"
        )

        // KML Styles (Colors in KML are aabbggrr)
        sb.appendLine(
            """
            <Style id="originStyle">
              <IconStyle>
                <color>ff24bf0f</color>
                <scale>1.2</scale>
                <Icon><href>https://maps.google.com/mapfiles/kml/paddle/grn-stars.png</href></Icon>
              </IconStyle>
            </Style>
            <Style id="pendingStyle">
              <IconStyle>
                <color>fff6823b</color>
                <scale>1.1</scale>
                <Icon><href>https://maps.google.com/mapfiles/kml/paddle/blu-circle.png</href></Icon>
              </IconStyle>
            </Style>
            <Style id="completedStyle">
              <IconStyle>
                <color>ff81b910</color>
                <scale>1.0</scale>
                <Icon><href>https://maps.google.com/mapfiles/kml/paddle/grn-circle.png</href></Icon>
              </IconStyle>
            </Style>
            <Style id="circularRouteLine">
              <LineStyle>
                <color>ffeb6325</color>
                <width>4</width>
              </LineStyle>
            </Style>
            """.trimIndent()
        )

        // Folder 1: Active Optimized Circular Route
        sb.appendLine("    <Folder>")
        sb.appendLine("      <name>Percorso Circolare Attivo</name>")
        if (originLat != null && originLng != null) {
            sb.appendLine("      <Placemark>")
            sb.appendLine("        <name>Partenza (Posizione Attuale)</name>")
            sb.appendLine("        <styleUrl>#originStyle</styleUrl>")
            sb.appendLine("        <Point><coordinates>$originLng,$originLat,0</coordinates></Point>")
            sb.appendLine("      </Placemark>")
        }

        val validPending = pendingRoute.filter { it.hasValidCoordinates }
        validPending.forEachIndexed { idx, stop ->
            sb.appendLine("      <Placemark>")
            sb.appendLine("        <name>${escapeXml("${idx + 1}. ${stop.address}")}</name>")
            sb.appendLine("        <description>${escapeXml(buildStopDescription(stop))}</description>")
            sb.appendLine("        <styleUrl>#pendingStyle</styleUrl>")
            sb.appendLine("        <ExtendedData>")
            sb.appendLine("          <Data name=\"Stato\"><value>IN_CORSO</value></Data>")
            sb.appendLine("          <Data name=\"Ordine\"><value>${idx + 1}</value></Data>")
            sb.appendLine("          <Data name=\"Distanza_Tappa_Km\"><value>${String.format(Locale.US, "%.2f", stop.distanceFromPrevKm)}</value></Data>")
            sb.appendLine("          <Data name=\"Destinatario\"><value>${escapeXml(stop.recipientName)}</value></Data>")
            sb.appendLine("        </ExtendedData>")
            sb.appendLine("        <Point><coordinates>${stop.longitude},${stop.latitude},0</coordinates></Point>")
            sb.appendLine("      </Placemark>")
        }

        if (validPending.isNotEmpty()) {
            sb.appendLine("      <Placemark>")
            sb.appendLine("        <name>Tracciato Giro Circolare</name>")
            sb.appendLine("        <styleUrl>#circularRouteLine</styleUrl>")
            sb.appendLine("        <LineString>")
            sb.appendLine("          <tessellate>1</tessellate>")
            sb.append("          <coordinates>")
            if (originLat != null && originLng != null) {
                sb.append("$originLng,$originLat,0 ")
            }
            validPending.forEach { stop ->
                sb.append("${stop.longitude},${stop.latitude},0 ")
            }
            if (originLat != null && originLng != null) {
                sb.append("$originLng,$originLat,0")
            }
            sb.appendLine("</coordinates>")
            sb.appendLine("        </LineString>")
            sb.appendLine("      </Placemark>")
        }
        sb.appendLine("    </Folder>")

        // Folder 2: Completed Delivery History
        sb.appendLine("    <Folder>")
        sb.appendLine("      <name>Cronologia Consegne Completate</name>")
        completedDeliveries.filter { it.hasValidCoordinates }.forEach { stop ->
            val completedDate = stop.completedAt?.toDate() ?: stop.updatedAt?.toDate()
            sb.appendLine("      <Placemark>")
            sb.appendLine("        <name>${escapeXml("Consegnato: ${stop.address}")}</name>")
            sb.appendLine("        <description>${escapeXml(buildStopDescription(stop))}</description>")
            sb.appendLine("        <styleUrl>#completedStyle</styleUrl>")
            if (completedDate != null) {
                sb.appendLine("        <TimeStamp><when>${formatIsoTimestamp(completedDate)}</when></TimeStamp>")
            }
            sb.appendLine("        <ExtendedData>")
            sb.appendLine("          <Data name=\"Stato\"><value>COMPLETATA</value></Data>")
            sb.appendLine("          <Data name=\"Data\"><value>${escapeXml(stop.completedDateKey ?: stop.dateKey)}</value></Data>")
            sb.appendLine("          <Data name=\"Distanza_Tappa_Km\"><value>${String.format(Locale.US, "%.2f", stop.distanceFromPrevKm)}</value></Data>")
            sb.appendLine("          <Data name=\"Destinatario\"><value>${escapeXml(stop.recipientName)}</value></Data>")
            sb.appendLine("        </ExtendedData>")
            sb.appendLine("        <Point><coordinates>${stop.longitude},${stop.latitude},0</coordinates></Point>")
            sb.appendLine("      </Placemark>")
        }
        sb.appendLine("    </Folder>")

        // Folder 3: Daily Stats Summary
        sb.appendLine("    <Folder>")
        sb.appendLine("      <name>Statistiche Giornaliere</name>")
        val statsSummary = buildString {
            dailyStats.sortedByDescending { it.dateKey }.forEach { day ->
                val hours = day.workSeconds / 3600
                val mins = (day.workSeconds % 3600) / 60
                append("${day.dateKey}: ${String.format(Locale.US, "%.2f", day.totalDistanceKm)} km, ")
                append("${hours}h ${mins}m, ${day.completedCount} consegne\n")
            }
        }
        sb.appendLine("      <description>${escapeXml(statsSummary.ifBlank { "Nessuna statistica registrata." })}</description>")
        sb.appendLine("    </Folder>")

        sb.appendLine("  </Document>")
        sb.appendLine("</kml>")
        return sb.toString()
    }

    private fun buildStopDescription(stop: DeliveryStop): String = buildString {
        if (stop.recipientName.isNotBlank()) {
            append("Destinatario: ${stop.recipientName}\n")
        }
        append("Indirizzo: ${stop.address}\n")
        append("Distanza tratta: ${String.format(Locale.US, "%.2f", stop.distanceFromPrevKm)} km\n")
        if (stop.notes.isNotBlank()) {
            append("Note: ${stop.notes}")
        }
    }
}
