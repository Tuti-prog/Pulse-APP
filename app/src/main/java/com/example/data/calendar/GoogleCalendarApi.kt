package com.example.data.calendar

import com.squareup.moshi.JsonClass
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

@JsonClass(generateAdapter = true)
data class CalendarEventsResponse(
    val items: List<GoogleEventDto> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class GoogleEventDto(
    val id: String? = null,
    val status: String? = null,
    val summary: String? = null,
    val description: String? = null,
    val location: String? = null,
    val start: GoogleEventDateTime? = null,
    val end: GoogleEventDateTime? = null,
    val htmlLink: String? = null,
)

@JsonClass(generateAdapter = true)
data class GoogleEventDateTime(
    val dateTime: String? = null,
    val date: String? = null,
    val timeZone: String? = null,
)

@JsonClass(generateAdapter = true)
data class GoogleEventWriteRequest(
    val summary: String,
    val description: String? = null,
    val location: String? = null,
    val start: GoogleEventDateTime,
    val end: GoogleEventDateTime,
)

interface GoogleCalendarApi {
    @GET("calendar/v3/calendars/primary/events")
    suspend fun listPrimaryEvents(
        @Header("Authorization") bearerAuth: String,
        @Query("timeMin") timeMin: String,
        @Query("timeMax") timeMax: String,
        @Query("singleEvents") singleEvents: Boolean = true,
        @Query("orderBy") orderBy: String = "startTime",
        @Query("maxResults") maxResults: Int = 250,
    ): Response<CalendarEventsResponse>

    @POST("calendar/v3/calendars/primary/events")
    suspend fun insertEvent(
        @Header("Authorization") bearerAuth: String,
        @Body body: GoogleEventWriteRequest,
    ): Response<GoogleEventDto>

    @PATCH("calendar/v3/calendars/primary/events/{eventId}")
    suspend fun patchEvent(
        @Header("Authorization") bearerAuth: String,
        @Path("eventId") eventId: String,
        @Body body: GoogleEventWriteRequest,
    ): Response<GoogleEventDto>

    @PUT("calendar/v3/calendars/primary/events/{eventId}")
    suspend fun putEvent(
        @Header("Authorization") bearerAuth: String,
        @Path("eventId") eventId: String,
        @Body body: GoogleEventWriteRequest,
    ): Response<GoogleEventDto>

    @DELETE("calendar/v3/calendars/primary/events/{eventId}")
    suspend fun deleteEvent(
        @Header("Authorization") bearerAuth: String,
        @Path("eventId") eventId: String,
    ): Response<Unit>
}
