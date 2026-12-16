package com.example.data.pc

import android.content.Context
import android.util.Log
import com.example.data.google.toGoogleHttpException
import com.example.model.CurrencyCode
import com.example.model.DailyMaterial
import com.example.model.Expense
import com.example.model.ExpenseCategory
import com.example.model.RoutineGroup
import com.example.model.TaskItem
import com.example.model.TaskPriority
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
import java.util.concurrent.TimeUnit

private const val TAG = "GoogleSheetsRepo"
private val REQUIRED_TABS = listOf("Gastos", "Tareas", "Materiales")

data class PcSheetExpenseDraft(
    val title: String,
    val amount: Double,
    val currency: CurrencyCode,
    val category: ExpenseCategory,
    val note: String,
)

data class PcSheetTaskDraft(
    val title: String,
    val priority: TaskPriority,
    val notes: String,
    val completed: Boolean,
)

data class PcSheetMaterialDraft(
    val name: String,
    val category: String,
    val routineGroup: RoutineGroup,
)

data class PcSheetImportBundle(
    val newExpenses: List<PcSheetExpenseDraft>,
    val newTasks: List<PcSheetTaskDraft>,
    val newMaterials: List<PcSheetMaterialDraft>,
)

class GoogleSheetsRepository(context: Context) {

    private val appContext = context.applicationContext

    private val api: GoogleSheetsApi by lazy {
        val moshi = Moshi.Builder()
            .addLast(KotlinJsonAdapterFactory())
            .build()
        val client = OkHttpClient.Builder()
            .connectTimeout(18, TimeUnit.SECONDS)
            .readTimeout(18, TimeUnit.SECONDS)
            .build()
        Retrofit.Builder()
            .baseUrl("https://sheets.googleapis.com/")
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(GoogleSheetsApi::class.java)
    }

    private fun prefs(userId: String) =
        appContext.getSharedPreferences("pulso_gsheets_$userId", Context.MODE_PRIVATE)

    fun getSavedSpreadsheetId(userId: String): String? =
        prefs(userId).getString("sheet_id", null)

    fun getSavedSpreadsheetUrl(userId: String): String? {
        val id = getSavedSpreadsheetId(userId) ?: return null
        return prefs(userId).getString("sheet_url", null)
            ?: "https://docs.google.com/spreadsheets/d/$id"
    }

    fun clearSavedSpreadsheet(userId: String) {
        prefs(userId).edit()
            .remove("sheet_id")
            .remove("sheet_url")
            .apply()
    }

    fun linkExistingSheet(userId: String, rawUrlOrId: String): String? {
        val trimmed = rawUrlOrId.trim()
        val match = Regex("/spreadsheets/d/([a-zA-Z0-9-_]+)").find(trimmed)
        val id = match?.groupValues?.getOrNull(1)
            ?: trimmed.takeIf { it.matches(Regex("^[a-zA-Z0-9-_]{15,}$")) }
            ?: return null
        val url = "https://docs.google.com/spreadsheets/d/$id"
        saveSpreadsheetInfo(userId, id, url)
        return url
    }

    private fun saveSpreadsheetInfo(userId: String, id: String, url: String) {
        prefs(userId).edit()
            .putString("sheet_id", id)
            .putString("sheet_url", url)
            .apply()
    }

    suspend fun ensureSpreadsheet(
        accessToken: String,
        userId: String,
        userEmail: String,
    ): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
        try {
            val existingId = getSavedSpreadsheetId(userId)
            val existingUrl = getSavedSpreadsheetUrl(userId)

            if (!existingId.isNullOrBlank()) {
                val metaResp = api.getSpreadsheet("Bearer $accessToken", existingId)
                when {
                    metaResp.isSuccessful -> {
                        val meta = metaResp.body()
                        val resolvedUrl = meta?.spreadsheetUrl ?: existingUrl
                            ?: "https://docs.google.com/spreadsheets/d/$existingId"
                        saveSpreadsheetInfo(userId, existingId, resolvedUrl)

                        val existingTabs = meta?.sheets.orEmpty()
                            .mapNotNull { it.properties?.title }
                            .toSet()
                        val missingTabs = REQUIRED_TABS.filter { it !in existingTabs }
                        if (missingTabs.isNotEmpty()) {
                            val addReq = BatchUpdateSpreadsheetRequest(
                                requests = missingTabs.map { tabName ->
                                    BatchUpdateRequestItem(
                                        addSheet = AddSheetRequest(SheetPropertiesDto(tabName)),
                                    )
                                },
                            )
                            val batchResp = api.batchUpdate("Bearer $accessToken", existingId, addReq)
                            if (!batchResp.isSuccessful) {
                                return@withContext Result.failure(
                                    batchResp.toGoogleHttpException(
                                        "Google Sheets",
                                        "No se pudieron crear las pestañas en la hoja",
                                        TAG,
                                    ),
                                )
                            }
                        }
                        return@withContext Result.success(existingId to resolvedUrl)
                    }
                    metaResp.code() == 404 -> {
                        // Spreadsheet was deleted from Google Drive; clear cached ID and recreate
                        Log.w(TAG, "Cached spreadsheet $existingId returned 404; recreating")
                        clearSavedSpreadsheet(userId)
                    }
                    else -> {
                        return@withContext Result.failure(
                            metaResp.toGoogleHttpException(
                                "Google Sheets",
                                "No se pudo verificar la hoja en Google Sheets",
                                TAG,
                            ),
                        )
                    }
                }
            }

            val request = CreateSpreadsheetRequest(
                properties = SpreadsheetPropertiesDto(
                    title = "Pulso · Gestión PC (${userEmail.substringBefore("@").ifBlank { "Usuario" }})",
                ),
                sheets = REQUIRED_TABS.map { SheetCreateDto(SheetPropertiesDto(it)) },
            )
            val resp = api.createSpreadsheet("Bearer $accessToken", request)
            val body = resp.body()
            val id = body?.spreadsheetId
            if (resp.isSuccessful && !id.isNullOrBlank()) {
                val url = body.spreadsheetUrl ?: "https://docs.google.com/spreadsheets/d/$id"
                saveSpreadsheetInfo(userId, id, url)
                Result.success(id to url)
            } else {
                Result.failure(
                    resp.toGoogleHttpException("Google Sheets", "No se pudo crear la hoja en Google Sheets", TAG),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "ensureSpreadsheet failed", e)
            Result.failure(e)
        }
    }

    suspend fun readNewRowsFromPc(
        accessToken: String,
        spreadsheetId: String,
        existingExpenseIds: Set<String>,
        existingTaskIds: Set<String>,
        existingMaterialIds: Set<String>,
    ): Result<PcSheetImportBundle> = withContext(Dispatchers.IO) {
        try {
            val newExpenses = mutableListOf<PcSheetExpenseDraft>()
            val newTasks = mutableListOf<PcSheetTaskDraft>()
            val newMaterials = mutableListOf<PcSheetMaterialDraft>()

            val expResp = api.getValues("Bearer $accessToken", spreadsheetId, "Gastos!A2:G")
            if (!expResp.isSuccessful) {
                return@withContext Result.failure(
                    expResp.toGoogleHttpException("Google Sheets", "No se pudo leer la pestaña Gastos", TAG),
                )
            }
            expResp.body()?.values.orEmpty().forEach { row ->
                // Columns: Fecha | Concepto | Monto | Moneda | Categoría | Nota | PulsoID
                val title = row.getOrNull(1)?.trim().orEmpty()
                val amount = parseSheetAmount(row.getOrNull(2))
                val currency = CurrencyCode.fromRaw(row.getOrNull(3)?.trim())
                val category = ExpenseCategory.fromRaw(row.getOrNull(4)?.trim())
                val note = row.getOrNull(5)?.trim().orEmpty()
                val pulsoId = row.getOrNull(6)?.trim().orEmpty()
                if (title.isNotEmpty() && amount != null && amount > 0.0 &&
                    pulsoId.isEmpty() && pulsoId !in existingExpenseIds
                ) {
                    newExpenses.add(PcSheetExpenseDraft(title, amount, currency, category, note))
                }
            }

            val taskResp = api.getValues("Bearer $accessToken", spreadsheetId, "Tareas!A2:E")
            if (!taskResp.isSuccessful) {
                return@withContext Result.failure(
                    taskResp.toGoogleHttpException("Google Sheets", "No se pudo leer la pestaña Tareas", TAG),
                )
            }
            taskResp.body()?.values.orEmpty().forEach { row ->
                // Columns: Estado | Título | Prioridad | Notas | PulsoID
                val statusRaw = row.getOrNull(0)?.trim().orEmpty()
                val title = row.getOrNull(1)?.trim().orEmpty()
                val priority = TaskPriority.fromRaw(row.getOrNull(2)?.trim())
                val notes = row.getOrNull(3)?.trim().orEmpty()
                val pulsoId = row.getOrNull(4)?.trim().orEmpty()
                val isCompleted = statusRaw.equals("HECHA", true) ||
                    statusRaw.equals("COMPLETADA", true) ||
                    statusRaw.equals("DONE", true)
                if (title.isNotEmpty() && pulsoId.isEmpty() && pulsoId !in existingTaskIds) {
                    newTasks.add(PcSheetTaskDraft(title, priority, notes, isCompleted))
                }
            }

            val matResp = api.getValues("Bearer $accessToken", spreadsheetId, "Materiales!A2:E")
            if (!matResp.isSuccessful) {
                return@withContext Result.failure(
                    matResp.toGoogleHttpException("Google Sheets", "No se pudo leer la pestaña Materiales", TAG),
                )
            }
            matResp.body()?.values.orEmpty().forEach { row ->
                // Columns: Material | Grupo | Categoría | Listo | PulsoID
                val name = row.getOrNull(0)?.trim().orEmpty()
                val group = RoutineGroup.fromRaw(row.getOrNull(1)?.trim())
                val category = row.getOrNull(2)?.trim()?.ifEmpty { "Esenciales" } ?: "Esenciales"
                val pulsoId = row.getOrNull(4)?.trim().orEmpty()
                if (name.isNotEmpty() && pulsoId.isEmpty() && pulsoId !in existingMaterialIds) {
                    newMaterials.add(PcSheetMaterialDraft(name, category, group))
                }
            }

            Result.success(PcSheetImportBundle(newExpenses, newTasks, newMaterials))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "readNewRowsFromPc failed", e)
            Result.failure(e)
        }
    }

    suspend fun writeSnapshotToSheet(
        accessToken: String,
        spreadsheetId: String,
        expenses: List<Expense>,
        tasks: List<TaskItem>,
        materials: List<DailyMaterial>,
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale("es", "AR"))

            val expenseRows = buildList {
                add(listOf("Fecha", "Concepto", "Monto", "Moneda", "Categoría", "Nota", "PulsoID"))
                expenses.forEach { e ->
                    add(
                        listOf(
                            dateFmt.format(Date(e.occurredAtMillis)),
                            e.title,
                            formatSheetAmount(e.amount),
                            e.currency,
                            e.category,
                            e.note,
                            e.id,
                        ),
                    )
                }
            }

            val taskRows = buildList {
                add(listOf("Estado", "Título", "Prioridad", "Notas", "PulsoID"))
                tasks.forEach { t ->
                    add(
                        listOf(
                            if (t.completed) "HECHA" else "PENDIENTE",
                            t.title,
                            t.priorityEnum.label,
                            t.notes,
                            t.id,
                        ),
                    )
                }
            }

            val materialRows = buildList {
                add(listOf("Material", "Grupo", "Categoría", "Listo", "PulsoID"))
                materials.forEach { m ->
                    add(
                        listOf(
                            m.name,
                            m.routineGroup,
                            m.category,
                            if (m.packed) "SI" else "NO",
                            m.id,
                        ),
                    )
                }
            }

            val c1 = api.clearValues("Bearer $accessToken", spreadsheetId, "Gastos!A:G")
            if (!c1.isSuccessful) {
                return@withContext Result.failure(
                    c1.toGoogleHttpException("Google Sheets", "Error limpiando hoja Gastos", TAG),
                )
            }
            val r1 = api.updateValues(
                "Bearer $accessToken",
                spreadsheetId,
                "Gastos!A1",
                body = ValueRangeDto(values = expenseRows),
            )
            if (!r1.isSuccessful) {
                return@withContext Result.failure(
                    r1.toGoogleHttpException("Google Sheets", "Error escribiendo hoja Gastos", TAG),
                )
            }

            val c2 = api.clearValues("Bearer $accessToken", spreadsheetId, "Tareas!A:E")
            if (!c2.isSuccessful) {
                return@withContext Result.failure(
                    c2.toGoogleHttpException("Google Sheets", "Error limpiando hoja Tareas", TAG),
                )
            }
            val r2 = api.updateValues(
                "Bearer $accessToken",
                spreadsheetId,
                "Tareas!A1",
                body = ValueRangeDto(values = taskRows),
            )
            if (!r2.isSuccessful) {
                return@withContext Result.failure(
                    r2.toGoogleHttpException("Google Sheets", "Error escribiendo hoja Tareas", TAG),
                )
            }

            val c3 = api.clearValues("Bearer $accessToken", spreadsheetId, "Materiales!A:E")
            if (!c3.isSuccessful) {
                return@withContext Result.failure(
                    c3.toGoogleHttpException("Google Sheets", "Error limpiando hoja Materiales", TAG),
                )
            }
            val r3 = api.updateValues(
                "Bearer $accessToken",
                spreadsheetId,
                "Materiales!A1",
                body = ValueRangeDto(values = materialRows),
            )
            if (!r3.isSuccessful) {
                return@withContext Result.failure(
                    r3.toGoogleHttpException("Google Sheets", "Error escribiendo hoja Materiales", TAG),
                )
            }

            Result.success(expenses.size + tasks.size + materials.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "writeSnapshotToSheet failed", e)
            Result.failure(e)
        }
    }

    companion object {
        fun formatSheetAmount(amount: Double): String {
            return if (amount % 1.0 == 0.0) {
                amount.toLong().toString()
            } else {
                String.format(Locale("es", "AR"), "%.2f", amount)
            }
        }

        fun parseSheetAmount(raw: String?): Double? {
            if (raw.isNullOrBlank()) return null
            val cleaned = raw.replace(Regex("[^0-9.,-]"), "").trim()
            if (cleaned.isEmpty()) return null
            val lastDot = cleaned.lastIndexOf('.')
            val lastComma = cleaned.lastIndexOf(',')
            val normalized = when {
                lastComma > lastDot -> {
                    // Format like 1.500,50 or 15,50 -> remove dots, comma to dot
                    cleaned.replace(".", "").replace(",", ".")
                }
                lastDot > lastComma && lastComma >= 0 -> {
                    // Format like 1,500.50 -> remove commas
                    cleaned.replace(",", "")
                }
                else -> cleaned.replace(",", ".")
            }
            return normalized.toDoubleOrNull()
        }
    }
}
