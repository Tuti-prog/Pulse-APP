package com.example.data.integrations

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

private const val TAG = "DailyContextRepo"

@JsonClass(generateAdapter = true)
data class DolarQuoteDto(
    val casa: String? = null,
    val nombre: String? = null,
    val compra: Double? = null,
    val venta: Double? = null,
    val fechaActualizacion: String? = null,
)

@JsonClass(generateAdapter = true)
data class OpenMeteoResponse(
    val current: OpenMeteoCurrent? = null,
    val daily: OpenMeteoDaily? = null,
)

@JsonClass(generateAdapter = true)
data class OpenMeteoCurrent(
    @Json(name = "temperature_2m") val temperature2m: Double? = null,
    @Json(name = "weather_code") val weatherCode: Int? = null,
)

@JsonClass(generateAdapter = true)
data class OpenMeteoDaily(
    @Json(name = "temperature_2m_max") val tempMax: List<Double>? = null,
    @Json(name = "temperature_2m_min") val tempMin: List<Double>? = null,
    @Json(name = "precipitation_probability_max") val precipProbMax: List<Int>? = null,
)

interface DolarApiService {
    @GET("v1/dolares")
    suspend fun getDolares(): List<DolarQuoteDto>
}

interface OpenMeteoService {
    @GET("v1/forecast")
    suspend fun getForecast(
        @Query("latitude") latitude: Double,
        @Query("longitude") longitude: Double,
        @Query("current") current: String = "temperature_2m,weather_code",
        @Query("daily") daily: String = "temperature_2m_max,temperature_2m_min,precipitation_probability_max",
        @Query("forecast_days") forecastDays: Int = 1,
        @Query("timezone") timezone: String = "auto",
    ): OpenMeteoResponse
}

data class ExchangeRateSnapshot(
    val oficialSell: Double,
    val mepSell: Double,
    val blueSell: Double,
    val updatedLabel: String,
) {
    val preferredUsdToArs: Double
        get() = when {
            mepSell > 0.0 -> mepSell
            blueSell > 0.0 -> blueSell
            oficialSell > 0.0 -> oficialSell
            else -> 0.0
        }

    fun rateFor(kind: String): Double = when (kind.uppercase(java.util.Locale.US)) {
        "OFICIAL" -> if (oficialSell > 0.0) oficialSell else preferredUsdToArs
        "BLUE" -> if (blueSell > 0.0) blueSell else preferredUsdToArs
        else -> preferredUsdToArs
    }
}

data class WeatherSnapshot(
    val temperatureC: Int,
    val minC: Int,
    val maxC: Int,
    val rainChancePercent: Int,
    val conditionLabel: String,
    val materialAdvice: String?,
    val usingDeviceLocation: Boolean,
)

class DailyContextRepository(context: Context) {

    private val appContext = context.applicationContext

    private val moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val okHttp = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    private val dolarApi: DolarApiService by lazy {
        Retrofit.Builder()
            .baseUrl("https://dolarapi.com/")
            .client(okHttp)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(DolarApiService::class.java)
    }

    private val weatherApi: OpenMeteoService by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.open-meteo.com/")
            .client(okHttp)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(OpenMeteoService::class.java)
    }

    suspend fun fetchExchangeRates(): Result<ExchangeRateSnapshot> = withContext(Dispatchers.IO) {
        try {
            val quotes = dolarApi.getDolares()
            val oficial = quotes.firstOrNull { it.casa.equals("oficial", true) }?.venta ?: 0.0
            val mep = quotes.firstOrNull { it.casa.equals("bolsa", true) }?.venta ?: 0.0
            val blue = quotes.firstOrNull { it.casa.equals("blue", true) }?.venta ?: 0.0
            val updated = quotes.firstOrNull { !it.fechaActualizacion.isNullOrBlank() }?.fechaActualizacion
                ?.take(16)?.replace("T", " ") ?: "Hoy"
            Result.success(
                ExchangeRateSnapshot(
                    oficialSell = oficial,
                    mepSell = mep,
                    blueSell = blue,
                    updatedLabel = updated,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed fetching exchange rates", e)
            Result.failure(e)
        }
    }

    fun hasCoarseLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    suspend fun fetchWeather(): Result<WeatherSnapshot> = withContext(Dispatchers.IO) {
        try {
            val hasLoc = hasCoarseLocationPermission()
            var lat = -34.6037
            var lon = -58.3816
            var usedDeviceLoc = false

            if (hasLoc) {
                val loc = getLastCoarseLocation()
                if (loc != null) {
                    lat = loc.first
                    lon = loc.second
                    usedDeviceLoc = true
                }
            }

            val resp = weatherApi.getForecast(latitude = lat, longitude = lon)
            val temp = (resp.current?.temperature2m ?: 20.0).toInt()
            val maxC = (resp.daily?.tempMax?.firstOrNull() ?: temp.toDouble()).toInt()
            val minC = (resp.daily?.tempMin?.firstOrNull() ?: temp.toDouble()).toInt()
            val rain = resp.daily?.precipProbMax?.firstOrNull() ?: 0
            val code = resp.current?.weatherCode ?: 0
            val condition = describeWeatherCode(code)

            val advice = when {
                rain >= 45 -> "Probabilidad de lluvia ($rain%): lleva paraguas o piloto."
                temp <= 13 -> "Día fresco ($temp°C): suma abrigo a tus materiales."
                temp >= 29 -> "Calor hoy ($maxC°C máx): lleva botella de agua."
                else -> null
            }

            Result.success(
                WeatherSnapshot(
                    temperatureC = temp,
                    minC = minC,
                    maxC = maxC,
                    rainChancePercent = rain,
                    conditionLabel = condition,
                    materialAdvice = advice,
                    usingDeviceLocation = usedDeviceLoc,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed fetching weather", e)
            Result.failure(e)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun getLastCoarseLocation(): Pair<Double, Double>? {
        return suspendCancellableCoroutine { cont ->
            val client = LocationServices.getFusedLocationProviderClient(appContext)
            client.lastLocation
                .addOnSuccessListener { location ->
                    if (cont.isActive) {
                        cont.resume(location?.let { it.latitude to it.longitude })
                    }
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(null)
                }
        }
    }

    private fun describeWeatherCode(code: Int): String = when (code) {
        0 -> "Despejado"
        1, 2 -> "Algo nublado"
        3 -> "Nublado"
        45, 48 -> "Niebla"
        51, 53, 55, 61, 63, 65, 80, 81, 82 -> "Lluvia"
        95, 96, 99 -> "Tormenta"
        else -> "Variable"
    }
}
