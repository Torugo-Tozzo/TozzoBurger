package uk.tozzo.app.domain

import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The paper widths and their characters per line (font A, 203 dpi), from the React Native app. An approximation:
 * only a real printer confirms each one, and fixing it means changing its number here.
 */
enum class PrinterWidth(
    val label: String,
    val columns: Int,
) {
    MM_44("44mm", columns = 24),
    MM_58("58mm", columns = 32),
    MM_76("76mm", columns = 42),
    MM_80("80mm", columns = 48),
    MM_110("110mm", columns = 64),
    ;

    companion object {
        val DEFAULT = MM_80

        fun fromLabel(label: String?): PrinterWidth = entries.firstOrNull { it.label == label } ?: DEFAULT
    }
}

data class ReceiptLine(
    val name: String,
    val quantity: Int,
    val unitPriceCents: Long,
)

data class Receipt(
    val saleId: String,
    val customerName: String?,
    val soldAt: Instant?,
    val lines: List<ReceiptLine>,
    val totalCents: Long,
)

/** The translated words of the receipt; [localeTag] writes its money and dates in the same language. */
data class ReceiptLabels(
    val localeTag: String,
    val saleInfoTitle: String,
    val saleNumber: String,
    val customer: String,
    val date: String,
    val at: String,
    val itemsTitle: String,
    val unitPrice: String,
    val finalAccount: String,
    val total: String,
    val notProvided: String,
    val unknownProduct: String,
)

/**
 * The ESC/POS receipt of a sale: the layout of the React Native app (`formatarVendaImpressao.ts`), which generated
 * the receipts in `src/test/resources/receipts`, without the accents that some printers cannot print.
 */
object ReceiptFormatter {
    private const val ESC = "\u001b"
    private const val INDENT = "      "
    private const val DOUBLE_SIZE = "$ESC!0"
    private const val NORMAL_SIZE = "$ESC!\u0000"
    private const val EMPHASIS = "${ESC}E\u0001"
    private const val BOLD_ON = "${ESC}E1"
    private const val BOLD_OFF = "${ESC}E0"
    private const val INFO_RULE = "-------------"
    private const val RULE = "----------------"
    private const val MAX_NAME = 30
    private const val CUT_NAME = 27

    // What "( ", " x ) " and the quantity take of a line.
    private const val LINE_OVERHEAD = 8
    private const val SPANISH_GROUPING_CENTS = 1_000_000L
    private val OTHER_SCRIPTS = setOf("hi", "zh")
    private const val FEED = "\n\n\n\n\n\n"

    fun format(
        receipt: Receipt,
        labels: ReceiptLabels,
        width: PrinterWidth,
        zone: ZoneId,
    ): String {
        val locale = Locale.forLanguageTag(labels.localeTag)
        // Hindi and Chinese have no ASCII form.
        val keepScript = locale.language in OTHER_SCRIPTS
        // The names before the layout, which counts their characters; the rest keeps its length.
        val lines = receipt.lines.map { it.copy(name = PrinterText.plain(it.name, keepScript)) }
        return PrinterText.plain(layout(receipt.copy(lines = lines), labels, width, zone, locale), keepScript)
    }

    private fun layout(
        receipt: Receipt,
        labels: ReceiptLabels,
        width: PrinterWidth,
        zone: ZoneId,
        locale: Locale,
    ): String {
        val customer = receipt.customerName?.trim()?.takeIf { it.isNotEmpty() } ?: labels.notProvided
        return buildString {
            append("\n$INDENT$DOUBLE_SIZE${EMPHASIS}TOZZO BURGER$EMPHASIS$NORMAL_SIZE\n")
            append("$INDENT\n$INFO_RULE ${labels.saleInfoTitle} $INFO_RULE\n\n")
            append("$INDENT${labels.saleNumber}: #${receipt.saleId}\n")
            append("$INDENT${labels.customer}: $customer\n")
            append("$INDENT${labels.date}: ${dateText(receipt.soldAt, labels, locale, zone)}\n")
            append("$INDENT\n$RULE ${labels.itemsTitle} $RULE\n\n")
            receipt.lines.forEach { appendLine(it, labels, locale, width.columns) }
            append("\n$RULE ${labels.finalAccount} $RULE\n")
            append("\n$DOUBLE_SIZE$EMPHASIS${labels.total}: ${money(receipt.totalCents, locale)}")
            append("$EMPHASIS$NORMAL_SIZE$FEED")
        }
    }

    private fun StringBuilder.appendLine(
        line: ReceiptLine,
        labels: ReceiptLabels,
        locale: Locale,
        columns: Int,
    ) {
        val name = if (line.name.length > MAX_NAME) line.name.take(CUT_NAME) + "..." else line.name
        val quantity = NumberFormat.getIntegerInstance(locale).format(line.quantity)
        val total = money(line.unitPriceCents * line.quantity, locale)
        val dots = ".".repeat((columns - (name.length + total.length + LINE_OVERHEAD)).coerceAtLeast(0))
        append("$BOLD_ON( $quantity x ) $name$dots$total$BOLD_OFF\n")
        if (line.quantity > 1) {
            append("    $BOLD_ON${labels.unitPrice}: ${money(line.unitPriceCents, locale)}$BOLD_OFF\n")
        }
        append("\n")
    }

    /** Spanish separates the thousands only from 10.000 on (CLDR); `Intl` did it and `java.text` does not. */
    private fun money(
        cents: Long,
        locale: Locale,
    ): String = Money.format(cents, locale, grouping = locale.language != "es" || cents >= SPANISH_GROUPING_CENTS)

    private fun dateText(
        soldAt: Instant?,
        labels: ReceiptLabels,
        locale: Locale,
        zone: ZoneId,
    ): String {
        if (soldAt == null) return labels.notProvided
        val (date, time) = patterns(locale.language)
        val local = soldAt.atZone(zone)
        val day = DateTimeFormatter.ofPattern(date, locale).format(local)
        return "$day ${labels.at} ${DateTimeFormatter.ofPattern(time, locale).format(local)}"
    }

    /** The date and time `Intl.DateTimeFormat` wrote in the old app, for each language of the app. */
    private fun patterns(language: String): Pair<String, String> =
        when (language) {
            "pt", "fr" -> "dd/MM/yyyy" to "HH:mm:ss"
            "es" -> "d/M/yyyy" to "HH:mm:ss"
            "zh" -> "yyyy/M/d" to "HH:mm:ss"
            "hi" -> "d/M/yyyy" to "hh:mm:ss a"
            else -> "M/d/yyyy" to "hh:mm:ss a"
        }
}
