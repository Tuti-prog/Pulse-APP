package com.example.data.pc

import android.content.Context
import android.util.Log
import com.example.data.google.parseIsoTimestampMillis
import com.example.data.google.toGoogleHttpException
import com.example.model.TaskItem
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

private const val TAG = "GoogleTasksRepo"
private const val MAX_TASK_PAGES = 5

data class RemoteGoogleTask(
    val id: String,
    val title: String,
    val notes: String,
    val completed: Boolean,
    val dueMillis: Long,
    val updatedMillis: Long,
)

class GoogleTasksRepository(context: Context) {

    private val appContext = context.applicationContext

    private val api: GoogleTasksApi by lazy {
        val moshi = Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
        Retrofit.Builder()
            .baseUrl("https://tasks.googleapis.com/")
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(GoogleTasksApi::class.java)
    }

    private fun prefs(userId: String) =
        appContext.getSharedPreferences("pulso_gtasks_map_$userId", Context.MODE_PRIVATE)

    fun getMappedGoogleTaskId(userId: String, localTaskId: String): String? =
        prefs(userId).getString("local_$localTaskId", null)

    fun saveTaskMapping(userId: String, localTaskId: String, googleTaskId: String) {
        prefs(userId).edit()
            .putString("local_$localTaskId", googleTaskId)
            .putString("remote_$googleTaskId", localTaskId)
            .apply()
    }

    fun removeTaskMapping(userId: String, localTaskId: String) {
        val remoteId = getMappedGoogleTaskId(userId, localTaskId)
        val editor = prefs(userId).edit().remove("local_$localTaskId")
        if (!remoteId.isNullOrBlank()) {
            editor.remove("remote_$remoteId")
        }
        editor.apply()
    }

    suspend fun fetchRemoteTasks(accessToken: String): Result<List<RemoteGoogleTask>> = withContext(Dispatchers.IO) {
        try {
            val collected = mutableListOf<RemoteGoogleTask>()
            var pageToken: String? = null
            var pages = 0

            do {
                val response = api.listDefaultTasks(
                    bearerAuth = "Bearer $accessToken",
                    pageToken = pageToken,
                )
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        response.toGoogleHttpException("Google Tasks", "Error al leer Google Tasks", TAG),
                    )
                }
                val body = response.body()
                body?.items.orEmpty().forEach { dto ->
                    if (dto.deleted == true) return@forEach
                    val id = dto.id ?: return@forEach
                    val title = dto.title?.trim().orEmpty()
                    if (title.isEmpty()) return@forEach
                    collected.add(
                        RemoteGoogleTask(
                            id = id,
                            title = title,
                            notes = dto.notes.orEmpty(),
                            completed = dto.status.equals("completed", ignoreCase = true),
                            dueMillis = parseIsoTimestampMillis(dto.due),
                            updatedMillis = parseIsoTimestampMillis(dto.updated),
                        ),
                    )
                }
                pageToken = body?.nextPageToken
                pages++
            } while (!pageToken.isNullOrBlank() && pages < MAX_TASK_PAGES)

            Result.success(collected)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "fetchRemoteTasks failed", e)
            Result.failure(e)
        }
    }

    suspend fun createRemoteTask(
        accessToken: String,
        userId: String,
        localTaskId: String,
        title: String,
        notes: String,
        dueAtMillis: Long,
        completed: Boolean,
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val body = GoogleTaskWriteRequest(
                title = title.trim(),
                notes = notes.trim().ifEmpty { null },
                status = if (completed) "completed" else "needsAction",
                due = if (dueAtMillis > 0L) toRfc3339Utc(dueAtMillis) else null,
            )
            val response = api.insertTask("Bearer $accessToken", body)
            val createdId = response.body()?.id
            if (response.isSuccessful && !createdId.isNullOrBlank()) {
                saveTaskMapping(userId, localTaskId, createdId)
                Result.success(createdId)
            } else {
                Result.failure(
                    response.toGoogleHttpException("Google Tasks", "No se pudo enviar tarea a Google Tasks", TAG),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "createRemoteTask failed", e)
            Result.failure(e)
        }
    }

    suspend fun updateRemoteTask(
        accessToken: String,
        userId: String,
        localTask: TaskItem,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val googleId = getMappedGoogleTaskId(userId, localTask.id)
        if (googleId.isNullOrBlank()) {
            return@withContext createRemoteTask(
                accessToken = accessToken,
                userId = userId,
                localTaskId = localTask.id,
                title = localTask.title,
                notes = localTask.notes,
                dueAtMillis = localTask.dueAtMillis,
                completed = localTask.completed,
            ).map { Unit }
        }
        try {
            val body = GoogleTaskWriteRequest(
                title = localTask.title.trim(),
                notes = localTask.notes.trim(),
                status = if (localTask.completed) "completed" else "needsAction",
                due = if (localTask.dueAtMillis > 0L) toRfc3339Utc(localTask.dueAtMillis) else null,
            )
            val response = api.patchTask("Bearer $accessToken", googleId, body)
            when {
                response.isSuccessful -> Result.success(Unit)
                response.code() == 404 -> {
                    // Task was deleted remotely in Google Tasks; recreate and remap cleanly
                    removeTaskMapping(userId, localTask.id)
                    createRemoteTask(
                        accessToken = accessToken,
                        userId = userId,
                        localTaskId = localTask.id,
                        title = localTask.title,
                        notes = localTask.notes,
                        dueAtMillis = localTask.dueAtMillis,
                        completed = localTask.completed,
                    ).map { Unit }
                }
                else -> Result.failure(
                    response.toGoogleHttpException("Google Tasks", "Error actualizando Google Tasks", TAG),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "updateRemoteTask failed", e)
            Result.failure(e)
        }
    }

    suspend fun deleteRemoteTask(
        accessToken: String,
        userId: String,
        localTaskId: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val googleId = getMappedGoogleTaskId(userId, localTaskId) ?: return@withContext Result.success(Unit)
        try {
            val response = api.deleteTask("Bearer $accessToken", googleId)
            if (response.isSuccessful || response.code() == 404) {
                removeTaskMapping(userId, localTaskId)
                Result.success(Unit)
            } else {
                Result.failure(
                    response.toGoogleHttpException("Google Tasks", "Error eliminando en Google Tasks", TAG),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "deleteRemoteTask failed", e)
            Result.failure(e)
        }
    }

    private fun toRfc3339Utc(epochMillis: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return sdf.format(Date(epochMillis))
    }
}
