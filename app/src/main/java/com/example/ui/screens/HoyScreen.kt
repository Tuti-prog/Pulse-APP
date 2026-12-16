package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Backpack
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.TipsAndUpdates
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.integrations.ExchangeRateSnapshot
import com.example.data.integrations.WeatherSnapshot
import com.example.model.CalendarEventItem
import com.example.model.CurrencyCode
import com.example.model.DailyMaterial
import com.example.model.Expense
import com.example.model.TaskItem
import com.example.model.computeExpenseTotalsInArs
import com.example.model.formatAmount
import com.example.ui.CalendarAuthState
import com.example.ui.PulsoTab
import com.example.ui.UiState
import com.example.ui.theme.AmberDeep
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.EmeraldPulse
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.SkyCalendar
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun HoyScreen(
    expensesState: UiState<List<Expense>>,
    tasksState: UiState<List<TaskItem>>,
    materialsState: UiState<List<DailyMaterial>>,
    calendarAuthState: CalendarAuthState,
    calendarEvents: List<CalendarEventItem>,
    primaryCurrency: CurrencyCode,
    exchangeRate: ExchangeRateSnapshot?,
    weather: WeatherSnapshot?,
    hasLocationPermission: Boolean,
    isSpeakingBrief: Boolean,
    onRequestLocation: () -> Unit,
    onToggleSpeakBrief: () -> Unit,
    onShareDailySummary: () -> Unit,
    onConnectCalendar: () -> Unit,
    onEnableDeviceCalendar: () -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onRetryCalendarConnection: () -> Unit,
    onNavigateTab: (PulsoTab) -> Unit,
    onToggleTask: (TaskItem) -> Unit,
    onToggleMaterial: (DailyMaterial) -> Unit,
    onOpenAddExpense: () -> Unit,
    onOpenAddTask: () -> Unit,
) {
    val todayLabel = SimpleDateFormat("EEEE, d 'de' MMMM", Locale("es", "AR"))
        .format(Date())
        .replaceFirstChar { it.uppercase() }

    val now = System.currentTimeMillis()
    val startToday = startOfDay(now)
    val endToday = startToday + 86_400_000L

    val todayEvents = calendarEvents
        .filter { it.endEpochMillis > startToday && it.startEpochMillis < endToday }
        .sortedBy { it.startEpochMillis }

    val expenses = (expensesState as? UiState.Success)?.data.orEmpty()
    val tasks = (tasksState as? UiState.Success)?.data.orEmpty()
    val materials = (materialsState as? UiState.Success)?.data.orEmpty()

    val monthStart = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    val monthExpenses = expenses.filter { it.occurredAtMillis >= monthStart }
    val usdToArsRate = exchangeRate?.preferredUsdToArs ?: 0.0
    val monthTotals = computeExpenseTotalsInArs(monthExpenses, usdToArsRate)

    val pendingTasks = tasks.filter { !it.completed }.take(4)
    val packedCount = materials.count { it.packed }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column {
                Text(
                    text = todayLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = EmeraldPulse,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Resumen de hoy",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
        }

        // Clima en vivo, consejo de materiales, resumen por voz y compartir
        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, HairlineBorder, RoundedCornerShape(20.dp)),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WbSunny,
                                contentDescription = "Clima actual",
                                tint = AmberWarm,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column {
                                if (weather != null) {
                                    Text(
                                        text = "${weather.temperatureC}°C · ${weather.conditionLabel}",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "Mín ${weather.minC}° / Máx ${weather.maxC}° · Lluvia ${weather.rainChancePercent}%" +
                                            if (weather.usingDeviceLocation) " · Tu zona" else " · Ref. BA",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    Text(
                                        text = "Clima y asistente diario",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = "Consultando pronóstico en vivo...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        if (!hasLocationPermission) {
                            OutlinedButton(
                                onClick = onRequestLocation,
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("hoy_request_location_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MyLocation,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = SkyCalendar,
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Ubicación",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SkyCalendar,
                                )
                            }
                        }
                    }

                    if (weather?.materialAdvice != null) {
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            color = AmberDeep.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, AmberWarm.copy(alpha = 0.4f), RoundedCornerShape(12.dp)),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.TipsAndUpdates,
                                    contentDescription = null,
                                    tint = AmberWarm,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = weather.materialAdvice,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = onToggleSpeakBrief,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isSpeakingBrief) AmberWarm else EmeraldPulse,
                                contentColor = ObsidianBackground,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("hoy_speak_brief_button"),
                        ) {
                            Icon(
                                imageVector = if (isSpeakingBrief) Icons.Rounded.Stop else Icons.Rounded.VolumeUp,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isSpeakingBrief) "Detener voz" else "Escuchar mi día",
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButton(
                            onClick = onShareDailySummary,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("hoy_share_brief_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = "Compartir resumen del día",
                                modifier = Modifier.size(18.dp),
                                tint = SkyCalendar,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Compartir", color = SkyCalendar)
                        }
                    }
                }
            }
        }

        // Gastos + Materiales summary row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .weight(1f)
                        .border(1.dp, HairlineBorder, RoundedCornerShape(20.dp))
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { onNavigateTab(PulsoTab.GASTOS) }
                        .testTag("hoy_expenses_card"),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Payments,
                                contentDescription = null,
                                tint = EmeraldPulse,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Gastos del mes (ARS)",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = formatAmount(monthTotals.combinedTotalInArs, CurrencyCode.ARS),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(4.dp))
                        val subtitle = when {
                            monthTotals.hasUnconvertedUsd ->
                                "+ ${formatAmount(monthTotals.usdNativeTotal, CurrencyCode.USD)} (sin cotización)"
                            monthTotals.usdNativeTotal > 0.0 ->
                                "Incluye ${formatAmount(monthTotals.usdNativeTotal, CurrencyCode.USD)}"
                            else -> "Total en pesos"
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .weight(1f)
                        .border(1.dp, HairlineBorder, RoundedCornerShape(20.dp))
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { onNavigateTab(PulsoTab.TAREAS) }
                        .testTag("hoy_materials_card"),
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val progress = if (materials.isEmpty()) 0f else packedCount.toFloat() / materials.size.toFloat()
                        Box(
                            modifier = Modifier.size(48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val stroke = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
                                drawArc(
                                    color = HairlineBorder,
                                    startAngle = 0f,
                                    sweepAngle = 360f,
                                    useCenter = false,
                                    style = stroke,
                                )
                                drawArc(
                                    color = AmberWarm,
                                    startAngle = -90f,
                                    sweepAngle = 360f * progress,
                                    useCenter = false,
                                    style = stroke,
                                )
                            }
                            Text(
                                text = "$packedCount/${materials.size}",
                                style = MaterialTheme.typography.labelMedium,
                                color = AmberWarm,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Materiales",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = if (materials.isEmpty()) "Sin ítems"
                                else if (packedCount == materials.size) "¡Todo listo!"
                                else "Faltan ${materials.size - packedCount}",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }

        // Google Calendar preview card
        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, HairlineBorder, RoundedCornerShape(20.dp)),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.CalendarMonth,
                                contentDescription = null,
                                tint = SkyCalendar,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Agenda de hoy",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        TextButton(onClick = { onNavigateTab(PulsoTab.AGENDA) }) {
                            Text("Ver todo", color = SkyCalendar)
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    when (calendarAuthState) {
                        is CalendarAuthState.Connected,
                        is CalendarAuthState.ConnectedViaDevice,
                        -> {
                            if (todayEvents.isEmpty()) {
                                Text(
                                    text = if (calendarAuthState is CalendarAuthState.ConnectedViaDevice) {
                                        "No tienes eventos para hoy en tu calendario del teléfono."
                                    } else {
                                        "No tienes eventos programados para hoy en Google Calendar."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                todayEvents.take(4).forEach { ev ->
                                    val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .width(3.dp)
                                                .height(28.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(SkyCalendar),
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = ev.summary,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (ev.location.isNotBlank()) {
                                                Text(
                                                    text = ev.location,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                        Text(
                                            text = if (ev.allDay) "Todo el día" else timeFmt.format(Date(ev.startEpochMillis)),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = SkyCalendar,
                                        )
                                    }
                                }
                            }
                        }
                        is CalendarAuthState.Authorizing -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = SkyCalendar,
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "Conectando con Google Calendar...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        is CalendarAuthState.ApiDisabled -> {
                            Text(
                                text = "Google Cloud tiene deshabilitada la API de Calendar (403). Usa el calendario sincronizado de tu teléfono o habilita la API en Cloud.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = onEnableDeviceCalendar,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = EmeraldPulse,
                                    contentColor = ObsidianBackground,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("hoy_enable_device_calendar_button"),
                            ) {
                                Icon(Icons.Rounded.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Usar Calendario del teléfono", fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = { onOpenExternalUrl(calendarAuthState.activationUrl) },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("hoy_activate_calendar_api_button"),
                                ) {
                                    Text("Activar API", color = SkyCalendar)
                                }
                                OutlinedButton(
                                    onClick = onRetryCalendarConnection,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("hoy_retry_calendar_api_button"),
                                ) {
                                    Text("Reintentar", color = MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                        else -> {
                            Text(
                                text = "Vincula Google Calendar para ver y modificar tus eventos entre teléfono y PC.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = onConnectCalendar,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SkyCalendar,
                                    contentColor = MaterialTheme.colorScheme.onSecondary,
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("hoy_connect_calendar_button"),
                            ) {
                                Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Vincular Google Calendar", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // Materiales del día quick check
        if (materials.isNotEmpty()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, HairlineBorder, RoundedCornerShape(20.dp)),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Backpack,
                                    contentDescription = null,
                                    tint = AmberWarm,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Para llevar hoy",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            TextButton(onClick = { onNavigateTab(PulsoTab.TAREAS) }) {
                                Text("Checklist", color = AmberWarm)
                            }
                        }

                        materials.take(5).forEach { mat ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onToggleMaterial(mat) }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = if (mat.packed) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                    contentDescription = if (mat.packed) "Listo" else "Pendiente",
                                    tint = if (mat.packed) EmeraldPulse else AmberWarm,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = mat.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = if (mat.packed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                    textDecoration = if (mat.packed) TextDecoration.LineThrough else TextDecoration.None,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = mat.routineGroupEnum.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Tareas pendientes
        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, HairlineBorder, RoundedCornerShape(20.dp)),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.TaskAlt,
                                contentDescription = null,
                                tint = EmeraldPulse,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Tareas pendientes",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Row {
                            TextButton(onClick = onOpenAddTask) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Nueva", color = EmeraldPulse)
                            }
                        }
                    }

                    if (pendingTasks.isEmpty()) {
                        Text(
                            text = "Sin tareas pendientes. Escribe abajo lo que necesites anotar o agrega una tarea.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    } else {
                        pendingTasks.forEach { task ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onToggleTask(task) }
                                    .padding(vertical = 8.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RadioButtonUnchecked,
                                    contentDescription = "Completar tarea",
                                    tint = EmeraldPulse,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = task.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    if (task.reminderAtMillis > 0L) {
                                        val remFmt = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())
                                        Text(
                                            text = "Aviso: ${remFmt.format(Date(task.reminderAtMillis))}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = AmberWarm,
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when (task.priorityEnum) {
                                                com.example.model.TaskPriority.HIGH -> MaterialTheme.colorScheme.error
                                                com.example.model.TaskPriority.MEDIUM -> AmberWarm
                                                com.example.model.TaskPriority.LOW -> EmeraldPulse
                                            },
                                        ),
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TextButton(onClick = onOpenAddExpense) {
                            Text("+ Anotar gasto", color = EmeraldPulse)
                        }
                        TextButton(onClick = { onNavigateTab(PulsoTab.TAREAS) }) {
                            Text("Ver todas las tareas", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

private fun startOfDay(epochMillis: Long): Long {
    val cal = Calendar.getInstance().apply {
        timeInMillis = epochMillis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return cal.timeInMillis
}
