package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.model.CalendarEventItem
import com.example.model.CurrencyCode
import com.example.model.DailyMaterial
import com.example.model.Expense
import com.example.model.ExpenseCategory
import com.example.model.RoutineGroup
import com.example.model.TaskItem
import com.example.model.TaskPriority
import com.example.model.UserPreferences
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.EmeraldPulse
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.SkyCalendar
import java.util.Calendar

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExpenseEditorDialog(
    initialExpense: Expense?,
    defaultCurrency: CurrencyCode,
    onDismiss: () -> Unit,
    onSave: (
        title: String,
        amount: Double,
        currency: CurrencyCode,
        category: ExpenseCategory,
        occurredAtMillis: Long,
        note: String,
    ) -> Unit,
) {
    var title by remember { mutableStateOf(initialExpense?.title.orEmpty()) }
    var amountText by remember {
        mutableStateOf(
            initialExpense?.amount?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() }.orEmpty(),
        )
    }
    var currency by remember { mutableStateOf(initialExpense?.currencyEnum ?: defaultCurrency) }
    var category by remember { mutableStateOf(initialExpense?.categoryEnum ?: ExpenseCategory.COMIDA) }
    var note by remember { mutableStateOf(initialExpense?.note.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialExpense == null) "Nuevo gasto" else "Editar gasto") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Concepto") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("expense_title_input"),
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Monto") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("expense_amount_input"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CurrencyCode.entries.forEach { code ->
                        FilterChip(
                            selected = currency == code,
                            onClick = { currency = code },
                            label = { Text(code.label) },
                        )
                    }
                }
                Text("Categoría", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ExpenseCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.label) },
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Nota opcional") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Text(error.orEmpty(), color = CoralAlert, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsed = amountText.replace(",", ".").toDoubleOrNull()
                    if (title.isBlank()) {
                        error = "Ingresa un concepto."
                    } else if (parsed == null || parsed <= 0.0) {
                        error = "Ingresa un monto válido mayor a 0."
                    } else {
                        onSave(
                            title.trim(),
                            parsed,
                            currency,
                            category,
                            initialExpense?.occurredAtMillis ?: System.currentTimeMillis(),
                            note.trim(),
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPulse, contentColor = ObsidianBackground),
                modifier = Modifier.testTag("expense_save_button"),
            ) {
                Text("Guardar", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        },
    )
}

@Composable
fun TaskEditorDialog(
    initialTask: TaskItem?,
    onDismiss: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onSave: (
        title: String,
        notes: String,
        priority: TaskPriority,
        dueAtMillis: Long,
        reminderAtMillis: Long,
    ) -> Unit,
) {
    var title by remember { mutableStateOf(initialTask?.title.orEmpty()) }
    var notes by remember { mutableStateOf(initialTask?.notes.orEmpty()) }
    var priority by remember { mutableStateOf(initialTask?.priorityEnum ?: TaskPriority.MEDIUM) }
    var reminderAtMillis by remember { mutableLongStateOf(initialTask?.reminderAtMillis ?: 0L) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialTask == null) "Nueva tarea" else "Editar tarea") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("¿Qué necesitas hacer?") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("task_title_input"),
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Detalles opcionales") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Prioridad", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TaskPriority.entries.forEach { p ->
                        FilterChip(
                            selected = priority == p,
                            onClick = { priority = p },
                            label = { Text(p.label) },
                        )
                    }
                }
                Text("Notificación de aviso", style = MaterialTheme.typography.labelLarge)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = reminderAtMillis == 0L,
                            onClick = { reminderAtMillis = 0L },
                            label = { Text("Sin aviso") },
                        )
                        FilterChip(
                            selected = reminderAtMillis > 0L && reminderAtMillis - System.currentTimeMillis() in 1..3_700_000L,
                            onClick = {
                                onRequestNotificationPermission()
                                reminderAtMillis = System.currentTimeMillis() + 30 * 60_000L
                            },
                            label = { Text("En 30 min") },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = false,
                            onClick = {
                                onRequestNotificationPermission()
                                reminderAtMillis = nextTodayOrTomorrowHour(18, 0)
                            },
                            label = { Text("18:00 hs") },
                        )
                        FilterChip(
                            selected = false,
                            onClick = {
                                onRequestNotificationPermission()
                                reminderAtMillis = nextMorningHour(9, 0)
                            },
                            label = { Text("Mañana 09:00") },
                        )
                    }
                }
                if (error != null) {
                    Text(error.orEmpty(), color = CoralAlert, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isBlank()) {
                        error = "Escribe un título para la tarea."
                    } else {
                        onSave(
                            title.trim(),
                            notes.trim(),
                            priority,
                            reminderAtMillis,
                            reminderAtMillis,
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPulse, contentColor = ObsidianBackground),
                modifier = Modifier.testTag("task_save_button"),
            ) {
                Text("Guardar", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        },
    )
}

@Composable
fun MaterialEditorDialog(
    initialMaterial: DailyMaterial?,
    onDismiss: () -> Unit,
    onSave: (name: String, category: String, routineGroup: RoutineGroup, essential: Boolean) -> Unit,
) {
    var name by remember { mutableStateOf(initialMaterial?.name.orEmpty()) }
    var category by remember { mutableStateOf(initialMaterial?.category ?: "Esenciales") }
    var group by remember { mutableStateOf(initialMaterial?.routineGroupEnum ?: RoutineGroup.DIARIO) }
    var essential by remember { mutableStateOf(initialMaterial?.essential ?: true) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialMaterial == null) "Nuevo material diario" else "Editar material") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Objeto o material") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("material_name_input"),
                )
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("Categoría (ej. Trabajo, Tecnología)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Rutina", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoutineGroup.entries.forEach { rg ->
                        FilterChip(
                            selected = group == rg,
                            onClick = { group = rg },
                            label = { Text(rg.label) },
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Imprescindible diario", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = essential, onCheckedChange = { essential = it })
                }
                if (error != null) {
                    Text(error.orEmpty(), color = CoralAlert, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isBlank()) {
                        error = "Ingresa el nombre del material."
                    } else {
                        onSave(name.trim(), category.trim().ifEmpty { "Esenciales" }, group, essential)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = AmberWarm, contentColor = ObsidianBackground),
                modifier = Modifier.testTag("material_save_button"),
            ) {
                Text("Guardar", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        },
    )
}

@Composable
fun CalendarEventEditorDialog(
    selectedDateMillis: Long,
    initialEvent: CalendarEventItem?,
    onDismiss: () -> Unit,
    onSave: (summary: String, description: String, location: String, startMillis: Long, endMillis: Long) -> Unit,
) {
    val initialCal = remember(initialEvent, selectedDateMillis) {
        Calendar.getInstance().apply {
            timeInMillis = initialEvent?.startEpochMillis ?: (selectedDateMillis + 10 * 3_600_000L)
        }
    }
    var summary by remember { mutableStateOf(initialEvent?.summary.orEmpty()) }
    var location by remember { mutableStateOf(initialEvent?.location.orEmpty()) }
    var description by remember { mutableStateOf(initialEvent?.description.orEmpty()) }
    var startHour by remember { mutableIntStateOf(initialCal.get(Calendar.HOUR_OF_DAY)) }
    var startMinute by remember { mutableIntStateOf(initialCal.get(Calendar.MINUTE)) }
    var durationHours by remember { mutableIntStateOf(1) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialEvent == null) "Nuevo evento en Google Calendar" else "Editar evento") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = summary,
                    onValueChange = { summary = it },
                    label = { Text("Título del evento") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("calendar_event_title_input"),
                )
                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = { Text("Lugar o enlace") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Notas") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "Hora de inicio: %02d:%02d hs".format(startHour, startMinute),
                    style = MaterialTheme.typography.labelLarge,
                    color = SkyCalendar,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { startHour = (startHour + 23) % 24 }) { Text("-1h") }
                    OutlinedButton(onClick = { startHour = (startHour + 1) % 24 }) { Text("+1h") }
                    OutlinedButton(onClick = { startMinute = if (startMinute == 0) 30 else 0 }) {
                        Text(if (startMinute == 0) ":30" else ":00")
                    }
                }
                Text("Duración", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 3).forEach { hrs ->
                        FilterChip(
                            selected = durationHours == hrs,
                            onClick = { durationHours = hrs },
                            label = { Text("${hrs}h") },
                        )
                    }
                }
                if (error != null) {
                    Text(error.orEmpty(), color = CoralAlert, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (summary.isBlank()) {
                        error = "El evento necesita un título."
                    } else {
                        val cal = Calendar.getInstance().apply {
                            timeInMillis = initialEvent?.startEpochMillis ?: selectedDateMillis
                            set(Calendar.HOUR_OF_DAY, startHour)
                            set(Calendar.MINUTE, startMinute)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }
                        val startMs = cal.timeInMillis
                        val endMs = startMs + durationHours * 3_600_000L
                        onSave(summary.trim(), description.trim(), location.trim(), startMs, endMs)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = SkyCalendar, contentColor = ObsidianBackground),
                modifier = Modifier.testTag("calendar_event_save_button"),
            ) {
                Text("Sincronizar", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        },
    )
}

@Composable
fun SettingsDialog(
    userEmail: String,
    preferences: UserPreferences,
    isCalendarConnected: Boolean,
    onDismiss: () -> Unit,
    onSavePreferences: (CurrencyCode, Boolean, Int, Int) -> Unit,
    onConnectCalendar: () -> Unit,
    onOpenWebCalendar: () -> Unit,
    onTestNotification: () -> Unit,
    onExportCsv: () -> Unit,
    onSignOut: () -> Unit,
) {
    var currency by remember(preferences) { mutableStateOf(preferences.primaryCurrencyEnum) }
    var briefEnabled by remember(preferences) { mutableStateOf(preferences.morningBriefEnabled) }
    var briefHour by remember(preferences) { mutableIntStateOf(preferences.morningBriefHour) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ajustes de Pulso") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Cuenta: $userEmail",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("Moneda principal", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CurrencyCode.entries.forEach { code ->
                        FilterChip(
                            selected = currency == code,
                            onClick = { currency = code },
                            label = { Text(code.label) },
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Aviso matutino de materiales", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = "Todos los días a las %02d:00 hs".format(briefHour),
                            style = MaterialTheme.typography.bodySmall,
                            color = AmberWarm,
                        )
                    }
                    Switch(checked = briefEnabled, onCheckedChange = { briefEnabled = it })
                }
                if (briefEnabled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { briefHour = (briefHour + 23) % 24 }) { Text("-1h") }
                        OutlinedButton(onClick = { briefHour = (briefHour + 1) % 24 }) { Text("+1h") }
                    }
                }
                if (!isCalendarConnected) {
                    OutlinedButton(
                        onClick = onConnectCalendar,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Vincular Google Calendar")
                    }
                }
                OutlinedButton(
                    onClick = onOpenWebCalendar,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_open_web_calendar_button"),
                ) {
                    Text("Abrir Google Calendar Web (PC)")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = onTestNotification,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Probar aviso")
                    }
                    OutlinedButton(
                        onClick = onExportCsv,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Exportar CSV")
                    }
                }
                TextButton(
                    onClick = onSignOut,
                    modifier = Modifier.fillMaxWidth().testTag("sign_out_button"),
                ) {
                    Text("Cerrar sesión de Google", color = CoralAlert)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSavePreferences(currency, briefEnabled, briefHour, 0)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPulse, contentColor = ObsidianBackground),
            ) {
                Text("Guardar", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cerrar") }
        },
    )
}

private fun nextTodayOrTomorrowHour(hour: Int, minute: Int): Long {
    val now = System.currentTimeMillis()
    val cal = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        if (timeInMillis <= now) add(Calendar.DAY_OF_YEAR, 1)
    }
    return cal.timeInMillis
}

private fun nextMorningHour(hour: Int, minute: Int): Long {
    val cal = Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, 1)
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return cal.timeInMillis
}
