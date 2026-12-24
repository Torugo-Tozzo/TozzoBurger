package uk.tozzo.app.feature.print

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import uk.tozzo.app.R
import uk.tozzo.app.ui.components.ConfirmDialog

/** Up to Android 11 the install grants Bluetooth, and only a scan asks for the location. */
private fun permissions(scans: Boolean): List<String> =
    when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        scans -> listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        else -> emptyList()
    }

/**
 * Returns a function that runs an action once the Bluetooth permission is granted: at once when it already is,
 * otherwise after explaining and asking. [scans] tells whether the action looks for devices.
 */
@Composable
internal fun rememberBluetoothPermission(
    scans: Boolean,
    onDenied: () -> Unit,
): (action: () -> Unit) -> Unit {
    val context = LocalContext.current
    val wanted = remember(scans) { permissions(scans) }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    var explaining by remember { mutableStateOf(false) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
            val action = pending
            pending = null
            if (wanted.all { granted[it] == true }) action?.invoke() else onDenied()
        }
    if (explaining) {
        val nearby = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        ConfirmDialog(
            title = stringResource(R.string.printer_permission_title),
            message =
                stringResource(
                    if (nearby) R.string.printer_permission_message else R.string.printer_permission_location,
                ),
            confirmText = stringResource(R.string.printer_continue),
            onConfirm = {
                explaining = false
                launcher.launch(wanted.toTypedArray())
            },
            onDismiss = {
                explaining = false
                pending = null
            },
        )
    }
    return { action ->
        val granted =
            wanted.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
        if (granted) {
            action()
        } else {
            pending = action
            explaining = true
        }
    }
}
