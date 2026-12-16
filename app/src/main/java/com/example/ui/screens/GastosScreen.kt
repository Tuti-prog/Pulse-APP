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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.integrations.ExchangeRateSnapshot
import com.example.model.CurrencyCode
import com.example.model.Expense
import com.example.model.ExpenseCategory
import com.example.model.amountInArs
import com.example.model.computeExpenseTotalsInArs
import com.example.model.formatAmount
import com.example.ui.UiState
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.EmeraldPulse
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.SkyCalendar
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun GastosScreen(
    expensesState: UiState<List<Expense>>,
    primaryCurrency: CurrencyCode,
    exchangeRate: ExchangeRateSnapshot?,
    onRefreshExchangeRate: () -> Unit,
    onAddExpenseClick: () -> Unit,
    onEditExpenseClick: (Expense) -> Unit,
    onDeleteExpenseClick: (Expense) -> Unit,
) {
    var selectedFilter by rememberSaveable { mutableStateOf<String>("ALL") }
    var selectedRateKind by rememberSaveable { mutableStateOf<String>("MEP") }

    Box(modifier = Modifier.fillMaxSize()) {
        when (expensesState) {
            is UiState.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = EmeraldPulse)
                }
            }
            is UiState.Error -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = expensesState.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
            is UiState.Success -> {
                val allExpenses = expensesState.data
                val monthStart = Calendar.getInstance().apply {
                    set(Calendar.DAY_OF_MONTH, 1)
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis

                val monthExpenses = allExpenses.filter { it.occurredAtMillis >= monthStart }
                val refRate = exchangeRate?.rateFor(selectedRateKind) ?: 0.0
                val activeRateLabel = when {
                    selectedRateKind == "BLUE" && (exchangeRate?.blueSell ?: 0.0) > 0.0 -> "Blue"
                    selectedRateKind == "OFICIAL" && (exchangeRate?.oficialSell ?: 0.0) > 0.0 -> "Oficial"
                    (exchangeRate?.mepSell ?: 0.0) > 0.0 -> "MEP"
                    (exchangeRate?.blueSell ?: 0.0) > 0.0 -> "Blue"
                    else -> "Oficial"
                }

                val monthTotals = computeExpenseTotalsInArs(monthExpenses, refRate)
                val allTotals = computeExpenseTotalsInArs(allExpenses, refRate)

                val filteredExpenses = when (selectedFilter) {
                    "ARS" -> allExpenses.filter { it.currencyEnum == CurrencyCode.ARS }
                    "USD" -> allExpenses.filter { it.currencyEnum == CurrencyCode.USD }
                    else -> allExpenses
                }

                val breakdownList = when (selectedFilter) {
                    "USD" -> monthExpenses.filter { it.currencyEnum == CurrencyCode.USD }
                    "ARS" -> monthExpenses.filter { it.currencyEnum == CurrencyCode.ARS }
                    else -> monthExpenses
                }
                val byCategory = ExpenseCategory.entries
                    .map { cat ->
                        val catItems = breakdownList.filter { it.categoryEnum == cat }
                        val sumInArs = catItems.sumOf { it.amountInArs(refRate) ?: 0.0 }
                        cat to sumInArs
                    }
                    .filter { it.second > 0.0 }
                    .sortedByDescending { it.second }
                val breakdownTotalArs = byCategory.sumOf { it.second }.coerceAtLeast(1.0)

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        Text(
                            text = "Control de gastos",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }

                    // Total consolidado en Pesos (ARS), incluyendo gastos en USD
                    item {
                        Surface(
                            color = EmeraldDeep.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, EmeraldPulse.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
                                .testTag("gastos_total_ars_card"),
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    text = "TOTAL DEL MES EN PESOS (ARS)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = EmeraldPulse,
                                    fontWeight = FontWeight.Bold,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = formatAmount(monthTotals.combinedTotalInArs, CurrencyCode.ARS),
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.Bold,
                                )
                                Spacer(Modifier.height(6.dp))
                                val detailText = when {
                                    monthTotals.hasUnconvertedUsd ->
                                        "${formatAmount(monthTotals.arsNativeTotal, CurrencyCode.ARS)} + ${formatAmount(monthTotals.usdNativeTotal, CurrencyCode.USD)} (actualiza cotización para sumar USD en pesos)"
                                    monthTotals.usdNativeTotal > 0.0 ->
                                        "${formatAmount(monthTotals.arsNativeTotal, CurrencyCode.ARS)} en ARS + ${formatAmount(monthTotals.usdNativeTotal, CurrencyCode.USD)} (≈ ${formatAmount(monthTotals.usdEquivalentInArs ?: 0.0, CurrencyCode.ARS)} al dólar $activeRateLabel)"
                                    else -> "Total acumulado del mes en pesos argentinos"
                                }
                                Text(
                                    text = detailText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (allExpenses.size > monthExpenses.size) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "Total histórico acumulado: ${formatAmount(allTotals.combinedTotalInArs, CurrencyCode.ARS)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = AmberWarm,
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CurrencySummaryCard(
                                label = "Mes en ARS",
                                amountText = formatAmount(monthTotals.arsNativeTotal, CurrencyCode.ARS),
                                secondaryText = null,
                                accent = EmeraldPulse,
                                highlighted = true,
                                modifier = Modifier.weight(1f),
                            )
                            CurrencySummaryCard(
                                label = "Mes en USD",
                                amountText = formatAmount(monthTotals.usdNativeTotal, CurrencyCode.USD),
                                secondaryText = if (monthTotals.usdNativeTotal > 0.0 && monthTotals.usdEquivalentInArs != null) {
                                    "≈ ${formatAmount(monthTotals.usdEquivalentInArs, CurrencyCode.ARS)}"
                                } else {
                                    null
                                },
                                accent = SkyCalendar,
                                highlighted = false,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, HairlineBorder, RoundedCornerShape(18.dp)),
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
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
                                            imageVector = Icons.Rounded.CurrencyExchange,
                                            contentDescription = null,
                                            tint = AmberWarm,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "Cotización ARS/USD en vivo",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = AmberWarm,
                                        )
                                    }
                                    IconButton(
                                        onClick = onRefreshExchangeRate,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("gastos_refresh_rates_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = "Actualizar cotización ARS/USD",
                                            tint = AmberWarm,
                                        )
                                    }
                                }
                                if (exchangeRate != null && refRate > 0.0) {
                                    val quoteItems = buildList {
                                        if (exchangeRate.oficialSell > 0.0) {
                                            add("Oficial ${formatAmount(exchangeRate.oficialSell, CurrencyCode.ARS)}")
                                        }
                                        if (exchangeRate.mepSell > 0.0) {
                                            add("MEP ${formatAmount(exchangeRate.mepSell, CurrencyCode.ARS)}")
                                        }
                                        if (exchangeRate.blueSell > 0.0) {
                                            add("Blue ${formatAmount(exchangeRate.blueSell, CurrencyCode.ARS)}")
                                        }
                                    }.joinToString(" · ")
                                    Text(
                                        text = quoteItems,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf("MEP" to "Dólar MEP", "BLUE" to "Dólar Blue", "OFICIAL" to "Oficial").forEach { (kind, label) ->
                                            FilterChip(
                                                selected = selectedRateKind == kind,
                                                onClick = { selectedRateKind = kind },
                                                label = { Text(label) },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = AmberWarm,
                                                    selectedLabelColor = ObsidianBackground,
                                                ),
                                            )
                                        }
                                    }
                                } else {
                                    Text(
                                        text = "Toca actualizar para consultar dólar Oficial, MEP y Blue.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("ALL" to "Todos", "ARS" to "ARS ($)", "USD" to "USD (US$)").forEach { (key, label) ->
                                FilterChip(
                                    selected = selectedFilter == key,
                                    onClick = { selectedFilter = key },
                                    label = { Text(label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = EmeraldPulse,
                                        selectedLabelColor = ObsidianBackground,
                                    ),
                                )
                            }
                        }
                    }

                    if (byCategory.isNotEmpty()) {
                        item {
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(20.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, HairlineBorder, RoundedCornerShape(20.dp)),
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text(
                                        text = "Distribución del mes en pesos (ARS)",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    byCategory.forEach { (category, sumArs) ->
                                        val ratio = (sumArs / breakdownTotalArs).toFloat().coerceIn(0f, 1f)
                                        Column(modifier = Modifier.padding(vertical = 5.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                            ) {
                                                Text(
                                                    text = category.label,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                Text(
                                                    text = formatAmount(sumArs, CurrencyCode.ARS),
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                )
                                            }
                                            Spacer(Modifier.height(4.dp))
                                            LinearProgressIndicator(
                                                progress = { ratio },
                                                color = EmeraldPulse,
                                                trackColor = HairlineBorder,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(7.dp)
                                                    .clip(RoundedCornerShape(4.dp)),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (filteredExpenses.isEmpty()) {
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
                                        imageVector = Icons.Rounded.Payments,
                                        contentDescription = null,
                                        tint = EmeraldPulse,
                                        modifier = Modifier.size(36.dp),
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        text = "Aún no hay gastos registrados",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "Escribe abajo \"Gasté 8500 en café\" o toca + para agregar un movimiento.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    items(filteredExpenses, key = { it.id }) { expense ->
                        val dateFmt = SimpleDateFormat("dd MMM · HH:mm", Locale("es", "AR"))
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, HairlineBorder, RoundedCornerShape(18.dp))
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { onEditExpenseClick(expense) },
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (expense.currencyEnum == CurrencyCode.ARS) {
                                                EmeraldPulse.copy(alpha = 0.14f)
                                            } else {
                                                SkyCalendar.copy(alpha = 0.14f)
                                            },
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = expense.currencyEnum.symbol,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = if (expense.currencyEnum == CurrencyCode.ARS) EmeraldPulse else SkyCalendar,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = expense.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${expense.categoryEnum.label} · ${dateFmt.format(Date(expense.occurredAtMillis))}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (expense.note.isNotBlank()) {
                                        Text(
                                            text = expense.note,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = AmberWarm,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = formatAmount(expense.amount, expense.currencyEnum),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    if (expense.currencyEnum == CurrencyCode.USD && refRate > 0.0) {
                                        Text(
                                            text = "≈ ${formatAmount(expense.amount * refRate, CurrencyCode.ARS)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = EmeraldPulse,
                                        )
                                    }
                                    Row {
                                        IconButton(
                                            onClick = { onEditExpenseClick(expense) },
                                            modifier = Modifier.size(36.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Edit,
                                                contentDescription = "Editar gasto",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        IconButton(
                                            onClick = { onDeleteExpenseClick(expense) },
                                            modifier = Modifier.size(36.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = "Eliminar gasto",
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
            onClick = onAddExpenseClick,
            containerColor = EmeraldPulse,
            contentColor = ObsidianBackground,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
                .testTag("gastos_add_fab"),
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "Agregar gasto")
        }
    }
}

@Composable
private fun CurrencySummaryCard(
    label: String,
    amountText: String,
    secondaryText: String?,
    accent: androidx.compose.ui.graphics.Color,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.border(
            1.dp,
            if (highlighted) accent.copy(alpha = 0.6f) else HairlineBorder,
            RoundedCornerShape(18.dp),
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = accent,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = amountText,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!secondaryText.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = secondaryText,
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldPulse,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
