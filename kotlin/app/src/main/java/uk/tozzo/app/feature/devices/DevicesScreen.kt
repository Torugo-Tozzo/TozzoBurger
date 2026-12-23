package uk.tozzo.app.feature.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import uk.tozzo.app.R
import uk.tozzo.app.core.network.ListedDevice
import uk.tozzo.app.domain.DbTime
import uk.tozzo.app.ui.components.ButtonVariant
import uk.tozzo.app.ui.components.ConfirmDialog
import uk.tozzo.app.ui.components.TozzoButton
import uk.tozzo.app.ui.components.TozzoCard
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The model the Android app sends, else the platform of the older apps. */
fun deviceName(info: JsonElement?): String? {
    val fields = info as? JsonObject ?: return null
    return listOf("model", "platform").firstNotNullOfOrNull { (fields[it] as? JsonPrimitive)?.content }
}

private fun seen(value: String?): String? =
    DbTime.parse(value)?.let {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).format(it.atZone(ZoneId.systemDefault()))
    }

@Composable
fun DevicesRoute(viewModel: DevicesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val online by viewModel.online.collectAsStateWithLifecycle()
    var removing by remember { mutableStateOf<ListedDevice?>(null) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        if (!online) Text(stringResource(R.string.admin_offline))
        state.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        val devices = state.devices ?: return@Column
        if (devices.isEmpty()) Text(stringResource(R.string.dev_empty))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(devices, key = { it.id }) { device ->
                val own = device.id == state.thisDevice
                TozzoCard(Modifier.fillMaxWidth()) {
                    Text(
                        deviceName(device.info) ?: stringResource(R.string.dev_unknown),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(device.lastUserName ?: stringResource(R.string.dev_unknown))
                    Text(
                        "${stringResource(R.string.dev_last_seen)}: " +
                            (seen(device.lastSeen) ?: stringResource(R.string.dev_never)),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (own) {
                        Text(stringResource(R.string.dev_this), style = MaterialTheme.typography.labelMedium)
                    } else if (viewModel.canRemove) {
                        TozzoButton(
                            stringResource(R.string.dev_remove),
                            { removing = device },
                            variant = ButtonVariant.Destructive,
                            enabled = online && !state.busy,
                        )
                    }
                }
            }
        }
    }
    removing?.let { device ->
        ConfirmDialog(
            title = deviceName(device.info) ?: stringResource(R.string.dev_unknown),
            message = stringResource(R.string.dev_remove_confirm),
            confirmText = stringResource(R.string.dev_remove),
            onConfirm = {
                removing = null
                viewModel.remove(device.id)
            },
            onDismiss = { removing = null },
            destructive = true,
        )
    }
}
