package com.example.data.pc

import com.squareup.moshi.JsonClass
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

@JsonClass(generateAdapter = true)
data class GoogleTasksListResponse(
    val items: List<GoogleTaskDto> = emptyList(),
    val nextPageToken: String? = null,
)

@JsonClass(generateAdapter = true)
data class GoogleTaskDto(
    val id: String? = null,
    val title: String? = null,
    val notes: String? = null,
    val status: String? = null, // "needsAction" or "completed"
    val due: String? = null,
    val completed: String? = null,
    val updated: String? = null,
    val deleted: Boolean? = null,
    val hidden: Boolean? = null,
)

@JsonClass(generateAdapter = true)
data class GoogleTaskWriteRequest(
    val title: String,
    val notes: String? = null,
    val status: String = "needsAction",
    val due: String? = null,
)

interface GoogleTasksApi {
    @GET("tasks/v1/lists/@default/tasks")
    suspend fun listDefaultTasks(
        @Header("Authorization") bearerAuth: String,
        @Query("showCompleted") showCompleted: Boolean = true,
        @Query("showHidden") showHidden: Boolean = true,
        @Query("showDeleted") showDeleted: Boolean = false,
        @Query("maxResults") maxResults: Int = 100,
        @Query("pageToken") pageToken: String? = null,
    ): Response<GoogleTasksListResponse>

    @POST("tasks/v1/lists/@default/tasks")
    suspend fun insertTask(
        @Header("Authorization") bearerAuth: String,
        @Body body: GoogleTaskWriteRequest,
    ): Response<GoogleTaskDto>

    @PATCH("tasks/v1/lists/@default/tasks/{taskId}")
    suspend fun patchTask(
        @Header("Authorization") bearerAuth: String,
        @Path("taskId") taskId: String,
        @Body body: GoogleTaskWriteRequest,
    ): Response<GoogleTaskDto>

    @DELETE("tasks/v1/lists/@default/tasks/{taskId}")
    suspend fun deleteTask(
        @Header("Authorization") bearerAuth: String,
        @Path("taskId") taskId: String,
    ): Response<Unit>
}
