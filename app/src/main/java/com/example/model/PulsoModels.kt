package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.text.NumberFormat
import java.util.Locale

enum class CurrencyCode(val code: String, val symbol: String, val label: String) {
    ARS("ARS", "$", "Pesos (ARS)"),
    USD("USD", "US$", "Dólares (USD)");

    companion object {
        fun fromRaw(raw: String?): CurrencyCode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: ARS
    }
}

enum class ExpenseCategory(val label: String) {
    COMIDA("Comida"),
    TRANSPORTE("Transporte"),
    SERVICIOS("Servicios"),
    COMPRAS("Compras"),
    SALUD("Salud"),
    OCIO("Ocio"),
    OTROS("Otros");

    companion object {
        fun fromRaw(raw: String?): ExpenseCategory =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: OTROS
    }
}

enum class TaskPriority(val label: String) {
    HIGH("Alta"),
    MEDIUM("Media"),
    LOW("Baja");

    companion object {
        fun fromRaw(raw: String?): TaskPriority =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MEDIUM
    }
}

enum class RoutineGroup(val label: String) {
    DIARIO("Diario"),
    TRABAJO("Trabajo"),
    SALIDA("Salida");

    companion object {
        fun fromRaw(raw: String?): RoutineGroup =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: DIARIO
    }
}

@Keep
@IgnoreExtraProperties
data class Expense(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val amount: Double = 0.0,
    val currency: String = CurrencyCode.ARS.code,
    val category: String = ExpenseCategory.OTROS.name,
    val occurredAtMillis: Long = 0L,
    val note: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val currencyEnum: CurrencyCode get() = CurrencyCode.fromRaw(currency)
    val categoryEnum: ExpenseCategory get() = ExpenseCategory.fromRaw(category)
}

@Keep
@IgnoreExtraProperties
data class TaskItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val notes: String = "",
    val priority: String = TaskPriority.MEDIUM.name,
    val dueAtMillis: Long = 0L,
    val reminderAtMillis: Long = 0L,
    val completed: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val priorityEnum: TaskPriority get() = TaskPriority.fromRaw(priority)
}

@Keep
@IgnoreExtraProperties
data class DailyMaterial(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val category: String = "Esenciales",
    val routineGroup: String = RoutineGroup.DIARIO.name,
    val packed: Boolean = false,
    val essential: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val routineGroupEnum: RoutineGroup get() = RoutineGroup.fromRaw(routineGroup)
}

@Keep
@IgnoreExtraProperties
data class UserPreferences(
    @DocumentId val id: String = "",
    val userId: String = "",
    val primaryCurrency: String = CurrencyCode.ARS.code,
    val morningBriefEnabled: Boolean = true,
    val morningBriefHour: Int = 8,
    val morningBriefMinute: Int = 0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val primaryCurrencyEnum: CurrencyCode get() = CurrencyCode.fromRaw(primaryCurrency)
}

data class CalendarEventItem(
    val id: String,
    val summary: String,
    val description: String = "",
    val location: String = "",
    val startEpochMillis: Long,
    val endEpochMillis: Long,
    val allDay: Boolean = false,
    val htmlLink: String = "",
)

data class ParsedExpenseDraft(
    val title: String,
    val amount: Double,
    val currency: CurrencyCode,
    val category: ExpenseCategory,
    val note: String = "",
)

data class ParsedTaskDraft(
    val title: String,
    val notes: String = "",
    val priority: TaskPriority,
    val dueAtMillis: Long = 0L,
    val reminderAtMillis: Long = 0L,
)

data class ParsedMaterialDraft(
    val name: String,
    val category: String,
    val routineGroup: RoutineGroup,
    val essential: Boolean = true,
)

data class ParsedCalendarEventDraft(
    val summary: String,
    val description: String = "",
    val location: String = "",
    val startEpochMillis: Long,
    val endEpochMillis: Long,
    val reminderMinutesBefore: Int = 15,
)

data class ParsedCapturePlan(
    val expenses: List<ParsedExpenseDraft> = emptyList(),
    val tasks: List<ParsedTaskDraft> = emptyList(),
    val materials: List<ParsedMaterialDraft> = emptyList(),
    val events: List<ParsedCalendarEventDraft> = emptyList(),
    val summaryMessage: String = "",
)

data class CreatedBatchRecord(
    val originalPrompt: String,
    val expenseIds: List<String> = emptyList(),
    val taskIds: List<String> = emptyList(),
    val materialIds: List<String> = emptyList(),
    val calendarEventIds: List<String> = emptyList(),
    val scheduledNotificationIds: List<Int> = emptyList(),
    val summaryLabel: String,
)

fun Expense.amountInArs(usdToArsRate: Double): Double? = when (currencyEnum) {
    CurrencyCode.ARS -> amount
    CurrencyCode.USD -> if (usdToArsRate > 0.0) amount * usdToArsRate else null
}

data class ExpenseArsTotals(
    val arsNativeTotal: Double,
    val usdNativeTotal: Double,
    val usdEquivalentInArs: Double?,
    val combinedTotalInArs: Double,
    val hasUnconvertedUsd: Boolean,
)

fun computeExpenseTotalsInArs(
    expenses: List<Expense>,
    usdToArsRate: Double,
): ExpenseArsTotals {
    val arsSum = expenses.filter { it.currencyEnum == CurrencyCode.ARS }.sumOf { it.amount }
    val usdSum = expenses.filter { it.currencyEnum == CurrencyCode.USD }.sumOf { it.amount }
    val hasUsd = usdSum > 0.0
    val usdInArs = when {
        !hasUsd -> 0.0
        usdToArsRate > 0.0 -> usdSum * usdToArsRate
        else -> null
    }
    return ExpenseArsTotals(
        arsNativeTotal = arsSum,
        usdNativeTotal = usdSum,
        usdEquivalentInArs = usdInArs,
        combinedTotalInArs = arsSum + (usdInArs ?: 0.0),
        hasUnconvertedUsd = hasUsd && usdToArsRate <= 0.0,
    )
}

fun formatAmount(amount: Double, currency: CurrencyCode): String {
    val locale = Locale("es", "AR")
    val nf = NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = if (currency == CurrencyCode.USD && amount % 1.0 != 0.0) 2 else 0
        maximumFractionDigits = 2
    }
    return "${currency.symbol} ${nf.format(amount)}"
}
