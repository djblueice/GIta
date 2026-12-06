package com.example.service

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume

data class GeocodedLocation(
    val latitude: Double,
    val longitude: Double,
    val formattedAddress: String
)

object GeocodingService {

    suspend fun geocodeAddress(context: Context, rawAddress: String): Result<GeocodedLocation> =
        withContext(Dispatchers.IO) {
            val trimmed = rawAddress.trim()
            if (trimmed.length < 3) {
                return@withContext Result.failure(IllegalArgumentException("Indirizzo troppo breve"))
            }
            if (!Geocoder.isPresent()) {
                return@withContext Result.failure(
                    IllegalStateException("Servizio di geocodifica non disponibile su questo dispositivo")
                )
            }
            try {
                val geocoder = Geocoder(context, Locale.ITALY)
                val addresses = fetchFromLocationName(geocoder, trimmed)
                val first = addresses.firstOrNull()
                    ?: return@withContext Result.failure(
                        IllegalStateException("Indirizzo non trovato sulla mappa. Aggiungi città o CAP e riprova.")
                    )
                val formatted = buildFormattedAddress(first, trimmed)
                Result.success(
                    GeocodedLocation(
                        latitude = first.latitude,
                        longitude = first.longitude,
                        formattedAddress = formatted
                    )
                )
            } catch (e: Exception) {
                Result.failure(
                    IllegalStateException(
                        e.localizedMessage ?: "Errore durante la ricerca delle coordinate"
                    )
                )
            }
        }

    suspend fun reverseGeocode(context: Context, lat: Double, lng: Double): String? =
        withContext(Dispatchers.IO) {
            if (!Geocoder.isPresent()) return@withContext null
            try {
                val geocoder = Geocoder(context, Locale.ITALY)
                val results = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    suspendCancellableCoroutine { cont ->
                        geocoder.getFromLocation(lat, lng, 1, object : Geocoder.GeocodeListener {
                            override fun onGeocode(addresses: MutableList<Address>) {
                                cont.resume(addresses)
                            }

                            override fun onError(errorMessage: String?) {
                                cont.resume(emptyList())
                            }
                        })
                    }
                } else {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocation(lat, lng, 1) ?: emptyList()
                }
                results.firstOrNull()?.let { buildFormattedAddress(it, "") }?.takeIf { it.isNotBlank() }
            } catch (_: Exception) {
                null
            }
        }

    private suspend fun fetchFromLocationName(geocoder: Geocoder, query: String): List<Address> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            suspendCancellableCoroutine { cont ->
                geocoder.getFromLocationName(query, 1, object : Geocoder.GeocodeListener {
                    override fun onGeocode(addresses: MutableList<Address>) {
                        cont.resume(addresses)
                    }

                    override fun onError(errorMessage: String?) {
                        cont.resume(emptyList())
                    }
                })
            }
        } else {
            @Suppress("DEPRECATION")
            geocoder.getFromLocationName(query, 1) ?: emptyList()
        }
    }

    private fun buildFormattedAddress(address: Address, fallback: String): String {
        val line = address.getAddressLine(0)
        if (!line.isNullOrBlank()) return line.take(300)
        val parts = listOfNotNull(
            address.thoroughfare,
            address.subThoroughfare,
            address.postalCode,
            address.locality
        ).filter { it.isNotBlank() }
        return if (parts.isNotEmpty()) parts.joinToString(", ").take(300) else fallback.take(300)
    }
}
