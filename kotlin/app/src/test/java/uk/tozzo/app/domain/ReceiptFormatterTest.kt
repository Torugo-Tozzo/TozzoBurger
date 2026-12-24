package uk.tozzo.app.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource
import java.io.File
import java.time.Instant
import java.time.ZoneId

/**
 * Compares with the receipts of the React Native app: `src/test/resources/receipts` was written by running its
 * `hooks/formatarVendaImpressao.ts` with these same sales. Control characters, U+00A0 and U+202F are escaped there.
 * The one difference is that this app prints no accents, so the comparison takes them out of the old receipt.
 */
class ReceiptFormatterTest {
    private val zone = ZoneId.of("America/Sao_Paulo")

    private val sale =
        Receipt(
            saleId = "5f0c2a9e-3b1d-4c55-9a52-0d7f6f1b2c3d",
            customerName = "  João da Mesa 7 ",
            soldAt = Instant.parse("2026-08-26T17:04:09Z"),
            lines =
                listOf(
                    ReceiptLine("X-Burger", 1, 3250),
                    ReceiptLine("Coca-Cola 350ml", 3, 630),
                    ReceiptLine("Combo família com batata grande e refrigerante", 2, 61_800),
                ),
            totalCents = 128_740,
        )

    @ParameterizedTest
    @ValueSource(strings = ["pt-BR", "en", "es", "fr", "hi", "zh"])
    fun `every language prints the receipt of the old app`(tag: String) {
        assertReceipt("$tag-80mm", ReceiptFormatter.format(sale, labels(tag), PrinterWidth.MM_80, zone))
    }

    @ParameterizedTest
    @EnumSource(PrinterWidth::class)
    fun `every paper width prints the receipt of the old app`(width: PrinterWidth) {
        assertReceipt("pt-BR-${width.label}", ReceiptFormatter.format(sale, labels("pt-BR"), width, zone))
    }

    @Test
    fun `a blank customer, midnight and the 30-character name limit`() {
        val other =
            sale.copy(
                customerName = "   ",
                soldAt = Instant.parse("2026-01-05T03:00:00Z"),
                lines = listOf(ReceiptLine("A".repeat(30), 1, 500), ReceiptLine("B".repeat(31), 1, 500)),
                totalCents = 1000,
            )
        assertReceipt("pt-BR-no-customer", ReceiptFormatter.format(other, labels("pt-BR"), PrinterWidth.MM_80, zone))
    }

    @Test
    fun `a sale without a readable date still prints`() {
        val text = ReceiptFormatter.format(sale.copy(soldAt = null), labels("pt-BR"), PrinterWidth.MM_80, zone)
        assertTrue("Data: Nao informado\n" in text)
    }

    @Test
    fun `an unknown stored width falls back to 80mm`() {
        assertEquals(PrinterWidth.MM_80, PrinterWidth.fromLabel("57mm"))
        assertEquals(PrinterWidth.MM_80, PrinterWidth.fromLabel(null))
        assertEquals(PrinterWidth.MM_58, PrinterWidth.fromLabel("58mm"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["pt-BR", "en", "es", "fr"])
    fun `only ASCII reaches the printer`(tag: String) {
        val text = ReceiptFormatter.format(sale, labels(tag), PrinterWidth.MM_80, zone)
        assertTrue(text.all { it.code < 0x80 })
        assertTrue("Joao da Mesa 7\n" in text)
    }

    @Test
    fun `a name that changes length keeps the line at the paper width`() {
        val line = ReceiptLine("Pão 🍔 ½", 1, 3250)
        val text = ReceiptFormatter.format(sale.copy(lines = listOf(line)), labels("pt-BR"), PrinterWidth.MM_58, zone)
        assertTrue("( 1 x ) Pao  1/2........R$ 32,50" in text)
    }

    private fun assertReceipt(
        name: String,
        actual: String,
    ) {
        val old = File("src/test/resources/receipts/$name.txt").readText().replace(Regex("""\\u(00a0|202f)"""), " ")
        val keepScript = name.startsWith("hi") || name.startsWith("zh")
        assertEquals(PrinterText.plain(old, keepScript), escape(actual))
    }

    private fun escape(text: String): String =
        buildString {
            text.forEach {
                if (it != '\n' && (it < ' ' || it in "\u00a0\u202f")) {
                    append("\\u%04x".format(it.code))
                } else {
                    append(it)
                }
            }
        }

    /** The app's own strings, so a changed translation shows up here too. */
    private fun labels(tag: String): ReceiptLabels {
        val folder =
            when (tag) {
                "en" -> "values"
                "pt-BR" -> "values-pt-rBR"
                else -> "values-$tag"
            }
        val xml = File("src/main/res/$folder/strings.xml").readText()

        fun string(name: String) =
            checkNotNull(Regex("""<string name="$name">(.*?)</string>""").find(xml)) { "no $name in $folder" }
                .groupValues[1]
        return ReceiptLabels(
            localeTag = string("receipt_locale"),
            saleInfoTitle = string("receipt_sale_info"),
            saleNumber = string("receipt_sale_number"),
            customer = string("receipt_customer"),
            date = string("receipt_date"),
            at = string("receipt_at"),
            itemsTitle = string("receipt_items"),
            unitPrice = string("receipt_unit_price"),
            finalAccount = string("receipt_final_account"),
            total = string("receipt_total"),
            notProvided = string("receipt_not_provided"),
            unknownProduct = string("receipt_unknown_product"),
        )
    }
}
