package uk.tozzo.app.feature.reports

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uk.tozzo.app.core.data.Choice
import uk.tozzo.app.core.data.ReportRepository
import uk.tozzo.app.core.network.CreateExportRequest
import uk.tozzo.app.core.network.ReportApi
import uk.tozzo.app.core.network.toApiProblem
import uk.tozzo.app.core.session.DeviceBinding
import uk.tozzo.app.core.sync.Connectivity
import uk.tozzo.app.domain.DbTime
import uk.tozzo.app.domain.ProductReport
import uk.tozzo.app.domain.ReportSale
import uk.tozzo.app.domain.Role
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject

private const val LAST_SECOND = 59
private const val LAST_MILLI_NANOS = 999_000_000
private const val SECONDS_PER_MINUTE = 60
private const val POLL_MILLIS = 2_000L
private const val POLL_TRIES = 60

data class ReportFilter(
    val start: LocalDate,
    val startTime: LocalTime,
    val end: LocalDate,
    val endTime: LocalTime,
    val typeId: String? = null,
) {
    fun from(zone: ZoneId): Instant = LocalDateTime.of(start, startTime).atZone(zone).toInstant()

    /** The end minute is inclusive. */
    fun to(zone: ZoneId): Instant =
        LocalDateTime
            .of(end, endTime.withSecond(LAST_SECOND).withNano(LAST_MILLI_NANOS))
            .atZone(zone)
            .toInstant()
}

/** The period of the hourly tab and which of its days is on screen. */
data class DayRange(
    val start: LocalDate,
    val end: LocalDate,
    val index: Long = 0,
) {
    val last: Long get() = ChronoUnit.DAYS.between(start, end).coerceAtLeast(0)
    val day: LocalDate get() = start.plusDays(index.coerceIn(0, last))
}

enum class ExportError { OFFLINE, PLAN, QUOTA, UNAVAILABLE, START, GENERATION, TIMEOUT }

data class ExportState(
    val running: Boolean = false,
    val error: ExportError? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooGenericExceptionCaught")
@HiltViewModel
class ReportsViewModel
    @Inject
    constructor(
        private val repository: ReportRepository,
        private val api: ReportApi,
        binding: DeviceBinding,
        connectivity: Connectivity,
        clock: Clock,
    ) : ViewModel() {
        val zone: ZoneId = ZoneId.systemDefault()
        private val today = LocalDate.now(clock.withZone(zone))

        /** The FREE plan gives the reports to the OWNER only (PaidPlanForNonOwner of the API). */
        val blocked = binding.current.value.let { it != null && it.role != Role.OWNER && it.plan == "FREE" }
        val online: StateFlow<Boolean> = connectivity.online

        private val filterState =
            MutableStateFlow(ReportFilter(today, LocalTime.MIDNIGHT, today, LocalTime.of(23, LAST_SECOND)))
        private val rangeState = MutableStateFlow(DayRange(today, today))
        private val exportState = MutableStateFlow(ExportState())
        private val downloads = Channel<String>(Channel.BUFFERED)

        val filter: StateFlow<ReportFilter> = filterState.asStateFlow()
        val range: StateFlow<DayRange> = rangeState.asStateFlow()
        val export: StateFlow<ExportState> = exportState.asStateFlow()

        /** The URL of a finished export, to open once. */
        val download: Flow<String> = downloads.receiveAsFlow()

        val types: StateFlow<List<Choice>> = repository.types().state(emptyList())

        /** Null until the first read. */
        val report: StateFlow<ProductReport?> =
            filterState
                .flatMapLatest { repository.products(it.from(zone), it.to(zone), it.typeId) }
                .state(null)

        val daySales: StateFlow<List<ReportSale>?> =
            rangeState
                .flatMapLatest {
                    repository.sales(
                        it.day.atStartOfDay(zone).toInstant(),
                        it.day
                            .plusDays(1)
                            .atStartOfDay(zone)
                            .toInstant(),
                    )
                }.state(null)

        private fun <T> Flow<T>.state(initial: T) = stateIn(viewModelScope, SharingStarted.Eagerly, initial)

        fun setFilter(change: (ReportFilter) -> ReportFilter) = filterState.update(change)

        fun setRange(change: (DayRange) -> DayRange) = rangeState.update(change)

        /** Asks the API for the file of the filter ([format] is xlsx or pdf) and hands its URL to the screen. */
        fun export(
            format: String,
            locale: String,
        ) {
            if (exportState.value.running) return
            if (!online.value) {
                exportState.value = ExportState(error = ExportError.OFFLINE)
                return
            }
            exportState.value = ExportState(running = true)
            val wanted = filterState.value
            viewModelScope.launch {
                val error =
                    try {
                        run(wanted, format, locale)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        errorOf(e)
                    }
                exportState.value = ExportState(error = error)
            }
        }

        @Suppress("ReturnCount")
        private suspend fun run(
            wanted: ReportFilter,
            format: String,
            locale: String,
        ): ExportError? {
            val from = wanted.from(zone)
            var export =
                api.createExport(
                    CreateExportRequest(
                        format = format,
                        from = DbTime.toRfc3339(DbTime.format(from))!!,
                        to = DbTime.toRfc3339(DbTime.format(wanted.to(zone)))!!,
                        productTypeId = wanted.typeId,
                        locale = locale,
                        tzOffsetMinutes = zone.rules.getOffset(from).totalSeconds / SECONDS_PER_MINUTE,
                    ),
                )
            repeat(POLL_TRIES) {
                if (export.status == "failed") return ExportError.GENERATION
                val url = export.downloadUrl
                if (export.status == "done" && url != null) {
                    downloads.send(url)
                    return null
                }
                delay(POLL_MILLIS)
                export = api.export(export.id)
            }
            return ExportError.TIMEOUT
        }

        private fun errorOf(e: Exception): ExportError {
            val problem = e.toApiProblem()
            return when {
                problem?.code == "PLAN_UPGRADE_REQUIRED" -> ExportError.PLAN
                problem?.code == "REPORT_QUOTA_EXCEEDED" -> ExportError.QUOTA
                problem?.code == "NOT_READY" -> ExportError.UNAVAILABLE
                problem == null && e is IOException -> ExportError.OFFLINE
                else -> ExportError.START
            }
        }
    }
