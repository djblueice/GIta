package com.example.domain

import com.example.data.model.DeliveryStop
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class OptimizedStop(
    val stop: DeliveryStop,
    val orderIndex: Int,
    val distanceFromPrevKm: Double
)

data class OptimizedRouteResult(
    val orderedStops: List<OptimizedStop>,
    val deliveryPathKm: Double,
    val returnToOriginKm: Double,
    val totalCircularLoopKm: Double,
    val estimatedMinutes: Int
)

object RouteOptimizer {

    private const val EARTH_RADIUS_KM = 6371.0

    fun haversineKm(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val radLat1 = Math.toRadians(lat1)
        val radLat2 = Math.toRadians(lat2)

        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(radLat1) * cos(radLat2) * sin(dLng / 2) * sin(dLng / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return EARTH_RADIUS_KM * c
    }

    /**
     * Generates a circular, non-overlapping route starting from (originLat, originLng):
     * 1. Anchors the nearest pending delivery stop as Stop #1 ("iniziando dalla consegna più vicina").
     * 2. Constructs an initial Nearest-Neighbor chain through all remaining stops.
     * 3. Applies 2-opt local optimization on the closed loop [Origin -> S1 -> ... -> Sn -> Origin]
     *    while keeping S1 anchored as the nearest first stop, untangling crossing edges to form
     *    a circular route that avoids passing twice through the same zone.
     */
    fun optimizeCircularRoute(
        originLat: Double,
        originLng: Double,
        stops: List<DeliveryStop>
    ): OptimizedRouteResult {
        if (stops.isEmpty()) {
            return OptimizedRouteResult(
                orderedStops = emptyList(),
                deliveryPathKm = 0.0,
                returnToOriginKm = 0.0,
                totalCircularLoopKm = 0.0,
                estimatedMinutes = 0
            )
        }

        if (stops.size == 1) {
            val single = stops.first()
            val d = haversineKm(originLat, originLng, single.latitude, single.longitude)
            val estMin = ((d / 30.0) * 60.0 + 3.0).toInt().coerceAtLeast(1)
            return OptimizedRouteResult(
                orderedStops = listOf(OptimizedStop(single, 0, d)),
                deliveryPathKm = d,
                returnToOriginKm = d,
                totalCircularLoopKm = d * 2.0,
                estimatedMinutes = estMin
            )
        }

        // Step 1: Pick the stop closest to the driver's starting position
        val remaining = stops.toMutableList()
        val firstStop = remaining.minByOrNull { s ->
            haversineKm(originLat, originLng, s.latitude, s.longitude)
        } ?: remaining.first()
        remaining.remove(firstStop)

        val tour = mutableListOf(firstStop)
        var curLat = firstStop.latitude
        var curLng = firstStop.longitude

        // Step 2: Nearest-Neighbor greedy seed
        while (remaining.isNotEmpty()) {
            val next = remaining.minByOrNull { s ->
                haversineKm(curLat, curLng, s.latitude, s.longitude)
            }!!
            tour.add(next)
            remaining.remove(next)
            curLat = next.latitude
            curLng = next.longitude
        }

        // Step 3: 2-opt untangling on the closed loop [Origin -> tour[0] -> ... -> tour[n-1] -> Origin]
        // Keep tour[0] (the closest stop to Origin) anchored at index 0, and optimize indices 1..n-1
        // against the full closed loop including the return leg to Origin.
        if (tour.size >= 3) {
            var improved = true
            var iterations = 0
            val maxIterations = 200
            while (improved && iterations < maxIterations) {
                improved = false
                iterations++
                for (i in 1 until tour.size - 1) {
                    for (j in i + 1 until tour.size) {
                        val a = tour[i - 1]
                        val b = tour[i]
                        val c = tour[j]
                        val dLat = if (j + 1 < tour.size) tour[j + 1].latitude else originLat
                        val dLng = if (j + 1 < tour.size) tour[j + 1].longitude else originLng

                        val currentDist =
                            haversineKm(a.latitude, a.longitude, b.latitude, b.longitude) +
                                haversineKm(c.latitude, c.longitude, dLat, dLng)

                        val swappedDist =
                            haversineKm(a.latitude, a.longitude, c.latitude, c.longitude) +
                                haversineKm(b.latitude, b.longitude, dLat, dLng)

                        if (swappedDist + 1e-6 < currentDist) {
                            reverseSubList(tour, i, j)
                            improved = true
                        }
                    }
                }
            }
        }

        // Step 4: Build result with exact leg distances
        var prevLat = originLat
        var prevLng = originLng
        var deliveryPathKm = 0.0
        val resultStops = tour.mapIndexed { index, stop ->
            val legKm = haversineKm(prevLat, prevLng, stop.latitude, stop.longitude)
            deliveryPathKm += legKm
            prevLat = stop.latitude
            prevLng = stop.longitude
            OptimizedStop(
                stop = stop,
                orderIndex = index,
                distanceFromPrevKm = legKm
            )
        }

        val returnKm = haversineKm(prevLat, prevLng, originLat, originLng)
        val totalLoopKm = deliveryPathKm + returnKm
        // Urban/suburban car average ~30 km/h + ~3 min per stop
        val estimatedMinutes = ((deliveryPathKm / 30.0) * 60.0 + tour.size * 3.0).toInt().coerceAtLeast(1)

        return OptimizedRouteResult(
            orderedStops = resultStops,
            deliveryPathKm = deliveryPathKm,
            returnToOriginKm = returnKm,
            totalCircularLoopKm = totalLoopKm,
            estimatedMinutes = estimatedMinutes
        )
    }

    private fun <T> reverseSubList(list: MutableList<T>, start: Int, end: Int) {
        var left = start
        var right = end
        while (left < right) {
            val tmp = list[left]
            list[left] = list[right]
            list[right] = tmp
            left++
            right--
        }
    }
}
