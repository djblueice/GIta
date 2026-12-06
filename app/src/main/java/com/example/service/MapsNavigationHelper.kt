package com.example.service

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import com.example.data.model.DeliveryStop
import java.io.File
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

object MapsNavigationHelper {

    private const val TAG = "MapsNavHelper"
    private const val GOOGLE_MAPS_PACKAGE = "com.google.android.apps.maps"

    /**
     * Launches real-time turn-by-turn navigation in Google Maps for the specified stop.
     */
    fun navigateToStop(context: Context, stop: DeliveryStop): Boolean {
        val query = if (stop.hasValidCoordinates) {
            "${stop.latitude},${stop.longitude}"
        } else {
            URLEncoder.encode(stop.address, StandardCharsets.UTF_8.name())
        }

        val navUri = Uri.parse("google.navigation:q=$query&mode=d")
        val mapsIntent = Intent(Intent.ACTION_VIEW, navUri).apply {
            setPackage(GOOGLE_MAPS_PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return try {
            context.startActivity(mapsIntent)
            true
        } catch (_: ActivityNotFoundException) {
            // Fallback to generic geo/web Maps URL if Google Maps app isn't installed
            val webUri = Uri.parse(
                "https://www.google.com/maps/dir/?api=1&destination=$query&travelmode=driving"
            )
            try {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, webUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                true
            } catch (e: Exception) {
                Log.w(TAG, "Unable to launch navigation intent", e)
                false
            }
        }
    }

    /**
     * Opens the optimized circular multi-stop route in Google Maps Directions.
     * Google Maps URL supports up to 9 intermediate waypoints + destination.
     */
    fun openFullCircularRoute(
        context: Context,
        originLat: Double?,
        originLng: Double?,
        stops: List<DeliveryStop>
    ): Boolean {
        if (stops.isEmpty()) return false

        val capped = stops.take(10)
        val destinationStop = capped.last()
        val waypointStops = if (capped.size > 1) capped.dropLast(1) else emptyList()

        fun formatCoordOrAddress(stop: DeliveryStop): String {
            return if (stop.hasValidCoordinates) {
                "${stop.latitude},${stop.longitude}"
            } else {
                URLEncoder.encode(stop.address, StandardCharsets.UTF_8.name())
            }
        }

        val uriBuilder = Uri.Builder()
            .scheme("https")
            .authority("www.google.com")
            .path("/maps/dir/")
            .appendQueryParameter("api", "1")
            .appendQueryParameter("travelmode", "driving")
            .appendQueryParameter("dir_action", "navigate")

        if (originLat != null && originLng != null) {
            uriBuilder.appendQueryParameter("origin", "$originLat,$originLng")
        }
        uriBuilder.appendQueryParameter("destination", formatCoordOrAddress(destinationStop))

        if (waypointStops.isNotEmpty()) {
            val waypointsParam = waypointStops.joinToString("|") { formatCoordOrAddress(it) }
            uriBuilder.appendQueryParameter("waypoints", waypointsParam)
        }

        val urlUri = uriBuilder.build()
        val mapsIntent = Intent(Intent.ACTION_VIEW, urlUri).apply {
            setPackage(GOOGLE_MAPS_PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return try {
            context.startActivity(mapsIntent)
            true
        } catch (_: ActivityNotFoundException) {
            try {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, urlUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                true
            } catch (e: Exception) {
                Log.w(TAG, "Unable to launch full route Maps intent", e)
                false
            }
        }
    }

    /**
     * Writes KML content to app cache and opens Android Share/Open sheet for Google Earth.
     */
    fun shareKmlFile(context: Context, kmlContent: String, fileName: String): Boolean {
        return try {
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val outFile = File(exportDir, fileName)
            outFile.writeText(kmlContent, Charsets.UTF_8)

            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )

            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/vnd.google-earth.kml+xml"
                putExtra(Intent.EXTRA_STREAM, contentUri)
                putExtra(Intent.EXTRA_SUBJECT, "GiroConsegne - Percorso e Statistiche KML")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, "Apri con Google Earth o condividi KML").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to share KML file", e)
            false
        }
    }
}
