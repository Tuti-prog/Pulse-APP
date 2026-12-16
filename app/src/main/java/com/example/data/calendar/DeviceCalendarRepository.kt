package com.example.data.calendar

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.model.CalendarEventItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.TimeZone

private const val TAG = "DeviceCalendarRepo"
private const val LOCAL_ID_PREFIX = "device_"

class DeviceCalendarRepository(context: Context) {

    private val appContext = context.applicationContext

    fun hasCalendarPermissions(): Boolean {
        val read = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_CALENDAR,
        ) == PackageManager.PERMISSION_GRANTED
        val write = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.WRITE_CALENDAR,
        ) == PackageManager.PERMISSION_GRANTED
        return read && write
    }

    fun isDeviceEventId(eventId: String): Boolean = eventId.startsWith(LOCAL_ID_PREFIX)

    private fun findPrimaryWritableCalendarId(userEmail: String): Long? {
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.OWNER_ACCOUNT,
            CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
        )
        val selection = "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?"
        val selectionArgs = arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString())

        var preferredGooglePrimary: Long? = null
        var matchingEmailId: Long? = null
        var anyGoogleId: Long? = null
        var anyWritableId: Long? = null

        appContext.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            null,
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(CalendarContract.Calendars._ID)
            val accNameIdx = cursor.getColumnIndex(CalendarContract.Calendars.ACCOUNT_NAME)
            val accTypeIdx = cursor.getColumnIndex(CalendarContract.Calendars.ACCOUNT_TYPE)
            val ownerIdx = cursor.getColumnIndex(CalendarContract.Calendars.OWNER_ACCOUNT)
            val primaryIdx = cursor.getColumnIndex(CalendarContract.Calendars.IS_PRIMARY)

            while (cursor.moveToNext()) {
                val calId = cursor.getLong(idIdx)
                val accName = cursor.getString(accNameIdx).orEmpty()
                val accType = cursor.getString(accTypeIdx).orEmpty()
                val owner = cursor.getString(ownerIdx).orEmpty()
                val isPrimary = primaryIdx >= 0 && cursor.getInt(primaryIdx) == 1

                if (anyWritableId == null) anyWritableId = calId
                if (accType == "com.google") {
                    if (anyGoogleId == null) anyGoogleId = calId
                    if (userEmail.isNotBlank() &&
                        (accName.equals(userEmail, true) || owner.equals(userEmail, true))
                    ) {
                        if (isPrimary) return calId
                        if (matchingEmailId == null) matchingEmailId = calId
                    }
                    if (isPrimary && preferredGooglePrimary == null) {
                        preferredGooglePrimary = calId
                    }
                }
            }
        }
        return matchingEmailId ?: preferredGooglePrimary ?: anyGoogleId ?: anyWritableId
    }

    suspend fun fetchEvents(
        startMillis: Long,
        endMillis: Long,
    ): Result<List<CalendarEventItem>> = withContext(Dispatchers.IO) {
        if (!hasCalendarPermissions()) {
            return@withContext Result.failure(IllegalStateException("Faltan permisos de calendario del dispositivo."))
        }
        try {
            val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
            ContentUris.appendId(builder, startMillis)
            ContentUris.appendId(builder, endMillis)

            val projection = arrayOf(
                CalendarContract.Instances.EVENT_ID,
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.DESCRIPTION,
                CalendarContract.Instances.EVENT_LOCATION,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.ALL_DAY,
            )

            val events = mutableListOf<CalendarEventItem>()
            appContext.contentResolver.query(
                builder.build(),
                projection,
                "${CalendarContract.Instances.VISIBLE} = 1",
                null,
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(CalendarContract.Instances.EVENT_ID)
                val titleIdx = cursor.getColumnIndex(CalendarContract.Instances.TITLE)
                val descIdx = cursor.getColumnIndex(CalendarContract.Instances.DESCRIPTION)
                val locIdx = cursor.getColumnIndex(CalendarContract.Instances.EVENT_LOCATION)
                val beginIdx = cursor.getColumnIndex(CalendarContract.Instances.BEGIN)
                val endIdx = cursor.getColumnIndex(CalendarContract.Instances.END)
                val allDayIdx = cursor.getColumnIndex(CalendarContract.Instances.ALL_DAY)

                while (cursor.moveToNext()) {
                    val eventId = cursor.getLong(idIdx)
                    val title = cursor.getString(titleIdx)?.trim().orEmpty().ifBlank { "(Sin título)" }
                    val desc = cursor.getString(descIdx).orEmpty()
                    val loc = cursor.getString(locIdx).orEmpty()
                    val begin = cursor.getLong(beginIdx)
                    val end = cursor.getLong(endIdx).coerceAtLeast(begin + 1_800_000L)
                    val allDay = allDayIdx >= 0 && cursor.getInt(allDayIdx) == 1

                    events.add(
                        CalendarEventItem(
                            id = "$LOCAL_ID_PREFIX$eventId",
                            summary = title,
                            description = desc,
                            location = loc,
                            startEpochMillis = begin,
                            endEpochMillis = end,
                            allDay = allDay,
                        ),
                    )
                }
            }
            Result.success(events)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Device Calendar fetchEvents failed", e)
            Result.failure(e)
        }
    }

    suspend fun createEvent(
        userEmail: String,
        summary: String,
        description: String,
        location: String,
        startMillis: Long,
        endMillis: Long,
    ): Result<CalendarEventItem> = withContext(Dispatchers.IO) {
        if (!hasCalendarPermissions()) {
            return@withContext Result.failure(IllegalStateException("Faltan permisos de calendario."))
        }
        try {
            val calendarId = findPrimaryWritableCalendarId(userEmail)
                ?: return@withContext Result.failure(
                    IllegalStateException("No hay ningún calendario sincronizado en este dispositivo."),
                )
            val safeEnd = endMillis.coerceAtLeast(startMillis + 1_800_000L)
            val values = ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, calendarId)
                put(CalendarContract.Events.TITLE, summary.trim())
                put(CalendarContract.Events.DESCRIPTION, description.trim())
                put(CalendarContract.Events.EVENT_LOCATION, location.trim())
                put(CalendarContract.Events.DTSTART, startMillis)
                put(CalendarContract.Events.DTEND, safeEnd)
                put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            }
            val uri = appContext.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
            val createdId = uri?.lastPathSegment?.toLongOrNull()
                ?: return@withContext Result.failure(IllegalStateException("No se pudo guardar el evento local."))
            Result.success(
                CalendarEventItem(
                    id = "$LOCAL_ID_PREFIX$createdId",
                    summary = summary.trim(),
                    description = description.trim(),
                    location = location.trim(),
                    startEpochMillis = startMillis,
                    endEpochMillis = safeEnd,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Device Calendar createEvent failed", e)
            Result.failure(e)
        }
    }

    suspend fun updateEvent(
        eventId: String,
        summary: String,
        description: String,
        location: String,
        startMillis: Long,
        endMillis: Long,
    ): Result<CalendarEventItem> = withContext(Dispatchers.IO) {
        if (!hasCalendarPermissions()) {
            return@withContext Result.failure(IllegalStateException("Faltan permisos de calendario."))
        }
        try {
            val rawId = eventId.removePrefix(LOCAL_ID_PREFIX).toLongOrNull()
                ?: return@withContext Result.failure(IllegalArgumentException("ID de evento inválido."))
            val safeEnd = endMillis.coerceAtLeast(startMillis + 1_800_000L)
            val values = ContentValues().apply {
                put(CalendarContract.Events.TITLE, summary.trim())
                put(CalendarContract.Events.DESCRIPTION, description.trim())
                put(CalendarContract.Events.EVENT_LOCATION, location.trim())
                put(CalendarContract.Events.DTSTART, startMillis)
                put(CalendarContract.Events.DTEND, safeEnd)
                put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            }
            val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, rawId)
            appContext.contentResolver.update(uri, values, null, null)
            Result.success(
                CalendarEventItem(
                    id = eventId,
                    summary = summary.trim(),
                    description = description.trim(),
                    location = location.trim(),
                    startEpochMillis = startMillis,
                    endEpochMillis = safeEnd,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Device Calendar updateEvent failed", e)
            Result.failure(e)
        }
    }

    suspend fun deleteEvent(eventId: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!hasCalendarPermissions()) {
            return@withContext Result.failure(IllegalStateException("Faltan permisos de calendario."))
        }
        try {
            val rawId = eventId.removePrefix(LOCAL_ID_PREFIX).toLongOrNull()
                ?: return@withContext Result.success(Unit)
            val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, rawId)
            appContext.contentResolver.delete(uri, null, null)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Device Calendar deleteEvent failed", e)
            Result.failure(e)
        }
    }
}
