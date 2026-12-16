package com.example.data.calendar

import android.accounts.Account
import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.data.google.parseIsoTimestampMillis
import com.example.data.google.toGoogleHttpException
import com.example.model.CalendarEventItem
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "GoogleCalendarRepo"

object GoogleWorkspaceScopes {
    const val CALENDAR = "https://www.googleapis.com/auth/calendar"
    const val TASKS = "https://www.googleapis.com/auth/tasks"
    const val SHEETS = "https://www.googleapis.com/auth/spreadsheets"

    val ALL_PC = listOf(CALENDAR, TASKS, SHEETS)
}

sealed interface CalendarAuthorizationOutcome {
    data class Authorized(
        val accessToken: String,
        val grantedScopes: Set<String>,
        val hasCalendar: Boolean,
        val hasTasks: Boolean,
        val hasSheets: Boolean,
    ) : CalendarAuthorizationOutcome

    data class NeedsConsent(val pendingIntent: PendingIntent) : CalendarAuthorizationOutcome
    data class Failed(val message: String, val statusCode: Int? = null) : CalendarAuthorizationOutcome
}

sealed interface ConsentExtractionResult {
    data class Authorized(
        val accessToken: String,
        val grantedScopes: Set<String>,
        val hasCalendar: Boolean,
        val hasTasks: Boolean,
        val hasSheets: Boolean,
    ) : ConsentExtractionResult

    data object Cancelled : ConsentExtractionResult
    data class Failed(val message: String) : ConsentExtractionResult
}

class GoogleCalendarRepository(context: Context) {

    private val appContext = context.applicationContext

    private val api: GoogleCalendarApi by lazy {
        val moshi = Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
        Retrofit.Builder()
            .baseUrl("https://www.googleapis.com/")
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(GoogleCalendarApi::class.java)
    }

    suspend fun authorizeWorkspace(
        userEmail: String,
        interactiveFallback: Boolean,
        requiredScopes: List<String> = GoogleWorkspaceScopes.ALL_PC,
    ): CalendarAuthorizationOutcome {
        val workspaceResult = authorizeScopes(requiredScopes, userEmail)
        if (workspaceResult is CalendarAuthorizationOutcome.Authorized) {
            return workspaceResult
        }
        if (!interactiveFallback && requiredScopes.size > 1) {
            // Silent startup fallback: check if Calendar alone was previously authorized
            val calendarOnly = authorizeScopes(listOf(GoogleWorkspaceScopes.CALENDAR), userEmail)
            if (calendarOnly is CalendarAuthorizationOutcome.Authorized) {
                return calendarOnly
            }
        }
        return workspaceResult
    }

    suspend fun authorizeScopes(
        scopes: List<String>,
        userEmail: String,
    ): CalendarAuthorizationOutcome = withContext(Dispatchers.IO) {
        try {
            val result = executeAuthorize(scopes, userEmail)
            val token = result.accessToken
            val pending = result.pendingIntent
            if (result.hasResolution() && pending != null) {
                return@withContext CalendarAuthorizationOutcome.NeedsConsent(pending)
            }
            if (!result.hasResolution() && !token.isNullOrBlank()) {
                val granted = resolveGrantedScopes(result, scopes)
                val missing = scopes.filter { it !in granted }
                if (missing.isNotEmpty()) {
                    // Check explicitly for any ungranted scopes so incremental consent triggers properly
                    val missingResult = executeAuthorize(missing, userEmail)
                    val missingPending = missingResult.pendingIntent
                    if (missingResult.hasResolution() && missingPending != null) {
                        return@withContext CalendarAuthorizationOutcome.NeedsConsent(missingPending)
                    }
                    val mergedGranted = granted + resolveGrantedScopes(missingResult, missing)
                    val finalToken = missingResult.accessToken?.takeIf { it.isNotBlank() } ?: token
                    return@withContext CalendarAuthorizationOutcome.Authorized(
                        accessToken = finalToken,
                        grantedScopes = mergedGranted,
                        hasCalendar = GoogleWorkspaceScopes.CALENDAR in mergedGranted,
                        hasTasks = GoogleWorkspaceScopes.TASKS in mergedGranted,
                        hasSheets = GoogleWorkspaceScopes.SHEETS in mergedGranted,
                    )
                }
                return@withContext CalendarAuthorizationOutcome.Authorized(
                    accessToken = token,
                    grantedScopes = granted,
                    hasCalendar = GoogleWorkspaceScopes.CALENDAR in granted,
                    hasTasks = GoogleWorkspaceScopes.TASKS in granted,
                    hasSheets = GoogleWorkspaceScopes.SHEETS in granted,
                )
            }
            if (pending != null) {
                CalendarAuthorizationOutcome.NeedsConsent(pending)
            } else {
                CalendarAuthorizationOutcome.Failed("No se pudo obtener permiso para Google Workspace.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            Log.e(TAG, "Google authorization ApiException status=${e.statusCode}", e)
            CalendarAuthorizationOutcome.Failed(
                message = mapApiExceptionMessage(e),
                statusCode = e.statusCode,
            )
        } catch (e: Exception) {
            Log.e(TAG, "Google authorization failed", e)
            CalendarAuthorizationOutcome.Failed(
                message = e.localizedMessage ?: "Error al autorizar Google Workspace.",
            )
        }
    }

    private suspend fun executeAuthorize(
        scopes: List<String>,
        userEmail: String,
    ): AuthorizationResult {
        val cleanEmail = userEmail.trim()
        if (cleanEmail.isNotEmpty()) {
            try {
                return awaitAuthorizeRequest(
                    AuthorizationRequest.builder()
                        .setRequestedScopes(scopes.map { Scope(it) })
                        .setAccount(Account(cleanEmail, "com.google"))
                        .build(),
                )
            } catch (e: ApiException) {
                Log.w(TAG, "Authorize with explicit account failed (status=${e.statusCode}), retrying default account", e)
            }
        }
        return awaitAuthorizeRequest(
            AuthorizationRequest.builder()
                .setRequestedScopes(scopes.map { Scope(it) })
                .build(),
        )
    }

    private suspend fun awaitAuthorizeRequest(request: AuthorizationRequest): AuthorizationResult =
        suspendCancellableCoroutine { cont ->
            Identity.getAuthorizationClient(appContext)
                .authorize(request)
                .addOnSuccessListener { authResult ->
                    if (cont.isActive) cont.resume(authResult)
                }
                .addOnFailureListener { e ->
                    if (cont.isActive) cont.resumeWithException(e)
                }
        }

    fun extractConsentResult(
        resultCode: Int,
        data: Intent?,
        requestedScopes: List<String> = GoogleWorkspaceScopes.ALL_PC,
    ): ConsentExtractionResult {
        if (resultCode == Activity.RESULT_CANCELED && data == null) {
            return ConsentExtractionResult.Cancelled
        }
        return try {
            val result = Identity.getAuthorizationClient(appContext)
                .getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (token.isNullOrBlank()) {
                if (resultCode == Activity.RESULT_CANCELED) {
                    ConsentExtractionResult.Cancelled
                } else {
                    ConsentExtractionResult.Failed("Google no devolvió un token de acceso válido.")
                }
            } else {
                val granted = resolveGrantedScopes(result, requestedScopes)
                ConsentExtractionResult.Authorized(
                    accessToken = token,
                    grantedScopes = granted,
                    hasCalendar = GoogleWorkspaceScopes.CALENDAR in granted,
                    hasTasks = GoogleWorkspaceScopes.TASKS in granted,
                    hasSheets = GoogleWorkspaceScopes.SHEETS in granted,
                )
            }
        } catch (e: ApiException) {
            Log.e(TAG, "Consent result ApiException status=${e.statusCode}", e)
            if (e.statusCode == CommonStatusCodes.CANCELED || resultCode == Activity.RESULT_CANCELED) {
                ConsentExtractionResult.Cancelled
            } else {
                ConsentExtractionResult.Failed(mapApiExceptionMessage(e))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed extracting Google authorization result", e)
            ConsentExtractionResult.Failed(e.localizedMessage ?: "No se pudo completar la autorización de Google.")
        }
    }

    private fun resolveGrantedScopes(
        result: AuthorizationResult,
        requestedScopes: List<String>,
    ): Set<String> {
        val reported = result.grantedScopes.orEmpty().toSet()
        // Play Services reports exact granted scope URIs when granular/standard consent completes.
        return if (reported.isNotEmpty()) reported else requestedScopes.toSet()
    }

    private fun mapApiExceptionMessage(e: ApiException): String = when (e.statusCode) {
        CommonStatusCodes.NETWORK_ERROR ->
            "Error de red al conectar con Google Play Services (código 7)."
        CommonStatusCodes.DEVELOPER_ERROR ->
            "Configuración OAuth incompatible para esta compilación (código 10)."
        CommonStatusCodes.SIGN_IN_REQUIRED ->
            "Debes volver a iniciar sesión con tu cuenta de Google (código 4)."
        CommonStatusCodes.CANCELED ->
            "Autorización de Google cancelada."
        else ->
            "Error al autorizar Google Workspace (código ${e.statusCode}): ${e.localizedMessage ?: "reintenta nuevamente"}"
    }

    suspend fun fetchEvents(
        accessToken: String,
        startMillis: Long,
        endMillis: Long,
    ): Result<List<CalendarEventItem>> = withContext(Dispatchers.IO) {
        try {
            val response = api.listPrimaryEvents(
                bearerAuth = "Bearer $accessToken",
                timeMin = toIso8601Utc(startMillis),
                timeMax = toIso8601Utc(endMillis),
            )
            if (response.isSuccessful) {
                val items = response.body()?.items.orEmpty().mapNotNull { dto ->
                    val id = dto.id ?: return@mapNotNull null
                    if (dto.status.equals("cancelled", ignoreCase = true)) return@mapNotNull null
                    val startMs = parseIsoTimestampMillis(
                        dto.start?.dateTime ?: dto.start?.date,
                        fallbackNowOnEmpty = true,
                    )
                    val parsedEndMs = parseIsoTimestampMillis(
                        dto.end?.dateTime ?: dto.end?.date,
                        fallbackNowOnEmpty = false,
                    )
                    val endMs = if (parsedEndMs > startMs) parsedEndMs else startMs + 1_800_000L
                    CalendarEventItem(
                        id = id,
                        summary = dto.summary?.ifBlank { "(Sin título)" } ?: "(Sin título)",
                        description = dto.description.orEmpty(),
                        location = dto.location.orEmpty(),
                        startEpochMillis = startMs,
                        endEpochMillis = endMs,
                        allDay = dto.start?.dateTime == null && dto.start?.date != null,
                        htmlLink = dto.htmlLink.orEmpty(),
                    )
                }
                Result.success(items)
            } else {
                Result.failure(
                    response.toGoogleHttpException("Google Calendar", "Error al leer Google Calendar", TAG),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "fetchEvents failed", e)
            Result.failure(e)
        }
    }

    suspend fun createEvent(
        accessToken: String,
        summary: String,
        description: String,
        location: String,
        startMillis: Long,
        endMillis: Long,
    ): Result<CalendarEventItem> = withContext(Dispatchers.IO) {
        try {
            val safeEnd = endMillis.coerceAtLeast(startMillis + 1_800_000L)
            val tz = TimeZone.getDefault().id
            val body = GoogleEventWriteRequest(
                summary = summary.trim(),
                description = description.trim().ifEmpty { null },
                location = location.trim().ifEmpty { null },
                start = GoogleEventDateTime(dateTime = toIso8601Local(startMillis), timeZone = tz),
                end = GoogleEventDateTime(dateTime = toIso8601Local(safeEnd), timeZone = tz),
            )
            val response = api.insertEvent("Bearer $accessToken", body)
            val created = response.body()
            if (response.isSuccessful && created?.id != null) {
                Result.success(
                    CalendarEventItem(
                        id = created.id,
                        summary = created.summary ?: summary.trim(),
                        description = created.description.orEmpty(),
                        location = created.location.orEmpty(),
                        startEpochMillis = startMillis,
                        endEpochMillis = safeEnd,
                        htmlLink = created.htmlLink.orEmpty(),
                    ),
                )
            } else {
                Result.failure(
                    response.toGoogleHttpException("Google Calendar", "No se pudo crear el evento", TAG),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "createEvent failed", e)
            Result.failure(e)
        }
    }

    suspend fun updateEvent(
        accessToken: String,
        eventId: String,
        summary: String,
        description: String,
        location: String,
        startMillis: Long,
        endMillis: Long,
    ): Result<CalendarEventItem> = withContext(Dispatchers.IO) {
        try {
            val safeEnd = endMillis.coerceAtLeast(startMillis + 1_800_000L)
            val tz = TimeZone.getDefault().id
            val body = GoogleEventWriteRequest(
                summary = summary.trim(),
                description = description.trim().ifEmpty { null },
                location = location.trim().ifEmpty { null },
                start = GoogleEventDateTime(dateTime = toIso8601Local(startMillis), timeZone = tz),
                end = GoogleEventDateTime(dateTime = toIso8601Local(safeEnd), timeZone = tz),
            )
            var response = api.patchEvent("Bearer $accessToken", eventId, body)
            if (response.code() == 400) {
                // Fallback to PUT when converting an all-day (date) event into a timed (dateTime) event
                response = api.putEvent("Bearer $accessToken", eventId, body)
            }
            val updated = response.body()
            if (response.isSuccessful && updated != null) {
                Result.success(
                    CalendarEventItem(
                        id = updated.id ?: eventId,
                        summary = updated.summary ?: summary.trim(),
                        description = updated.description.orEmpty(),
                        location = updated.location.orEmpty(),
                        startEpochMillis = startMillis,
                        endEpochMillis = safeEnd,
                        htmlLink = updated.htmlLink.orEmpty(),
                    ),
                )
            } else {
                Result.failure(
                    response.toGoogleHttpException("Google Calendar", "No se pudo modificar el evento", TAG),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "updateEvent failed", e)
            Result.failure(e)
        }
    }

    suspend fun deleteEvent(accessToken: String, eventId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val response = api.deleteEvent("Bearer $accessToken", eventId)
            if (response.isSuccessful || response.code() == 404) {
                Result.success(Unit)
            } else {
                Result.failure(
                    response.toGoogleHttpException("Google Calendar", "No se pudo eliminar el evento", TAG),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "deleteEvent failed", e)
            Result.failure(e)
        }
    }

    private fun toIso8601Utc(epochMillis: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return sdf.format(Date(epochMillis))
    }

    private fun toIso8601Local(epochMillis: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US)
        return sdf.format(Date(epochMillis))
    }
}
