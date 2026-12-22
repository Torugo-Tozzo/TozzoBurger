package uk.tozzo.app.feature.services

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.tozzo.app.R
import uk.tozzo.app.core.data.Service
import uk.tozzo.app.feature.products.FormColumn
import uk.tozzo.app.feature.products.cleanPrice
import uk.tozzo.app.feature.products.rememberCentsTransformation
import uk.tozzo.app.ui.components.ButtonVariant
import uk.tozzo.app.ui.components.ConfirmDialog
import uk.tozzo.app.ui.components.EmptyState
import uk.tozzo.app.ui.components.LoadingState
import uk.tozzo.app.ui.components.MoneyText
import uk.tozzo.app.ui.components.TozzoButton
import uk.tozzo.app.ui.components.TozzoCard
import uk.tozzo.app.ui.components.TozzoTextField

private const val MAX_NAME = 200
private const val MAX_DESCRIPTION = 5000

/** The service catalog: the list, or the full-screen form of the service being edited. */
@Composable
fun ServicesRoute(viewModel: ServicesViewModel = hiltViewModel()) {
    val search by viewModel.search.collectAsStateWithLifecycle()
    val services by viewModel.services.collectAsStateWithLifecycle()
    val form by viewModel.form.collectAsStateWithLifecycle()
    val canEdit by viewModel.canEdit.collectAsStateWithLifecycle()
    val deleteFailed by viewModel.deleteFailed.collectAsStateWithLifecycle()

    val editing = form
    if (editing != null) {
        BackHandler(onBack = viewModel::close)
        ServiceForm(editing, viewModel::edit, viewModel::save, viewModel::close)
        return
    }
    var pendingDelete by remember { mutableStateOf<String?>(null) }
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TozzoTextField(search, viewModel::setSearch, stringResource(R.string.services_search))
        if (canEdit) {
            TozzoButton(
                stringResource(R.string.services_new),
                { viewModel.open(null) },
                Modifier.fillMaxWidth(),
            )
        }
        if (deleteFailed) {
            Text(stringResource(R.string.products_save_failed), color = MaterialTheme.colorScheme.error)
        }
        val shown = services
        when {
            shown == null -> LoadingState()
            shown.isEmpty() -> EmptyState(stringResource(R.string.services_empty))
            else ->
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(shown, key = { it.id }) { service ->
                        ServiceRow(service, canEdit, { viewModel.open(service) }, { pendingDelete = service.id })
                    }
                }
        }
    }
    pendingDelete?.let { id ->
        ConfirmDialog(
            title = stringResource(R.string.common_delete),
            message = stringResource(R.string.services_delete_confirm),
            confirmText = stringResource(R.string.common_delete),
            onConfirm = {
                pendingDelete = null
                viewModel.delete(id)
            },
            onDismiss = { pendingDelete = null },
            destructive = true,
        )
    }
}

@Composable
private fun ServiceRow(
    service: Service,
    canEdit: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    TozzoCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(service.name, style = MaterialTheme.typography.titleMedium)
                service.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
            service.referencePriceCents?.let { MoneyText(it, style = MaterialTheme.typography.titleMedium) }
        }
        if (canEdit) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TozzoButton(stringResource(R.string.common_edit), onEdit, variant = ButtonVariant.Outline)
                TozzoButton(stringResource(R.string.common_delete), onDelete, variant = ButtonVariant.Outline)
            }
        }
    }
}

@Composable
private fun ServiceForm(
    state: ServiceFormState,
    onChange: ((ServiceFormState) -> ServiceFormState) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    FormColumn {
        Text(
            stringResource(if (state.id == null) R.string.services_add_title else R.string.services_edit_title),
            style = MaterialTheme.typography.titleLarge,
        )
        TozzoTextField(
            state.name,
            { typed -> onChange { it.copy(name = typed.take(MAX_NAME), nameError = false) } },
            stringResource(R.string.products_field_name),
            error = stringResource(R.string.products_required).takeIf { state.nameError },
        )
        TozzoTextField(
            state.description,
            { typed -> onChange { it.copy(description = typed.take(MAX_DESCRIPTION)) } },
            stringResource(R.string.products_field_description),
        )
        TozzoTextField(
            state.priceDigits,
            { typed -> onChange { it.copy(priceDigits = cleanPrice(typed, it.priceDigits)) } },
            stringResource(R.string.services_field_price),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            visualTransformation = rememberCentsTransformation(),
        )
        if (state.saveError) {
            Text(stringResource(R.string.products_save_failed), color = MaterialTheme.colorScheme.error)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TozzoButton(
                stringResource(R.string.common_cancel),
                onCancel,
                Modifier.weight(1f),
                variant = ButtonVariant.Outline,
            )
            TozzoButton(
                stringResource(if (state.saving) R.string.common_saving else R.string.common_save),
                onSave,
                Modifier.weight(1f),
                loading = state.saving,
            )
        }
    }
}
