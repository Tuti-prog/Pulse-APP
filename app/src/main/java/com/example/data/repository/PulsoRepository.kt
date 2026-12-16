package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.firebase.OperationType
import com.example.data.firebase.handleFirestoreError
import com.example.model.CurrencyCode
import com.example.model.DailyMaterial
import com.example.model.Expense
import com.example.model.ExpenseCategory
import com.example.model.RoutineGroup
import com.example.model.TaskItem
import com.example.model.TaskPriority
import com.example.model.UserPreferences
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class PulsoRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id),
        ),
    )

    private fun requireAuthorizedUserId(expectedUserId: String): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("Debes iniciar sesión con Google para acceder a tus datos.")
        check(uid == expectedUserId) { "La cuenta activa cambió; operación cancelada." }
        return uid
    }

    fun observeExpenses(userId: String): Flow<List<Expense>> = flow {
        val uid = requireAuthorizedUserId(userId)
        val path = "users/$uid/expenses"
        emitAll(
            db.collection("users").document(uid).collection("expenses")
                .orderBy("occurredAtMillis", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Expense::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                },
        )
    }

    fun observeTasks(userId: String): Flow<List<TaskItem>> = flow {
        val uid = requireAuthorizedUserId(userId)
        val path = "users/$uid/tasks"
        emitAll(
            db.collection("users").document(uid).collection("tasks")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        TaskItem::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                },
        )
    }

    fun observeMaterials(userId: String): Flow<List<DailyMaterial>> = flow {
        val uid = requireAuthorizedUserId(userId)
        val path = "users/$uid/materials"
        emitAll(
            db.collection("users").document(uid).collection("materials")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        DailyMaterial::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                },
        )
    }

    fun observePreferences(userId: String): Flow<UserPreferences> = flow {
        val uid = requireAuthorizedUserId(userId)
        val docRef = db.collection("users").document(uid).collection("preferences").document("settings")
        val path = docRef.path
        emitAll(
            docRef.snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        UserPreferences::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ) ?: UserPreferences(id = "settings", userId = uid)
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                },
        )
    }

    suspend fun addExpense(
        userId: String,
        title: String,
        amount: Double,
        currency: CurrencyCode,
        category: ExpenseCategory,
        occurredAtMillis: Long,
        note: String = "",
    ): Result<String> {
        var docPath = "users/$userId/expenses"
        return try {
            val uid = requireAuthorizedUserId(userId)
            val cleanTitle = title.trim().take(120)
            require(cleanTitle.isNotEmpty()) { "El título del gasto no puede estar vacío." }
            require(amount > 0.0 && amount <= 1_000_000_000.0) { "El monto debe ser positivo." }
            require(occurredAtMillis > 0L) { "La fecha debe ser válida." }

            val docRef = db.collection("users").document(uid).collection("expenses").document()
            docPath = docRef.path
            val cleanNote = note.trim().take(300)
            val payload = buildMap<String, Any> {
                put("userId", uid)
                put("title", cleanTitle)
                put("amount", amount)
                put("currency", currency.code)
                put("category", category.name)
                put("occurredAtMillis", occurredAtMillis)
                if (cleanNote.isNotEmpty()) put("note", cleanNote)
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateExpense(
        userId: String,
        expenseId: String,
        title: String,
        amount: Double,
        currency: CurrencyCode,
        category: ExpenseCategory,
        occurredAtMillis: Long,
        note: String = "",
    ): Result<Unit> {
        val docPath = "users/$userId/expenses/$expenseId"
        return try {
            val uid = requireAuthorizedUserId(userId)
            require(expenseId.isNotBlank()) { "ID de gasto inválido." }
            val cleanTitle = title.trim().take(120)
            require(cleanTitle.isNotEmpty()) { "El título del gasto no puede estar vacío." }
            require(amount > 0.0 && amount <= 1_000_000_000.0) { "El monto debe ser positivo." }
            val cleanNote = note.trim().take(300)
            val updates = mapOf(
                "title" to cleanTitle,
                "amount" to amount,
                "currency" to currency.code,
                "category" to category.name,
                "occurredAtMillis" to occurredAtMillis,
                "note" to cleanNote,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            db.collection("users").document(uid).collection("expenses").document(expenseId)
                .update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteExpense(userId: String, expenseId: String): Result<Unit> {
        val docPath = "users/$userId/expenses/$expenseId"
        return try {
            val uid = requireAuthorizedUserId(userId)
            require(expenseId.isNotBlank()) { "ID de gasto inválido." }
            db.collection("users").document(uid).collection("expenses").document(expenseId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addTask(
        userId: String,
        title: String,
        notes: String = "",
        priority: TaskPriority = TaskPriority.MEDIUM,
        dueAtMillis: Long = 0L,
        reminderAtMillis: Long = 0L,
    ): Result<String> {
        var docPath = "users/$userId/tasks"
        return try {
            val uid = requireAuthorizedUserId(userId)
            val cleanTitle = title.trim().take(160)
            require(cleanTitle.isNotEmpty()) { "La tarea necesita un título." }
            val cleanNotes = notes.trim().take(500)
            val docRef = db.collection("users").document(uid).collection("tasks").document()
            docPath = docRef.path
            val payload = buildMap<String, Any> {
                put("userId", uid)
                put("title", cleanTitle)
                if (cleanNotes.isNotEmpty()) put("notes", cleanNotes)
                put("priority", priority.name)
                if (dueAtMillis > 0L) put("dueAtMillis", dueAtMillis)
                if (reminderAtMillis > 0L) put("reminderAtMillis", reminderAtMillis)
                put("completed", false)
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateTask(
        userId: String,
        taskId: String,
        title: String,
        notes: String,
        priority: TaskPriority,
        dueAtMillis: Long,
        reminderAtMillis: Long,
        completed: Boolean,
    ): Result<Unit> {
        val docPath = "users/$userId/tasks/$taskId"
        return try {
            val uid = requireAuthorizedUserId(userId)
            require(taskId.isNotBlank()) { "ID de tarea inválido." }
            val cleanTitle = title.trim().take(160)
            require(cleanTitle.isNotEmpty()) { "La tarea necesita un título." }
            val updates = mapOf(
                "title" to cleanTitle,
                "notes" to notes.trim().take(500),
                "priority" to priority.name,
                "dueAtMillis" to dueAtMillis.coerceAtLeast(0L),
                "reminderAtMillis" to reminderAtMillis.coerceAtLeast(0L),
                "completed" to completed,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            db.collection("users").document(uid).collection("tasks").document(taskId)
                .update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleTaskCompleted(userId: String, taskId: String, completed: Boolean): Result<Unit> {
        val docPath = "users/$userId/tasks/$taskId"
        return try {
            val uid = requireAuthorizedUserId(userId)
            require(taskId.isNotBlank()) { "ID de tarea inválido." }
            db.collection("users").document(uid).collection("tasks").document(taskId)
                .update(
                    mapOf(
                        "completed" to completed,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteTask(userId: String, taskId: String): Result<Unit> {
        val docPath = "users/$userId/tasks/$taskId"
        return try {
            val uid = requireAuthorizedUserId(userId)
            require(taskId.isNotBlank()) { "ID de tarea inválido." }
            db.collection("users").document(uid).collection("tasks").document(taskId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addMaterial(
        userId: String,
        name: String,
        category: String = "Esenciales",
        routineGroup: RoutineGroup = RoutineGroup.DIARIO,
        essential: Boolean = true,
    ): Result<String> {
        var docPath = "users/$userId/materials"
        return try {
            val uid = requireAuthorizedUserId(userId)
            val cleanName = name.trim().take(120)
            val cleanCategory = category.trim().ifEmpty { "Esenciales" }.take(60)
            require(cleanName.isNotEmpty()) { "El material necesita un nombre." }
            val docRef = db.collection("users").document(uid).collection("materials").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "name" to cleanName,
                "category" to cleanCategory,
                "routineGroup" to routineGroup.name,
                "packed" to false,
                "essential" to essential,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleMaterialPacked(
        userId: String,
        materialId: String,
        packed: Boolean,
    ): Result<Unit> {
        val docPath = "users/$userId/materials/$materialId"
        return try {
            val uid = requireAuthorizedUserId(userId)
            require(materialId.isNotBlank()) { "ID de material inválido." }
            db.collection("users").document(uid).collection("materials").document(materialId)
                .update(
                    mapOf(
                        "packed" to packed,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateMaterial(
        userId: String,
        materialId: String,
        name: String,
        category: String,
        routineGroup: RoutineGroup,
        essential: Boolean,
    ): Result<Unit> {
        val docPath = "users/$userId/materials/$materialId"
        return try {
            val uid = requireAuthorizedUserId(userId)
            require(materialId.isNotBlank()) { "ID de material inválido." }
            val cleanName = name.trim().take(120)
            require(cleanName.isNotEmpty()) { "El material necesita un nombre." }
            val cleanCategory = category.trim().ifEmpty { "Esenciales" }.take(60)
            db.collection("users").document(uid).collection("materials").document(materialId)
                .update(
                    mapOf(
                        "name" to cleanName,
                        "category" to cleanCategory,
                        "routineGroup" to routineGroup.name,
                        "essential" to essential,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteMaterial(userId: String, materialId: String): Result<Unit> {
        val docPath = "users/$userId/materials/$materialId"
        return try {
            val uid = requireAuthorizedUserId(userId)
            require(materialId.isNotBlank()) { "ID de material inválido." }
            db.collection("users").document(uid).collection("materials").document(materialId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun resetDailyMaterials(userId: String, materialIds: List<String>): Result<Unit> {
        val docPath = "users/$userId/materials"
        return try {
            val uid = requireAuthorizedUserId(userId)
            if (materialIds.isEmpty()) return Result.success(Unit)
            val batch = db.batch()
            val col = db.collection("users").document(uid).collection("materials")
            materialIds.forEach { id ->
                batch.update(
                    col.document(id),
                    mapOf(
                        "packed" to false,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun savePreferences(
        userId: String,
        primaryCurrency: CurrencyCode,
        morningBriefEnabled: Boolean,
        morningBriefHour: Int,
        morningBriefMinute: Int,
    ): Result<Unit> {
        val docPath = "users/$userId/preferences/settings"
        return try {
            val uid = requireAuthorizedUserId(userId)
            val docRef = db.collection("users").document(uid).collection("preferences").document("settings")
            val existingSnap = docRef.get().await()
            if (existingSnap.exists()) {
                docRef.update(
                    mapOf(
                        "primaryCurrency" to primaryCurrency.code,
                        "morningBriefEnabled" to morningBriefEnabled,
                        "morningBriefHour" to morningBriefHour.coerceIn(0, 23),
                        "morningBriefMinute" to morningBriefMinute.coerceIn(0, 59),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "primaryCurrency" to primaryCurrency.code,
                        "morningBriefEnabled" to morningBriefEnabled,
                        "morningBriefHour" to morningBriefHour.coerceIn(0, 23),
                        "morningBriefMinute" to morningBriefMinute.coerceIn(0, 59),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }
}
