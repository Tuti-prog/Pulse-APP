package com.example.ui.screens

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
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.CalendarEventItem
import com.example.model.TaskItem
import com.example.ui.CalendarAuthState
import com.example.ui.UiState
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.EmeraldPulse
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.SkyCalendar
import com.example.ui.theme.SkyDeep
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun AgendaScreen(
    selectedDateMillis: Long,
    calendarAuthState: CalendarAuthState,
    calendarEvents: List<CalendarEventItem>,
    isCalendarLoading: Boolean,
    tasksState: UiState<List<TaskItem>>,
    onSelectDate: (Long) -> Unit,
    onConnectCalendar: () -> Unit,
    onEnableDeviceCalendar: () -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    onRetryCalendarConnection: () -> Unit,
    onRefreshCalendar: () -> Unit,
    onOpenWebCalendar: () -> Unit,
    onOpenMapLocation: (String) -> Unit,
    onAddEventClick: () -> Unit,
    onEditEventClick: (CalendarEventItem) -> Unit,
    onDeleteEventClick: (CalendarEventItem) -> Unit,
) {
    val isCalendarReady = calendarAuthState is CalendarAuthState.Connected ||
        calendarAuthState is CalendarAuthState.ConnectedViaDevice
    val dayChips = remember {
        val base = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, -3)
        }
        (0 until 18).map { offset ->
            (base.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, offset) }.timeInMillis
        }
    }

    val dayStart = selectedDateMillis
    val dayEnd = dayStart + 86_400_000L

    val dayEvents = calendarEvents
        .filter { it.endEpochMillis > dayStart && it.startEpochMillis < dayEnd }
        .sortedBy { it.startEpochMillis }

    val dayTasks = (tasksState as? UiState.Success)?.data.orEmpty()
        .filter { !it.completed && it.dueAtMillis in dayStart until dayEnd }

    val monthLabel = SimpleDateFormat("MMMM yyyy", Locale("es", "AR"))
        .format(Date(selectedDateMillis))
        .replaceFirstChar { it.uppercase() }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = if (calendarAuthState is CalendarAuthState.ConnectedViaDevice) {
                                "CALENDARIO DEL TELÉFONO"
                            } else {
                                "GOOGLE CALENDAR"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = SkyCalendar,
                        )
                        Text(
                            text = monthLabel,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onOpenWebCalendar,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("agenda_open_web_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = "Abrir Google Calendar Web (PC)",
                                tint = SkyCalendar,
                            )
                        }
                        if (isCalendarReady) {
                            IconButton(
                                onClick = onRefreshCalendar,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("agenda_refresh_button"),
                            ) {
                                if (isCalendarLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = SkyCalendar,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = "Actualizar calendario",
                                        tint = SkyCalendar,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Horizontal date selector strip
            item {
                val dowFmt = SimpleDateFormat("EEE", Locale("es", "AR"))
                val domFmt = SimpleDateFormat("d", Locale("es", "AR"))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(dayChips) { dayMs ->
                        val isSelected = dayMs == selectedDateMillis
                        val dayRangeEnd = dayMs + 86_400_000L
                        val hasEvents = calendarEvents.any { it.endEpochMillis > dayMs && it.startEpochMillis < dayRangeEnd }
                        Surface(
                            color = if (isSelected) SkyCalendar else MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .width(56.dp)
                                .border(
                                    1.dp,
                                    if (isSelected) SkyCalendar else HairlineBorder,
                                    RoundedCornerShape(16.dp),
                                )
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onSelectDate(dayMs) },
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = dowFmt.format(Date(dayMs)).take(3).uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSelected) ObsidianBackground else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = domFmt.format(Date(dayMs)),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = if (isSelected) ObsidianBackground else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.Bold,
                                )
                                Spacer(Modifier.height(4.dp))
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                hasEvents && isSelected -> ObsidianBackground
                                                hasEvents -> EmeraldPulse
                                                else -> MaterialTheme.colorScheme.surface.copy(alpha = 0f)
                                            },
                                        ),
                                )
                            }
                        }
                    }
                }
            }

            if (calendarAuthState is CalendarAuthState.ApiDisabled) {
                item {
                    Surface(
                        color = SkyDeep,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, SkyCalendar.copy(alpha = 0.45f), RoundedCornerShape(20.dp)),
                    ) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.CalendarMonth,
                                    contentDescription = null,
                                    tint = SkyCalendar,
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "Activa tu agenda en Pulso",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Google Cloud tiene deshabilitada la API de Calendar (403). Usa el calendario de tu teléfono (sincronizado con Google) o activa la API en tu proyecto.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(14.dp))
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
                                    .testTag("agenda_use_device_calendar_button"),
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
                                        .testTag("agenda_activate_calendar_api_button"),
                                ) {
                                    Text("Activar API", color = SkyCalendar)
                                }
                                OutlinedButton(
                                    onClick = onRetryCalendarConnection,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("agenda_retry_calendar_api_button"),
                                ) {
                                    Text("Reintentar", color = MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                    }
                }
            } else if (!isCalendarReady) {
                item {
                    Surface(
                        color = SkyDeep,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, SkyCalendar.copy(alpha = 0.45f), RoundedCornerShape(20.dp)),
                    ) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.CalendarMonth,
                                    contentDescription = null,
                                    tint = SkyCalendar,
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "Conecta tu Google Calendar",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Autoriza acceso para ver, crear, modificar o borrar eventos de tu calendario de Google sincronizado con tu PC.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (calendarAuthState is CalendarAuthState.Error) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = calendarAuthState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            Spacer(Modifier.height(14.dp))
                            Button(
                                onClick = onConnectCalendar,
                                enabled = calendarAuthState !is CalendarAuthState.Authorizing,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SkyCalendar,
                                    contentColor = ObsidianBackground,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("agenda_connect_calendar_button"),
                            ) {
                                Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (calendarAuthState is CalendarAuthState.Authorizing) "Autorizando..." else "Vincular Google Calendar",
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = onEnableDeviceCalendar,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("agenda_fallback_device_calendar_button"),
                            ) {
                                Text("O usar calendario del teléfono", color = EmeraldPulse)
                            }
                        }
                    }
                }
            }

            if (isCalendarReady && dayEvents.isEmpty() && dayTasks.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, HairlineBorder, RoundedCornerShape(20.dp)),
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Event,
                                contentDescription = null,
                                tint = SkyCalendar,
                                modifier = Modifier.size(36.dp),
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "Día libre en tu agenda",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Toca el botón + o escribe abajo una cita para agregarla a Google Calendar.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            items(dayEvents, key = { it.id }) { event ->
                val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, HairlineBorder, RoundedCornerShape(18.dp)),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height(46.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(SkyCalendar),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (event.allDay) "Todo el día"
                                else "${timeFmt.format(Date(event.startEpochMillis))} – ${timeFmt.format(Date(event.endEpochMillis))}",
                                style = MaterialTheme.typography.labelMedium,
                                color = SkyCalendar,
                            )
                            Text(
                                text = event.summary,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (event.location.isNotBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onOpenMapLocation(event.location) }
                                        .padding(vertical = 4.dp, horizontal = 2.dp)
                                        .testTag("agenda_event_location_${event.id}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.LocationOn,
                                        contentDescription = "Abrir ubicación en Google Maps",
                                        tint = SkyCalendar,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = "${event.location} · Ver mapa",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = SkyCalendar,
                                        textDecoration = TextDecoration.Underline,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (event.description.isNotBlank()) {
                                Text(
                                    text = event.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        IconButton(
                            onClick = { onEditEventClick(event) },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Editar evento",
                                tint = SkyCalendar,
                            )
                        }
                        IconButton(
                            onClick = { onDeleteEventClick(event) },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Eliminar evento",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }

            if (dayTasks.isNotEmpty()) {
                item {
                    Text(
                        text = "Tareas para esta fecha",
                        style = MaterialTheme.typography.titleMedium,
                        color = EmeraldPulse,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                items(dayTasks, key = { "task_${it.id}" }) { task ->
                    Surface(
                        color = EmeraldDeep.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, EmeraldPulse.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.TaskAlt,
                                contentDescription = null,
                                tint = EmeraldPulse,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = task.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                if (task.notes.isNotBlank()) {
                                    Text(
                                        text = task.notes,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = onAddEventClick,
            containerColor = SkyCalendar,
            contentColor = ObsidianBackground,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("agenda_add_event_fab"),
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "Nuevo evento en Google Calendar")
        }
    }
}
