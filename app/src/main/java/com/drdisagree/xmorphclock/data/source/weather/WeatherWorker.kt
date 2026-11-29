package com.drdisagree.xmorphclock.data.source.weather

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.drdisagree.xmorphclock.domain.model.WeatherProvider
import com.drdisagree.xmorphclock.domain.model.WeatherStatus

class WeatherWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val store = WeatherStore(applicationContext)
        val settings = store.settings
        return try {
            store.setStatus(WeatherStatus.UPDATING)
            val location = LocationSource(applicationContext)
            val customLat = settings.latitude
            val customLon = settings.longitude
            val (latitude, longitude) = if (settings.hasCustomLocation && customLat != null && customLon != null && customLat.isFinite() && customLon.isFinite()) {
                customLat to customLon
            } else {
                val current = location.current() ?: return Result.retry().also { store.setStatus(WeatherStatus.NO_LOCATION) }
                current.latitude to current.longitude
            }
            val city = settings.locationName.takeIf { settings.hasCustomLocation && it.isNotEmpty() } ?: location.city(latitude, longitude)
            val weather = when (settings.provider) {
                WeatherProvider.OPEN_METEO -> null
                WeatherProvider.OPEN_WEATHER_MAP ->
                    OpenWeatherMapSource.fetch(applicationContext, latitude, longitude, settings.metric, settings.apiKey, city)
            } ?: OpenMeteoSource.fetch(applicationContext, latitude, longitude, settings.metric, city)
                ?: MetNorwaySource.fetch(applicationContext, latitude, longitude, settings.metric, city)
                ?: return Result.retry().also { store.setStatus(if (isOnline()) WeatherStatus.SERVICE_BUSY else WeatherStatus.NO_NETWORK) }
            store.publish(weather)
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            store.setStatus(WeatherStatus.SERVICE_BUSY)
            Result.retry()
        }
    }

    private fun isOnline(): Boolean {
        val connectivity = applicationContext.getSystemService(ConnectivityManager::class.java) ?: return false
        val capabilities = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
