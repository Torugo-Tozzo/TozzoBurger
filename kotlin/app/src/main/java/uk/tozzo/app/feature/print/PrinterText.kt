package uk.tozzo.app.feature.print

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import uk.tozzo.app.R
import uk.tozzo.app.core.print.PrintResult
import uk.tozzo.app.core.print.PrinterError
import uk.tozzo.app.domain.ReceiptLabels

@StringRes
internal fun printerErrorRes(error: PrinterError): Int =
    when (error) {
        PrinterError.BLUETOOTH_OFF -> R.string.printer_bluetooth_off
        PrinterError.LOCATION_OFF -> R.string.printer_location_off
        PrinterError.PERMISSION -> R.string.printer_permission_denied
        PrinterError.SCAN -> R.string.printer_scan_failed
        PrinterError.CONNECTION -> R.string.printer_connection_failed
        PrinterError.NOT_WRITABLE -> R.string.printer_not_writable
        PrinterError.WRITE -> R.string.printer_print_failed
    }

@StringRes
internal fun printResultRes(result: PrintResult): Int =
    when (result) {
        PrintResult.Sent -> R.string.printer_sent
        PrintResult.NoPrinter -> R.string.printer_none
        PrintResult.LimitReached -> R.string.printer_limit_reached
        is PrintResult.Failed -> printerErrorRes(result.error)
    }

@Composable
internal fun receiptLabels() =
    ReceiptLabels(
        localeTag = stringResource(R.string.receipt_locale),
        saleInfoTitle = stringResource(R.string.receipt_sale_info),
        saleNumber = stringResource(R.string.receipt_sale_number),
        customer = stringResource(R.string.receipt_customer),
        date = stringResource(R.string.receipt_date),
        at = stringResource(R.string.receipt_at),
        itemsTitle = stringResource(R.string.receipt_items),
        unitPrice = stringResource(R.string.receipt_unit_price),
        finalAccount = stringResource(R.string.receipt_final_account),
        total = stringResource(R.string.receipt_total),
        notProvided = stringResource(R.string.receipt_not_provided),
        unknownProduct = stringResource(R.string.receipt_unknown_product),
    )
