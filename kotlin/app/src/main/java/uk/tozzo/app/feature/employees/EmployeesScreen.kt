package uk.tozzo.app.feature.employees

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.tozzo.app.R
import uk.tozzo.app.core.network.Member
import uk.tozzo.app.domain.Role
import uk.tozzo.app.feature.products.FormColumn
import uk.tozzo.app.ui.components.ButtonVariant
import uk.tozzo.app.ui.components.ConfirmDialog
import uk.tozzo.app.ui.components.TozzoButton
import uk.tozzo.app.ui.components.TozzoCard
import uk.tozzo.app.ui.components.TozzoTextField
import uk.tozzo.app.ui.components.openWebPath

private fun roleLabel(role: Role) =
    when (role) {
        Role.OWNER -> R.string.emp_owner
        Role.MANAGER -> R.string.emp_manager
        Role.EMPLOYEE -> R.string.emp_employee
        Role.COOK -> R.string.emp_cook
        Role.DRIVER -> R.string.emp_driver
        Role.CUSTOMER -> R.string.emp_customer
    }

@Composable
fun EmployeesRoute(viewModel: EmployeesViewModel = hiltViewModel()) {
    val context = LocalContext.current
    if (viewModel.blocked) {
        Column(Modifier.fillMaxSize().padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.rep_plan_required))
            TozzoButton(stringResource(R.string.notice_open_web), { context.openWebPath("/plan") })
        }
        return
    }
    val form by viewModel.form.collectAsStateWithLifecycle()
    val current = form
    if (current == null) MemberList(viewModel) else MemberScreen(current, viewModel)
}

@Composable
private fun Error(viewModel: EmployeesViewModel) {
    val error by viewModel.error.collectAsStateWithLifecycle()
    error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun MemberList(viewModel: EmployeesViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    var deleting by remember { mutableStateOf<Member?>(null) }
    val editable = state.online && state.fromServer && !busy
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
        TozzoTextField(search, viewModel::setSearch, stringResource(R.string.emp_search))
        if (!state.online) Text(stringResource(R.string.admin_offline))
        Error(viewModel)
        val members = state.members ?: return@Column
        if (members.isEmpty()) Text(stringResource(R.string.emp_empty))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(members, key = { it.id }) { member ->
                TozzoCard(Modifier.fillMaxWidth()) {
                    Text(member.name, style = MaterialTheme.typography.titleMedium)
                    Role.parse(member.role)?.let { Text(stringResource(roleLabel(it))) }
                    if (member.email.isNotEmpty()) Text(member.email, style = MaterialTheme.typography.bodySmall)
                    if (viewModel.manageable(member)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TozzoButton(
                                stringResource(R.string.cal_edit_action),
                                { viewModel.openEdit(member) },
                                variant = ButtonVariant.Outline,
                                enabled = editable,
                            )
                            TozzoButton(
                                stringResource(R.string.common_delete),
                                { deleting = member },
                                variant = ButtonVariant.Destructive,
                                enabled = editable,
                            )
                        }
                    }
                }
            }
        }
        if (viewModel.canAdd) {
            TozzoButton(
                stringResource(R.string.emp_add),
                viewModel::openNew,
                Modifier.fillMaxWidth(),
                enabled = editable,
            )
        }
    }
    deleting?.let { member ->
        ConfirmDialog(
            title = member.name,
            message = stringResource(R.string.emp_delete_confirm),
            confirmText = stringResource(R.string.common_delete),
            onConfirm = {
                deleting = null
                viewModel.delete(member)
            },
            onDismiss = { deleting = null },
            destructive = true,
        )
    }
}

@Suppress("LongMethod")
@Composable
private fun MemberScreen(
    form: MemberForm,
    viewModel: EmployeesViewModel,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf(false) }
    FormColumn {
        Text(
            stringResource(if (form.id == null) R.string.emp_add_title else R.string.emp_edit_title),
            style = MaterialTheme.typography.titleLarge,
        )
        TozzoTextField(form.name, { v -> viewModel.edit { it.copy(name = v) } }, stringResource(R.string.emp_name))
        OutlinedTextField(
            form.email,
            { v -> viewModel.edit { it.copy(email = v) } },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.emp_email)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            singleLine = true,
        )
        TozzoButton(
            "${stringResource(R.string.emp_role)}: ${stringResource(roleLabel(form.role))}",
            { picking = true },
            Modifier.fillMaxWidth(),
            variant = ButtonVariant.Outline,
        )
        DropdownMenu(picking, { picking = false }) {
            form.roles.forEach { role ->
                DropdownMenuItem(
                    text = { Text(stringResource(roleLabel(role))) },
                    onClick = {
                        picking = false
                        viewModel.edit { it.copy(role = role) }
                    },
                )
            }
        }
        OutlinedTextField(
            form.password,
            { v -> viewModel.edit { it.copy(password = v) } },
            Modifier.fillMaxWidth(),
            label = {
                Text(stringResource(if (form.id == null) R.string.emp_password else R.string.emp_new_password))
            },
            supportingText = { if (form.id != null) Text(stringResource(R.string.emp_leave_blank)) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
        )
        Error(viewModel)
        TozzoButton(
            stringResource(R.string.common_save),
            viewModel::save,
            Modifier.fillMaxWidth(),
            enabled = form.complete && state.online && !busy,
        )
        TozzoButton(
            stringResource(R.string.common_cancel),
            viewModel::close,
            Modifier.fillMaxWidth(),
            variant = ButtonVariant.Ghost,
        )
    }
}
