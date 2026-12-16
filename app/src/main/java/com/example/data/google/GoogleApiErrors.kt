package com.example.data.google

import android.util.Log
import org.json.JSONObject
import retrofit2.Response
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

private const val DEFAULT_GCP_PROJECT = "gen-lang-client-0146076987"
private val ACTIVATION_URL_REGEX = Regex("https://console\\.(?:developers|cloud)\\.google\\.com/[^\\s\"'<>]+")

class GoogleApiHttpException(
    val httpCode: Int,
    val apiStatus: String?,
    val rawDetail: String?,
    val activationUrl: String? = null,
    userMessage: String,
) : IllegalStateException(userMessage) {

    fun isAuthExpired(): Boolean = httpCode == 401

    fun isInsufficientScope(): Boolean {
        if (httpCode != 403) return false
        val combined = "${apiStatus.orEmpty()} ${rawDetail.orEmpty()}".lowercase(Locale.US)
        return "insufficient" in combined ||
            "access_token_scope_insufficient" in combined ||
            "insufficientpermissions" in combined
    }

    fun isApiDisabled(): Boolean {
        if (httpCode != 403) return false
        val combined = "${apiStatus.orEmpty()} ${rawDetail.orEmpty()}".lowercase(Locale.US)
        return "service_disabled" in combined ||
            "accessnotconfigured" in combined ||
            "has not been used" in combined ||
            "is disabled" in combined
    }
}

fun defaultApiLibraryUrl(serviceName: String): String {
    val apiSlug = when {
        serviceName.contains("Calendar", ignoreCase = true) -> "calendar-json.googleapis.com"
        serviceName.contains("Tasks", ignoreCase = true) -> "tasks.googleapis.com"
        serviceName.contains("Sheets", ignoreCase = true) -> "sheets.googleapis.com"
        else -> ""
    }
    return if (apiSlug.isNotEmpty()) {
        "https://console.cloud.google.com/apis/library/$apiSlug?project=$DEFAULT_GCP_PROJECT"
    } else {
        "https://console.cloud.google.com/apis/library?project=$DEFAULT_GCP_PROJECT"
    }
}

fun parseGoogleErrorBody(rawBody: String?): Pair<String?, String?> {
    if (rawBody.isNullOrBlank()) return null to null
    return try {
        val root = JSONObject(rawBody)
        val err = root.optJSONObject("error") ?: return null to rawBody.take(220)
        val status = err.optString("status", "").ifBlank {
            err.optJSONArray("errors")
                ?.optJSONObject(0)
                ?.optString("reason", "")
                ?.ifBlank { null }
        }
        val msg = err.optString("message", "").ifBlank { null }
        status to msg
    } catch (_: Exception) {
        null to rawBody.take(220)
    }
}

fun extractActivationUrl(serviceName: String, rawBody: String?, googleMessage: String?): String {
    val fromMessage = googleMessage?.let { ACTIVATION_URL_REGEX.find(it)?.value }
    val fromRaw = rawBody?.let { ACTIVATION_URL_REGEX.find(it)?.value }
    return fromMessage ?: fromRaw ?: defaultApiLibraryUrl(serviceName)
}

fun <T> Response<T>.toGoogleHttpException(
    serviceName: String,
    fallbackMessage: String,
    logTag: String = "GoogleApi",
): GoogleApiHttpException {
    val raw = try {
        errorBody()?.string()
    } catch (_: Exception) {
        null
    }
    val (apiStatus, googleMessage) = parseGoogleErrorBody(raw)
    val httpCode = code()
    Log.w(logTag, "$serviceName HTTP $httpCode ($apiStatus): $googleMessage | raw=${raw?.take(400)}")

    val combinedLower = "${apiStatus.orEmpty()} ${googleMessage.orEmpty()}".lowercase(Locale.US)
    val isDisabled = httpCode == 403 && (
        "disabled" in combinedLower ||
            "accessnotconfigured" in combinedLower ||
            "not been used" in combinedLower ||
            "service_disabled" in combinedLower
        )
    val activationUrl = if (isDisabled) extractActivationUrl(serviceName, raw, googleMessage) else null

    val userMessage = when {
        httpCode == 401 ->
            "Sesión de $serviceName vencida (401). Vuelve a conectar tu cuenta."
        httpCode == 403 && ("insufficient" in combinedLower || "scope" in combinedLower) ->
            "Faltan permisos de $serviceName (403). Autoriza Google Workspace nuevamente."
        isDisabled ->
            "Falta habilitar la API de $serviceName en tu proyecto de Google Cloud."
        httpCode == 404 ->
            "No se encontró el recurso en $serviceName (404)."
        !googleMessage.isNullOrBlank() ->
            "$fallbackMessage ($httpCode): ${googleMessage.take(120)}"
        else ->
            "$fallbackMessage ($httpCode)."
    }

    return GoogleApiHttpException(
        httpCode = httpCode,
        apiStatus = apiStatus,
        rawDetail = googleMessage ?: raw,
        activationUrl = activationUrl,
        userMessage = userMessage,
    )
}

fun parseIsoTimestampMillis(raw: String?, fallbackNowOnEmpty: Boolean = false): Long {
    if (raw.isNullOrBlank()) return if (fallbackNowOnEmpty) System.currentTimeMillis() else 0L
    val trimmed = raw.trim()
    val normalized = trimmed.replace(Regex("(\\.\\d+)(?=(Z|[+-]\\d{2}:?\\d{2})?$)"), "")
    val patterns = listOf(
        "yyyy-MM-dd'T'HH:mm:ssXXX" to false,
        "yyyy-MM-dd'T'HH:mm:ss'Z'" to true,
        "yyyy-MM-dd'T'HH:mm:ssZ" to false,
        "yyyy-MM-dd'T'HH:mm" to false,
        "yyyy-MM-dd" to false,
    )
    for ((pattern, forceUtc) in patterns) {
        try {
            val sdf = SimpleDateFormat(pattern, Locale.US)
            if (forceUtc) {
                sdf.timeZone = TimeZone.getTimeZone("UTC")
            }
            val parsed = sdf.parse(normalized)
            if (parsed != null) return parsed.time
        } catch (_: Exception) {
            // Try next pattern
        }
    }
    return if (fallbackNowOnEmpty) System.currentTimeMillis() else 0L
}
