package com.example.data.pc

import com.squareup.moshi.JsonClass
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

@JsonClass(generateAdapter = true)
data class CreateSpreadsheetRequest(
    val properties: SpreadsheetPropertiesDto,
    val sheets: List<SheetCreateDto>,
)

@JsonClass(generateAdapter = true)
data class SpreadsheetPropertiesDto(
    val title: String,
    val locale: String = "es_AR",
)

@JsonClass(generateAdapter = true)
data class SheetCreateDto(
    val properties: SheetPropertiesDto,
)

@JsonClass(generateAdapter = true)
data class SheetPropertiesDto(
    val title: String,
)

@JsonClass(generateAdapter = true)
data class SpreadsheetResponseDto(
    val spreadsheetId: String? = null,
    val spreadsheetUrl: String? = null,
)

@JsonClass(generateAdapter = true)
data class SpreadsheetMetadataDto(
    val spreadsheetId: String? = null,
    val spreadsheetUrl: String? = null,
    val sheets: List<SheetMetaDto> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class SheetMetaDto(
    val properties: SheetPropertiesDto? = null,
)

@JsonClass(generateAdapter = true)
data class BatchUpdateSpreadsheetRequest(
    val requests: List<BatchUpdateRequestItem>,
)

@JsonClass(generateAdapter = true)
data class BatchUpdateRequestItem(
    val addSheet: AddSheetRequest? = null,
)

@JsonClass(generateAdapter = true)
data class AddSheetRequest(
    val properties: SheetPropertiesDto,
)

@JsonClass(generateAdapter = true)
data class ValueRangeDto(
    val range: String? = null,
    val majorDimension: String = "ROWS",
    val values: List<List<String>>? = null,
)

interface GoogleSheetsApi {
    @POST("v4/spreadsheets")
    suspend fun createSpreadsheet(
        @Header("Authorization") bearerAuth: String,
        @Body body: CreateSpreadsheetRequest,
    ): Response<SpreadsheetResponseDto>

    @GET("v4/spreadsheets/{spreadsheetId}")
    suspend fun getSpreadsheet(
        @Header("Authorization") bearerAuth: String,
        @Path("spreadsheetId") spreadsheetId: String,
        @Query("fields") fields: String = "spreadsheetId,spreadsheetUrl,sheets.properties.title",
    ): Response<SpreadsheetMetadataDto>

    @POST("v4/spreadsheets/{spreadsheetId}:batchUpdate")
    suspend fun batchUpdate(
        @Header("Authorization") bearerAuth: String,
        @Path("spreadsheetId") spreadsheetId: String,
        @Body body: BatchUpdateSpreadsheetRequest,
    ): Response<Unit>

    @GET("v4/spreadsheets/{spreadsheetId}/values/{range}")
    suspend fun getValues(
        @Header("Authorization") bearerAuth: String,
        @Path("spreadsheetId") spreadsheetId: String,
        @Path("range", encoded = true) range: String,
    ): Response<ValueRangeDto>

    @POST("v4/spreadsheets/{spreadsheetId}/values/{range}:clear")
    suspend fun clearValues(
        @Header("Authorization") bearerAuth: String,
        @Path("spreadsheetId") spreadsheetId: String,
        @Path("range", encoded = true) range: String,
        @Body body: Map<String, String> = emptyMap(),
    ): Response<Unit>

    @PUT("v4/spreadsheets/{spreadsheetId}/values/{range}")
    suspend fun updateValues(
        @Header("Authorization") bearerAuth: String,
        @Path("spreadsheetId") spreadsheetId: String,
        @Path("range", encoded = true) range: String,
        @Query("valueInputOption") valueInputOption: String = "USER_ENTERED",
        @Body body: ValueRangeDto,
    ): Response<Unit>
}
