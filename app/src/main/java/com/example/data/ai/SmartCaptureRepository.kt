package com.example.data.ai

import android.util.Log
import com.example.model.CurrencyCode
import com.example.model.ExpenseCategory
import com.example.model.ParsedCalendarEventDraft
import com.example.model.ParsedCapturePlan
import com.example.model.ParsedExpenseDraft
import com.example.model.ParsedMaterialDraft
import com.example.model.ParsedTaskDraft
import com.example.model.RoutineGroup
import com.example.model.TaskPriority
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private const val TAG = "SmartCaptureRepo"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class SmartCaptureRepository {

    private val captureSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "summaryMessage" to Schema.string(
                    description = "Resumen breve en español de lo que se anotó.",
                ),
                "expenses" to Schema.array(
                    description = "Lista de gastos mencionados en el texto.",
                    items = Schema.obj(
                        properties = mapOf(
                            "title" to Schema.string(description = "Concepto corto del gasto."),
                            "amount" to Schema.double(description = "Monto numérico positivo."),
                            "currency" to Schema.enumeration(
                                values = listOf("ARS", "USD"),
                                description = "Moneda del gasto.",
                            ),
                            "category" to Schema.enumeration(
                                values = ExpenseCategory.entries.map { it.name },
                                description = "Categoría del gasto.",
                            ),
                            "note" to Schema.string(description = "Nota adicional breve."),
                        ),
                        optionalProperties = listOf("note"),
                    ),
                ),
                "tasks" to Schema.array(
                    description = "Lista de tareas pendientes o recordatorios de acciones.",
                    items = Schema.obj(
                        properties = mapOf(
                            "title" to Schema.string(description = "Título accionable de la tarea."),
                            "notes" to Schema.string(description = "Detalle opcional."),
                            "priority" to Schema.enumeration(
                                values = TaskPriority.entries.map { it.name },
                                description = "Prioridad de la tarea.",
                            ),
                            "dueIso" to Schema.string(
                                description = "Fecha/hora límite ISO-8601 con offset si aplica, o vacío.",
                            ),
                            "reminderIso" to Schema.string(
                                description = "Fecha/hora de notificación ISO-8601 con offset si pide aviso, o vacío.",
                            ),
                        ),
                        optionalProperties = listOf("notes", "dueIso", "reminderIso"),
                    ),
                ),
                "materials" to Schema.array(
                    description = "Lista de objetos o materiales necesarios para llevar o tener listos.",
                    items = Schema.obj(
                        properties = mapOf(
                            "name" to Schema.string(description = "Nombre del material o elemento."),
                            "category" to Schema.string(description = "Categoría corta (ej. Trabajo, Tecnología, Salud)."),
                            "routineGroup" to Schema.enumeration(
                                values = RoutineGroup.entries.map { it.name },
                                description = "Grupo de rutina.",
                            ),
                            "essential" to Schema.boolean(description = "True si es esencial diario."),
                        ),
                    ),
                ),
                "events" to Schema.array(
                    description = "Eventos con fecha y hora para agendar en el calendario.",
                    items = Schema.obj(
                        properties = mapOf(
                            "summary" to Schema.string(description = "Título del evento."),
                            "description" to Schema.string(description = "Descripción breve."),
                            "location" to Schema.string(description = "Lugar si fue mencionado."),
                            "startIso" to Schema.string(
                                description = "Inicio en formato yyyy-MM-dd'T'HH:mm:ssXXX usando zona horaria local.",
                            ),
                            "endIso" to Schema.string(
                                description = "Fin en formato yyyy-MM-dd'T'HH:mm:ssXXX usando zona horaria local.",
                            ),
                            "reminderMinutesBefore" to Schema.integer(
                                description = "Minutos antes para aviso (por defecto 15).",
                            ),
                        ),
                        optionalProperties = listOf("description", "location", "reminderMinutesBefore"),
                    ),
                ),
            ),
        )
    }

    private val systemPrompt by lazy {
        content {
            text(
                """
                Eres el motor de captura inteligente de Pulso, una app personal en español.
                A partir de una frase libre del usuario, clasifica y extrae TODOS los elementos mencionados en:
                - expenses: compras o pagos ya realizados (si dice "lucas" equivale a miles ARS; "dólares/verdes/usd" equivale a USD).
                - tasks: tareas por hacer o pagos pendientes que no sean eventos fijos con hora de reunión.
                - materials: objetos o materiales necesarios para llevar hoy o en el día a día (ej. cargador, llaves, carpeta, botella).
                - events: citas, turnos, reuniones o eventos con horario definido para el calendario.
                Usa la fecha/hora actual y zona horaria proporcionadas en el mensaje para resolver palabras como "hoy", "mañana", "pasado mañana" o "a las 10".
                Si un evento no indica duración, asígnale 1 hora.
                Responde estrictamente según el esquema JSON.
                """.trimIndent(),
            )
        }
    }

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = captureSchema
        maxOutputTokens = 4096
        thinkingConfig = com.google.firebase.ai.type.thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt,
        )
    }

    private val fallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt,
        )
    }

    suspend fun parseNaturalNote(
        input: String,
        defaultCurrency: CurrencyCode,
        nowMillis: Long = System.currentTimeMillis(),
    ): Result<ParsedCapturePlan> {
        return try {
            val nowIso = formatIsoWithOffset(nowMillis)
            val tzId = TimeZone.getDefault().id
            val prompt = """
                Fecha y hora actual: $nowIso (zona horaria: $tzId).
                Moneda predeterminada del usuario: ${defaultCurrency.code}.
                Entrada del usuario: "$input"
            """.trimIndent()

            val jsonText = runWithFallback { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }

            if (jsonText.isBlank()) {
                return Result.failure(IllegalStateException("La IA devolvió una respuesta vacía."))
            }

            Result.success(parseJsonPlan(jsonText, defaultCurrency, nowMillis))
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Smart capture timed out after fallback", e)
            Result.failure(IllegalStateException("La interpretación tardó demasiado. Inténtalo nuevamente."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Smart capture failed", e)
            Result.failure(e)
        }
    }

    private fun parseJsonPlan(
        jsonString: String,
        defaultCurrency: CurrencyCode,
        nowMillis: Long,
    ): ParsedCapturePlan {
        val root = JSONObject(jsonString)
        val summary = root.optString("summaryMessage", "Anotado en Pulso")

        val expensesArr = root.optJSONArray("expenses")
        val expenses = buildList {
            if (expensesArr != null) {
                for (i in 0 until expensesArr.length()) {
                    val obj = expensesArr.optJSONObject(i) ?: continue
                    val amount = obj.optDouble("amount", 0.0)
                    val title = obj.optString("title", "").trim()
                    if (title.isNotEmpty() && amount > 0.0) {
                        add(
                            ParsedExpenseDraft(
                                title = title,
                                amount = amount,
                                currency = CurrencyCode.fromRaw(
                                    obj.optString("currency", defaultCurrency.code),
                                ),
                                category = ExpenseCategory.fromRaw(obj.optString("category", "OTROS")),
                                note = obj.optString("note", ""),
                            ),
                        )
                    }
                }
            }
        }

        val tasksArr = root.optJSONArray("tasks")
        val tasks = buildList {
            if (tasksArr != null) {
                for (i in 0 until tasksArr.length()) {
                    val obj = tasksArr.optJSONObject(i) ?: continue
                    val title = obj.optString("title", "").trim()
                    if (title.isNotEmpty()) {
                        val dueMs = parseIsoToMillis(obj.optString("dueIso", ""))
                        val remMs = parseIsoToMillis(obj.optString("reminderIso", ""))
                        add(
                            ParsedTaskDraft(
                                title = title,
                                notes = obj.optString("notes", ""),
                                priority = TaskPriority.fromRaw(obj.optString("priority", "MEDIUM")),
                                dueAtMillis = dueMs,
                                reminderAtMillis = if (remMs > 0L) remMs else dueMs,
                            ),
                        )
                    }
                }
            }
        }

        val materialsArr = root.optJSONArray("materials")
        val materials = buildList {
            if (materialsArr != null) {
                for (i in 0 until materialsArr.length()) {
                    val obj = materialsArr.optJSONObject(i) ?: continue
                    val name = obj.optString("name", "").trim()
                    if (name.isNotEmpty()) {
                        add(
                            ParsedMaterialDraft(
                                name = name,
                                category = obj.optString("category", "Esenciales").ifBlank { "Esenciales" },
                                routineGroup = RoutineGroup.fromRaw(
                                    obj.optString("routineGroup", "DIARIO"),
                                ),
                                essential = obj.optBoolean("essential", true),
                            ),
                        )
                    }
                }
            }
        }

        val eventsArr = root.optJSONArray("events")
        val events = buildList {
            if (eventsArr != null) {
                for (i in 0 until eventsArr.length()) {
                    val obj = eventsArr.optJSONObject(i) ?: continue
                    val summaryEv = obj.optString("summary", "").trim()
                    val startMs = parseIsoToMillis(obj.optString("startIso", ""))
                        .let { if (it > 0L) it else nowMillis + 3_600_000L }
                    val endMs = parseIsoToMillis(obj.optString("endIso", ""))
                        .let { if (it > startMs) it else startMs + 3_600_000L }
                    if (summaryEv.isNotEmpty()) {
                        add(
                            ParsedCalendarEventDraft(
                                summary = summaryEv,
                                description = obj.optString("description", ""),
                                location = obj.optString("location", ""),
                                startEpochMillis = startMs,
                                endEpochMillis = endMs,
                                reminderMinutesBefore = obj.optInt("reminderMinutesBefore", 15)
                                    .coerceIn(0, 1440),
                            ),
                        )
                    }
                }
            }
        }

        return ParsedCapturePlan(
            expenses = expenses,
            tasks = tasks,
            materials = materials,
            events = events,
            summaryMessage = summary,
        )
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T,
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_PHRASES.any { it in message }
        }
        return false
    }

    private fun formatIsoWithOffset(epochMillis: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US)
        return sdf.format(Date(epochMillis))
    }

    private fun parseIsoToMillis(iso: String): Long {
        if (iso.isBlank()) return 0L
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm",
            "yyyy-MM-dd",
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US)
                if (pattern.endsWith("'Z'")) {
                    sdf.timeZone = TimeZone.getTimeZone("UTC")
                }
                val parsed = sdf.parse(iso.trim())
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
                // continue
            }
        }
        return 0L
    }
}
