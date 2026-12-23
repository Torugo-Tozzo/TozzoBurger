package uk.tozzo.app.feature.employees

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import uk.tozzo.app.R
import uk.tozzo.app.core.data.StaffCalendar
import uk.tozzo.app.core.data.foldForSearch
import uk.tozzo.app.core.network.AdminApi
import uk.tozzo.app.core.network.CreateMemberRequest
import uk.tozzo.app.core.network.Member
import uk.tozzo.app.core.network.UpdateMemberRequest
import uk.tozzo.app.core.session.DeviceBinding
import uk.tozzo.app.core.sync.Connectivity
import uk.tozzo.app.domain.Role
import uk.tozzo.app.domain.canManage
import uk.tozzo.app.domain.editableRoles
import uk.tozzo.app.ui.adminMessage
import javax.inject.Inject

/** [id] null is a new member. The password is kept here only, never in saved state. */
data class MemberForm(
    val id: String? = null,
    val name: String = "",
    val email: String = "",
    val password: String = "",
    val role: Role = Role.EMPLOYEE,
    val roles: List<Role> = emptyList(),
) {
    // A new member needs every field; an edit keeps the password when blank.
    val complete: Boolean
        get() = name.isNotBlank() && email.isNotBlank() && (id != null || password.isNotBlank())
}

data class EmployeesUiState(
    /** Null until the first read. Without [fromServer] there is no email and nothing can be changed. */
    val members: List<Member>? = null,
    val fromServer: Boolean = false,
    val online: Boolean = false,
)

@Suppress("TooGenericExceptionCaught", "TooManyFunctions")
@HiltViewModel
class EmployeesViewModel
    @Inject
    constructor(
        private val api: AdminApi,
        staff: StaffCalendar,
        binding: DeviceBinding,
        connectivity: Connectivity,
    ) : ViewModel() {
        private val actor = binding.current.value?.role
        val canAdd = actor == Role.OWNER || actor == Role.MANAGER

        /** The FREE plan gives the module to the OWNER only. */
        val blocked = binding.current.value.let { it != null && it.role != Role.OWNER && it.plan == "FREE" }

        private val fetched = MutableStateFlow<List<Member>?>(null)
        private val searchState = MutableStateFlow("")
        private val formState = MutableStateFlow<MemberForm?>(null)
        private val errorState = MutableStateFlow<Int?>(null)
        private val busyState = MutableStateFlow(false)

        val search: StateFlow<String> = searchState.asStateFlow()
        val form: StateFlow<MemberForm?> = formState.asStateFlow()

        /** The message of the last failed call. */
        val error: StateFlow<Int?> = errorState.asStateFlow()
        val busy: StateFlow<Boolean> = busyState.asStateFlow()

        val state: StateFlow<EmployeesUiState> =
            combine(fetched, staff.employees(), searchState, connectivity.online) { server, local, text, online ->
                // The synced users have no email; their role is not read here (the list is only names then).
                val all = server ?: local.map { Member(it.id, it.name, role = "") }
                val needle = foldForSearch(text)
                EmployeesUiState(
                    members = all.filter { needle.isEmpty() || foldForSearch(it.name).contains(needle) },
                    fromServer = server != null,
                    online = online,
                )
            }.stateIn(viewModelScope, SharingStarted.Eagerly, EmployeesUiState())

        init {
            viewModelScope.launch {
                connectivity.online.collect { if (it && !blocked) load() }
            }
        }

        fun setSearch(text: String) {
            searchState.value = text
        }

        fun manageable(member: Member) = canManage(actor, Role.parse(member.role))

        fun openNew() {
            errorState.value = null
            val roles = editableRoles(actor, Role.EMPLOYEE)
            formState.value = MemberForm(roles = roles)
        }

        fun openEdit(member: Member) {
            val role = Role.parse(member.role) ?: return
            if (!manageable(member)) return
            errorState.value = null
            formState.value =
                MemberForm(member.id, member.name, member.email, role = role, roles = editableRoles(actor, role))
        }

        fun edit(change: (MemberForm) -> MemberForm) = formState.update { it?.let(change) }

        fun close() {
            formState.value = null
            errorState.value = null
        }

        fun save() {
            val form = formState.value?.takeIf { it.complete } ?: return
            val fallback = if (form.id == null) R.string.emp_create_failed else R.string.emp_update_failed
            write(fallback) {
                if (form.id == null) {
                    val body = CreateMemberRequest(form.name.trim(), form.email.trim(), form.password, form.role.name)
                    api.createUser(body)
                } else {
                    api.updateUser(
                        form.id,
                        UpdateMemberRequest(
                            form.name.trim(),
                            form.email.trim(),
                            form.role.name,
                            form.password.takeIf { it.isNotBlank() },
                        ),
                    )
                }
                formState.value = null
            }
        }

        fun delete(member: Member) {
            if (manageable(member)) write(R.string.emp_delete_failed) { api.deleteUser(member.id) }
        }

        // One write at a time: a second tap would send it twice.
        private fun write(
            fallback: Int,
            action: suspend () -> Unit,
        ) {
            if (!busyState.compareAndSet(expect = false, update = true)) return
            errorState.value = null
            viewModelScope.launch {
                try {
                    action()
                    load()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errorState.value = e.adminMessage(fallback)
                } finally {
                    busyState.value = false
                }
            }
        }

        private suspend fun load() {
            try {
                val all = mutableListOf<Member>()
                var cursor: String? = null
                do {
                    val page = api.users(cursor)
                    all += page.items
                    cursor = page.nextCursor
                } while (cursor != null)
                fetched.value = all
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorState.value = e.adminMessage(R.string.emp_load_failed)
            }
        }
    }
