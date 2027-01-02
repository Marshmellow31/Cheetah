package org.opensense.app.garage

import android.annotation.SuppressLint
import android.content.Context
import android.location.*
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.roundToInt

/**
 * How fast the phone moves, from GPS. The car's own speed message was never confirmed in a real car and comes only when it changes,
 * so this is the speed that is shown; the car's is used when there is no GPS. Followed only while a screen that shows it is open, or while
 * driving if the user switched on "Louder as I go faster".
 */
object PhoneSpeed {
    /** In km/h; null without a recent reading. */
    val kmh = MutableStateFlow<Int?>(null)
    private var heardAt = 0L; private var followers = 0
    fun heard(location: Location) {
        if (!location.hasSpeed()) return
        val age = SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos
        if (age !in 0..STALE * 1_000_000) return
        heardAt = SystemClock.elapsedRealtime()
        // Standing still, GPS wanders a little. Below walking pace that is not driving.
        kmh.value = location.speed.takeIf { it >= 1f }?.let { (it * 3.6f).roundToInt() } ?: 0
    }
    /** An old speed is worse than none, for example in a tunnel. */
    fun forgetOld() { if (kmh.value != null && SystemClock.elapsedRealtime() - heardAt > STALE) kmh.value = null }
    /** @return what ends it again. */
    @SuppressLint("MissingPermission") fun follow(context: Context): () -> Unit {
        val manager = context.getSystemService(LocationManager::class.java)
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) = heard(location)
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }
        if (TripService.permitted(context)) listOfNotNull(LocationManager.GPS_PROVIDER, if (Build.VERSION.SDK_INT >= 31) LocationManager.FUSED_PROVIDER else null).forEach { provider ->
            runCatching { manager.requestLocationUpdates(provider, 500L, 0f, listener, Looper.getMainLooper()) } }
        followers++; var ended = false
        return { if (!ended) { ended = true; runCatching { manager.removeUpdates(listener) }; if (--followers == 0) kmh.value = null } }
    }
    private const val STALE = 5_000L
}
