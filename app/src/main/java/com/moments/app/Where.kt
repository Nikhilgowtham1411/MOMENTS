package com.moments.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Looper
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

fun canLocate(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

/** One reading of where the phone is, or null if location is off or not allowed. */
@SuppressLint("MissingPermission")
suspend fun whereAmI(ctx: Context): Location? {
    if (!canLocate(ctx)) return null
    val manager = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val providers = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
        .filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
    val last = providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
    if (last != null && System.currentTimeMillis() - last.time < 10 * 60_000) return last
    val provider = providers.firstOrNull() ?: return last
    return withTimeoutOrNull(8_000) {
        suspendCancellableCoroutine<Location?> { done ->
            runCatching {
                if (Build.VERSION.SDK_INT >= 30) {
                    val stop = CancellationSignal()
                    done.invokeOnCancellation { stop.cancel() }
                    manager.getCurrentLocation(provider, stop, ctx.mainExecutor) { done.resume(it) }
                } else {
                    @Suppress("DEPRECATION")
                    manager.requestSingleUpdate(provider, { done.resume(it) }, Looper.getMainLooper())
                }
            }.onFailure { done.resume(null) }
        }
    } ?: last
}
