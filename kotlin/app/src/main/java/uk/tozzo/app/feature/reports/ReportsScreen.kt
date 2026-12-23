@file:Suppress("TooManyFunctions")

package uk.tozzo.app.feature.reports

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.tozzo.app.R
import uk.tozzo.app.domain.Money
import uk.tozzo.app.domain.ProductReport
import uk.tozzo.app.domain.peakHour
import uk.tozzo.app.domain.salesByHour
import uk.tozzo.app.ui.components.ButtonVariant
import uk.tozzo.app.ui.components.DateButton
import uk.tozzo.app.ui.components.TimeButton
import uk.tozzo.app.ui.components.TozzoButton
import uk.tozzo.app.ui.components.TozzoCard
import uk.tozzo.app.ui.components.openUrl
import uk.tozzo.app.ui.components.openWebPath
import java.util.Locale

private const val CENTS_PER_UNIT = 100.0

@Composable
fun ReportsRoute(viewModel: ReportsViewModel = hiltViewModel()) {
    val context = LocalContext.current
    LaunchedEffect(viewModel) { viewModel.download.collect { context.openUrl(it) } }
    if (viewModel.blocked) {
        Column(Modifier.fillMaxSize().padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.rep_plan_required))
            TozzoButton(stringResource(R.string.notice_open_web), { context.openWebPath("/plan") })
        }
        return
    }
    var hourly by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), Arrangement.spacedBy(8.dp)) {
            listOf(false to R.string.rep_tab_products, true to R.string.rep_tab_hours).forEach { (value, label) ->
                TozzoButton(
                    stringResource(label),
                    { hourly = value },
                    Modifier.weight(1f),
                    variant = if (hourly == value) ButtonVariant.Primary else ButtonVariant.Outline,
                )
            }
        }
        if (hourly) Hours(viewModel) else Products(viewModel)
    }
}

@Composable
private fun locale(): Locale = LocalConfiguration.current.locales[0]

@Composable
private fun Products(viewModel: ReportsViewModel) {
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val report by viewModel.report.collectAsStateWithLifecycle()
    var kind by rememberSaveable { mutableStateOf(ChartKind.REVENUE) }
    val found = report
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DateButton(stringResource(R.string.rep_start_date), filter.start, Modifier.weight(1f)) { date ->
                    viewModel.setFilter { it.copy(start = date) }
                }
                TimeButton(filter.startTime) { time -> viewModel.setFilter { it.copy(startTime = time) } }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DateButton(stringResource(R.string.rep_end_date), filter.end, Modifier.weight(1f)) { date ->
                    viewModel.setFilter { it.copy(end = date) }
                }
                TimeButton(filter.endTime) { time -> viewModel.setFilter { it.copy(endTime = time) } }
            }
        }
        item { TypePicker(viewModel) }
        if (found == null) return@LazyColumn
        if (found.products.isEmpty()) {
            item { Text(stringResource(R.string.rep_empty), Modifier.padding(vertical = 24.dp)) }
            return@LazyColumn
        }
        item { Totals(found) }
        item { ChartPicker(kind) { kind = it } }
        item { ProductsChart(found, kind) }
        item { Export(viewModel) }
        item {
            Text(stringResource(R.string.rep_details), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.rep_records, found.products.size.toString()))
        }
        itemsIndexed(found.products) { index, line ->
            TozzoCard(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    Text("${index + 1}. ${line.name}", Modifier.weight(1f))
                    Text("${line.quantity}×")
                    Text(Money.format(line.cents, locale()))
                }
            }
        }
    }
}

@Composable
private fun TypePicker(viewModel: ReportsViewModel) {
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val types by viewModel.types.collectAsStateWithLifecycle()
    val all = stringResource(R.string.rep_all)
    val name = types.firstOrNull { it.id == filter.typeId }?.name ?: all
    Picker(
        "${stringResource(R.string.rep_type)}: $name",
        listOf(null to all) + types.map { it.id to it.name },
    ) { id -> viewModel.setFilter { it.copy(typeId = id) } }
}

@Composable
private fun <T> Picker(
    label: String,
    options: List<Pair<T, String>>,
    onPick: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        TozzoButton(label, { open = true }, Modifier.fillMaxWidth(), variant = ButtonVariant.Outline)
        DropdownMenu(open, { open = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        open = false
                        onPick(value)
                    },
                )
            }
        }
    }
}

@Composable
private fun Summary(
    label: Int,
    value: String,
) {
    TozzoCard(Modifier.fillMaxWidth()) {
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
        Text(value, style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
private fun Totals(report: ProductReport) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Summary(R.string.rep_total_revenue, Money.format(report.cents, locale()))
        Summary(R.string.rep_total_sales, report.salesCount.toString())
        Summary(R.string.rep_units, report.units.toString())
    }
}

private fun chartLabel(kind: ChartKind) =
    when (kind) {
        ChartKind.REVENUE -> R.string.rep_chart_revenue
        ChartKind.COUNT -> R.string.rep_chart_count
        ChartKind.BOTH -> R.string.rep_chart_both
        ChartKind.PIE -> R.string.rep_chart_pie
    }

@Composable
private fun ChartPicker(
    kind: ChartKind,
    onPick: (ChartKind) -> Unit,
) {
    val options = ChartKind.entries.map { it to stringResource(chartLabel(it)) }
    Picker("${stringResource(R.string.rep_chart)}: ${stringResource(chartLabel(kind))}", options, onPick)
}

/** The chart and its legend: the x axis and the slices are numbered in the order of the legend. */
@Composable
private fun ProductsChart(
    report: ProductReport,
    kind: ChartKind,
) {
    val others = stringResource(R.string.rep_others)
    val bars = remember(report, others) { report.chart(others) }
    TozzoCard(Modifier.fillMaxWidth()) {
        ReportChart(
            kind,
            labels = bars.indices.map { "${it + 1}" },
            revenue = remember(bars) { bars.map { it.cents / CENTS_PER_UNIT } },
            counts = remember(bars) { bars.map { it.quantity } },
        )
        bars.forEachIndexed { index, line ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (kind == ChartKind.PIE) {
                    Box(Modifier.size(12.dp).background(ReportColors[index % ReportColors.size]))
                }
                Text("${index + 1}. ${line.name}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun errorText(error: ExportError) =
    when (error) {
        ExportError.OFFLINE -> R.string.rep_export_offline
        ExportError.PLAN -> R.string.rep_plan_required
        ExportError.QUOTA -> R.string.rep_quota
        ExportError.UNAVAILABLE -> R.string.rep_export_unavailable
        ExportError.START -> R.string.rep_export_failed
        ExportError.GENERATION -> R.string.rep_export_generation_failed
        ExportError.TIMEOUT -> R.string.rep_export_timeout
    }

@Composable
private fun Export(viewModel: ReportsViewModel) {
    val state by viewModel.export.collectAsStateWithLifecycle()
    val online by viewModel.online.collectAsStateWithLifecycle()
    val tag = locale().toLanguageTag()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("xlsx" to R.string.rep_excel, "pdf" to R.string.rep_pdf).forEach { (format, label) ->
                TozzoButton(
                    stringResource(label),
                    { viewModel.export(format, tag) },
                    Modifier.weight(1f),
                    enabled = online && !state.running,
                )
            }
        }
        if (!online) Text(stringResource(R.string.rep_export_offline))
        if (state.running) Text(stringResource(R.string.rep_generating))
        state.error?.let { Text(stringResource(errorText(it)), color = MaterialTheme.colorScheme.error) }
    }
}

@Suppress("LongMethod")
@Composable
private fun Hours(viewModel: ReportsViewModel) {
    val range by viewModel.range.collectAsStateWithLifecycle()
    val sales by viewModel.daySales.collectAsStateWithLifecycle()
    val hours = remember(sales) { salesByHour(sales.orEmpty(), viewModel.zone) }
    val previous = stringResource(R.string.rep_previous)
    val next = stringResource(R.string.rep_next)
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            DateButton(stringResource(R.string.rep_start_date), range.start) { date ->
                viewModel.setRange { DayRange(date, maxOf(date, it.end)) }
            }
        }
        item {
            DateButton(stringResource(R.string.rep_end_date), range.end) { date ->
                viewModel.setRange { DayRange(minOf(date, it.start), date) }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                TozzoButton(
                    "‹ $previous",
                    { viewModel.setRange { it.copy(index = it.index - 1) } },
                    variant = ButtonVariant.Ghost,
                    enabled = range.index > 0,
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        uk.tozzo.app.ui.components
                            .shortDate(range.day),
                    )
                    Text(
                        stringResource(R.string.rep_day_of, "${range.index + 1}", "${range.last + 1}"),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                TozzoButton(
                    "$next ›",
                    { viewModel.setRange { it.copy(index = it.index + 1) } },
                    variant = ButtonVariant.Ghost,
                    enabled = range.index < range.last,
                )
            }
        }
        val found = sales ?: return@LazyColumn
        if (found.isEmpty()) {
            item { Text(stringResource(R.string.rep_empty_day), Modifier.padding(vertical = 24.dp)) }
            return@LazyColumn
        }
        item { Summary(R.string.rep_total_sales, found.size.toString()) }
        item { Summary(R.string.rep_day_revenue, Money.format(found.sumOf { it.cents }, locale())) }
        item { Summary(R.string.rep_peak, peakHour(hours)?.let { "%02d:00".format(it) }.orEmpty()) }
        item {
            val busy = hours.filter { it.count > 0 }
            // Only from the first to the last hour with a sale: 24 bars do not fit a phone.
            val shown = hours.subList(busy.first().hour, busy.last().hour + 1)
            TozzoCard(Modifier.fillMaxWidth()) {
                ReportChart(
                    ChartKind.COUNT,
                    labels = shown.map { "%02d".format(it.hour) },
                    revenue = emptyList(),
                    counts = shown.map { it.count.toLong() },
                )
                busy.forEach {
                    Text("%02d:00 · %d × · %s".format(it.hour, it.count, Money.format(it.cents, locale())))
                }
            }
        }
    }
}
