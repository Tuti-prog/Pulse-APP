package com.example.ui.screens

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.DailyMaterial
import com.example.model.RoutineGroup
import com.example.model.TaskItem
import com.example.model.TaskPriority
import com.example.ui.UiState
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.EmeraldPulse
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianBackground
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TareasMaterialesScreen(
    tasksState: UiState<List<TaskItem>>,
    materialsState: UiState<List<DailyMaterial>>,
    hasWorkspacePcScopes: Boolean,
    isPcSyncing: Boolean,
    onSyncGoogleTasks: () -> Unit,
    onOpenPcHub: () -> Unit,
    onToggleTask: (TaskItem) -> Unit,
    onAddTaskClick: () -> Unit,
    onEditTaskClick: (TaskItem) -> Unit,
    onDeleteTaskClick: (TaskItem) -> Unit,
    onToggleMaterial: (DailyMaterial) -> Unit,
    onAddMaterialClick: () -> Unit,
    onEditMaterialClick: (DailyMaterial) -> Unit,
    onDeleteMaterialClick: (DailyMaterial) -> Unit,
    onResetMaterialsClick: (List<DailyMaterial>) -> Unit,
    onSeedStarterMaterials: () -> Unit,
) {
    var segment by rememberSaveable { mutableIntStateOf(0) } // 0 = Tareas, 1 = Materiales
    var selectedRoutineFilter by rememberSaveable { mutableStateOf<String>("ALL") }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    text = if (segment == 0) "Tareas pendientes" else "Materiales del día",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.height(10.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = segment == 0,
                        onClick = { segment = 0 },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        modifier = Modifier.testTag("segment_tareas"),
                    ) {
                        Text("Tareas")
                    }
                    SegmentedButton(
                        selected = segment == 1,
                        onClick = { segment = 1 },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        modifier = Modifier.testTag("segment_materiales"),
                    ) {
                        Text("Materiales diarios")
                    }
                }
            }

            if (segment == 0) {
                when (tasksState) {
                    is UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = EmeraldPulse)
                    }
                    is UiState.Error -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(tasksState.message, color = MaterialTheme.colorScheme.error)
                    }
                    is UiState.Success -> {
                        val tasks = tasksState.data
                        val pending = tasks.filter { !it.completed }
                        val done = tasks.filter { it.completed }
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedButton(
                                        onClick = onSyncGoogleTasks,
                                        enabled = !isPcSyncing,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("tareas_sync_gtasks_button"),
                                    ) {
                                        if (isPcSyncing) {
                                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                        } else {
                                            Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                                        }
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = if (hasWorkspacePcScopes) "Sincronizar Google Tasks" else "Conectar Google Tasks",
                                            maxLines = 1,
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = onOpenPcHub,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.testTag("tareas_open_pc_button"),
                                    ) {
                                        Icon(Icons.Rounded.Computer, contentDescription = "Gestionar desde PC", modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("PC")
                                    }
                                }
                            }
                            if (tasks.isEmpty()) {
                                item {
                                    Surface(
                                        color = MaterialTheme.colorScheme.surface,
                                        shape = RoundedCornerShape(20.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .border(1.dp, HairlineBorder, RoundedCornerShape(20.dp)),
                                    ) {
                                        Column(modifier = Modifier.padding(24.dp)) {
                                            Text(
                                                text = "Tu lista de tareas está despejada",
                                                style = MaterialTheme.typography.titleLarge,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                text = "Toca + para crear una tarea con recordatorio o escríbela abajo de forma natural.",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                            items(pending, key = { it.id }) { task ->
                                TaskRowCard(
                                    task = task,
                                    onToggle = { onToggleTask(task) },
                                    onEdit = { onEditTaskClick(task) },
                                    onDelete = { onDeleteTaskClick(task) },
                                )
                            }
                            if (done.isNotEmpty()) {
                                item {
                                    Text(
                                        text = "Completadas (${done.size})",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 8.dp),
                                    )
                                }
                                items(done, key = { it.id }) { task ->
                                    TaskRowCard(
                                        task = task,
                                        onToggle = { onToggleTask(task) },
                                        onEdit = { onEditTaskClick(task) },
                                        onDelete = { onDeleteTaskClick(task) },
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                when (materialsState) {
                    is UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = AmberWarm)
                    }
                    is UiState.Error -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(materialsState.message, color = MaterialTheme.colorScheme.error)
                    }
                    is UiState.Success -> {
                        val allMaterials = materialsState.data
                        val filtered = if (selectedRoutineFilter == "ALL") {
                            allMaterials
                        } else {
                            allMaterials.filter { it.routineGroup == selectedRoutineFilter }
                        }

                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        FilterChip(
                                            selected = selectedRoutineFilter == "ALL",
                                            onClick = { selectedRoutineFilter = "ALL" },
                                            label = { Text("Todos") },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = AmberWarm,
                                                selectedLabelColor = ObsidianBackground,
                                            ),
                                        )
                                        RoutineGroup.entries.forEach { grp ->
                                            FilterChip(
                                                selected = selectedRoutineFilter == grp.name,
                                                onClick = { selectedRoutineFilter = grp.name },
                                                label = { Text(grp.label) },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = AmberWarm,
                                                    selectedLabelColor = ObsidianBackground,
                                                ),
                                            )
                                        }
                                    }
                                }
                            }

                            if (allMaterials.any { it.packed }) {
                                item {
                                    TextButton(
                                        onClick = { onResetMaterialsClick(allMaterials) },
                                        modifier = Modifier.testTag("reset_materials_button"),
                                    ) {
                                        Icon(Icons.Rounded.RestartAlt, contentDescription = null, tint = AmberWarm)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Reiniciar checklist para mañana", color = AmberWarm)
                                    }
                                }
                            }

                            if (filtered.isEmpty()) {
                                item {
                                    Surface(
                                        color = MaterialTheme.colorScheme.surface,
                                        shape = RoundedCornerShape(20.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .border(1.dp, HairlineBorder, RoundedCornerShape(20.dp)),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(18.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            Image(
                                                painter = painterResource(id = R.drawable.img_empty_essentials_1797361727099),
                                                contentDescription = "Ilustración de materiales diarios",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(150.dp)
                                                    .clip(RoundedCornerShape(14.dp)),
                                            )
                                            Spacer(Modifier.height(14.dp))
                                            Text(
                                                text = "Prepara tus materiales del día",
                                                style = MaterialTheme.typography.titleLarge,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                text = "Carga un kit base de esenciales diarios o agrega tus elementos con +.",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            if (allMaterials.isEmpty()) {
                                                Spacer(Modifier.height(12.dp))
                                                Button(
                                                    onClick = onSeedStarterMaterials,
                                                    shape = RoundedCornerShape(14.dp),
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = AmberWarm,
                                                        contentColor = ObsidianBackground,
                                                    ),
                                                    modifier = Modifier.testTag("seed_materials_button"),
                                                ) {
                                                    Icon(Icons.Rounded.AutoFixHigh, contentDescription = null)
                                                    Spacer(Modifier.width(8.dp))
                                                    Text("Cargar kit básico", fontWeight = FontWeight.Bold)
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            items(filtered, key = { it.id }) { mat ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surface,
                                    shape = RoundedCornerShape(18.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(1.dp, HairlineBorder, RoundedCornerShape(18.dp))
                                        .clip(RoundedCornerShape(18.dp))
                                        .clickable { onToggleMaterial(mat) },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = if (mat.packed) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                            contentDescription = if (mat.packed) "Preparado" else "Falta",
                                            tint = if (mat.packed) EmeraldPulse else AmberWarm,
                                            modifier = Modifier.size(24.dp),
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = mat.name,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = if (mat.packed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                                textDecoration = if (mat.packed) TextDecoration.LineThrough else TextDecoration.None,
                                            )
                                            Text(
                                                text = "${mat.routineGroupEnum.label} · ${mat.category}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        IconButton(
                                            onClick = { onEditMaterialClick(mat) },
                                            modifier = Modifier.size(44.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Edit,
                                                contentDescription = "Editar material",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        IconButton(
                                            onClick = { onDeleteMaterialClick(mat) },
                                            modifier = Modifier.size(44.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = "Eliminar material",
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { if (segment == 0) onAddTaskClick() else onAddMaterialClick() },
            containerColor = if (segment == 0) EmeraldPulse else AmberWarm,
            contentColor = ObsidianBackground,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag(if (segment == 0) "tareas_add_fab" else "materiales_add_fab"),
        ) {
            Icon(
                Icons.Rounded.Add,
                contentDescription = if (segment == 0) "Agregar tarea" else "Agregar material",
            )
        }
    }
}

@Composable
private fun TaskRowCard(
    task: TaskItem,
    onToggle: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val priorityColor = when (task.priorityEnum) {
        TaskPriority.HIGH -> CoralAlert
        TaskPriority.MEDIUM -> AmberWarm
        TaskPriority.LOW -> EmeraldPulse
    }
    val dateFmt = SimpleDateFormat("dd MMM · HH:mm", Locale("es", "AR"))

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, HairlineBorder, RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp))
            .clickable { onToggle() },
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (task.completed) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = if (task.completed) "Completada" else "Pendiente",
                tint = if (task.completed) EmeraldPulse else priorityColor,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (task.completed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    textDecoration = if (task.completed) TextDecoration.LineThrough else TextDecoration.None,
                )
                if (task.notes.isNotBlank()) {
                    Text(
                        text = task.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(priorityColor.copy(alpha = 0.16f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = task.priorityEnum.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = priorityColor,
                        )
                    }
                    if (task.reminderAtMillis > 0L) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsActive,
                                contentDescription = null,
                                tint = AmberWarm,
                                modifier = Modifier.size(13.dp),
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = dateFmt.format(Date(task.reminderAtMillis)),
                                style = MaterialTheme.typography.labelSmall,
                                color = AmberWarm,
                            )
                        }
                    }
                }
            }
            IconButton(onClick = onEdit, modifier = Modifier.size(44.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "Editar tarea",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(44.dp)) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Eliminar tarea",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
