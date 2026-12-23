package uk.tozzo.app.feature.reports

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost
import com.patrykandpatrick.vico.compose.cartesian.axis.HorizontalAxis
import com.patrykandpatrick.vico.compose.cartesian.axis.VerticalAxis
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianChartModelProducer
import com.patrykandpatrick.vico.compose.cartesian.data.CartesianValueFormatter
import com.patrykandpatrick.vico.compose.cartesian.data.columnSeries
import com.patrykandpatrick.vico.compose.cartesian.data.lineSeries
import com.patrykandpatrick.vico.compose.cartesian.layer.ColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.LineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberColumnCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLine
import com.patrykandpatrick.vico.compose.cartesian.layer.rememberLineCartesianLayer
import com.patrykandpatrick.vico.compose.cartesian.rememberCartesianChart
import com.patrykandpatrick.vico.compose.common.Fill
import com.patrykandpatrick.vico.compose.common.ProvideVicoTheme
import com.patrykandpatrick.vico.compose.common.component.rememberLineComponent
import com.patrykandpatrick.vico.compose.m3.common.rememberM3VicoTheme
import com.patrykandpatrick.vico.compose.pie.PieChart
import com.patrykandpatrick.vico.compose.pie.PieChartHost
import com.patrykandpatrick.vico.compose.pie.data.PieChartModelProducer
import com.patrykandpatrick.vico.compose.pie.data.pieSeries
import com.patrykandpatrick.vico.compose.pie.rememberPieChart

/** The colours of the web's report charts. */
val ReportColors =
    listOf(
        Color(0xFF0088FE),
        Color(0xFF00C49F),
        Color(0xFFFFBB28),
        Color(0xFFFF8042),
        Color(0xFF8884D8),
        Color(0xFF82CA9D),
        Color(0xFFFFC658),
    )

private val RevenueColor = Color(0xFF8884D8)
private val CountColor = Color(0xFF82CA9D)

enum class ChartKind { REVENUE, COUNT, BOTH, PIE }

const val CHART_TAG = "report_chart"

/**
 * One chart of [revenue] (in currency units) and/or [counts], as [kind] says. The x axis shows [labels];
 * a pie is of the counts, coloured in the order of [ReportColors].
 */
@Composable
fun ReportChart(
    kind: ChartKind,
    labels: List<String>,
    revenue: List<Double>,
    counts: List<Long>,
) {
    ProvideVicoTheme(rememberM3VicoTheme()) {
        val modifier = Modifier.fillMaxWidth().testTag(CHART_TAG)
        // A new host per kind: each one has its own series.
        if (kind == ChartKind.PIE) {
            Pie(counts, modifier)
        } else {
            androidx.compose.runtime.key(kind) { Cartesian(kind, labels, revenue, counts, modifier) }
        }
    }
}

@Composable
private fun Cartesian(
    kind: ChartKind,
    labels: List<String>,
    revenue: List<Double>,
    counts: List<Long>,
    modifier: Modifier,
) {
    val producer = remember { CartesianChartModelProducer() }
    LaunchedEffect(revenue, counts) {
        producer.runTransaction {
            when (kind) {
                ChartKind.REVENUE -> {
                    columnSeries { series(revenue) }
                }

                ChartKind.COUNT -> {
                    columnSeries { series(counts) }
                }

                else -> {
                    lineSeries {
                        series(revenue)
                        series(counts)
                    }
                }
            }
        }
    }
    val layer =
        if (kind == ChartKind.BOTH) {
            rememberLineCartesianLayer(
                LineCartesianLayer.LineProvider.series(
                    LineCartesianLayer.rememberLine(LineCartesianLayer.LineFill.single(Fill(RevenueColor))),
                    LineCartesianLayer.rememberLine(LineCartesianLayer.LineFill.single(Fill(CountColor))),
                ),
            )
        } else {
            val color = if (kind == ChartKind.REVENUE) RevenueColor else CountColor
            rememberColumnCartesianLayer(
                ColumnCartesianLayer.ColumnProvider.series(
                    rememberLineComponent(fill = Fill(color), thickness = 16.dp),
                ),
            )
        }
    val bottom = CartesianValueFormatter { _, x, _ -> labels.getOrNull(x.toInt()) ?: x.toInt().toString() }
    CartesianChartHost(
        chart =
            rememberCartesianChart(
                layer,
                startAxis = VerticalAxis.rememberStart(),
                bottomAxis = HorizontalAxis.rememberBottom(valueFormatter = bottom),
            ),
        modelProducer = producer,
        modifier = modifier,
    )
}

@Composable
private fun Pie(
    counts: List<Long>,
    modifier: Modifier,
) {
    val producer = remember { PieChartModelProducer() }
    LaunchedEffect(counts) { producer.runTransaction { pieSeries { series(counts) } } }
    val slices = ReportColors.map { PieChart.Slice(fill = Fill(it)) }
    PieChartHost(
        chart = rememberPieChart(PieChart.SliceProvider.series(slices)),
        modelProducer = producer,
        modifier = modifier,
    )
}
