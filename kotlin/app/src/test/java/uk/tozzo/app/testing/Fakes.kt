package uk.tozzo.app.testing

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import uk.tozzo.app.core.network.AuthApi
import uk.tozzo.app.core.network.GoogleLoginRequest
import uk.tozzo.app.core.network.LoginRequest
import uk.tozzo.app.core.network.LogoutRequest
import uk.tozzo.app.core.network.Me
import uk.tozzo.app.core.network.RefreshRequest
import uk.tozzo.app.core.network.SessionBody
import uk.tozzo.app.core.session.Binding
import uk.tozzo.app.core.session.SecureStore
import uk.tozzo.app.core.session.SignOutService
import uk.tozzo.app.core.sync.Connectivity
import uk.tozzo.app.core.sync.LocalDatabase
import uk.tozzo.app.core.sync.LocalSyncStatus
import uk.tozzo.app.core.sync.SyncRejection
import uk.tozzo.app.domain.BusinessProfile
import uk.tozzo.app.domain.EstablishmentModules
import uk.tozzo.app.domain.Role
import java.io.IOException

/** A full FOOD establishment, as the owner sees it. */
fun foodOwnerBinding(role: Role = Role.OWNER) =
    Binding(
        userId = "u1",
        establishmentId = "e1",
        role = role,
        userName = "Ana",
        establishmentName = "Burger da Ana",
        modules = EstablishmentModules("restaurant", listOf(BusinessProfile.FOOD), null),
        plan = "PAGO",
    )

/** Records the calls to the shared [log], in order. */
class CallLog {
    val calls = mutableListOf<String>()
}

class MemoryStore(
    private val log: CallLog? = null,
) : SecureStore {
    private val values = mutableMapOf<String, String>()

    /** Keys whose reads fail with an [IOException]. */
    val failingReads = mutableSetOf<String>()

    override suspend fun get(key: String): String? {
        if (key in failingReads) throw IOException("unreadable")
        return values[key]
    }

    override suspend fun put(
        key: String,
        value: String?,
    ) {
        if (value == null) {
            log?.calls?.add("store.remove:$key")
            values.remove(key)
        } else {
            values[key] = value
        }
    }

    override suspend fun clear() = values.clear()
}

class FakeLocalDatabase(
    private val log: CallLog? = null,
) : LocalDatabase {
    var connects = 0
    var clears = 0
    var disconnects = 0
    val status = MutableStateFlow(LocalSyncStatus(false, false, false, null))
    val counts = mutableMapOf<String, MutableStateFlow<Int>>()
    val rejections = MutableStateFlow<List<SyncRejection>>(emptyList())

    /** Makes `disconnectAndClear` throw, like an SDK or SQLite failure. */
    var clearFailure: Exception? = null

    /** Makes every status collection started from now on throw. */
    var statusFailure: Exception? = null

    /** Makes every count query started from now on throw. */
    var countFailure: Exception? = null

    /** Makes every rejections query started from now on throw. */
    var rejectionsFailure: Exception? = null

    /** Queries whose count is never emitted (the first read has not finished). */
    val unreadCounts = mutableSetOf<String>()

    fun count(sql: String): MutableStateFlow<Int> = counts.getOrPut(sql) { MutableStateFlow(0) }

    override fun status(): Flow<LocalSyncStatus> =
        flow {
            statusFailure?.let { throw it }
            emitAll(status)
        }

    override fun watchCount(sql: String): Flow<Int> =
        flow {
            countFailure?.let { throw it }
            if (sql in unreadCounts) awaitCancellation()
            emitAll(count(sql))
        }

    override fun watchRejections(): Flow<List<SyncRejection>> =
        flow {
            rejectionsFailure?.let { throw it }
            emitAll(rejections)
        }

    override suspend fun connect() {
        connects++
    }

    override suspend fun disconnect() {
        disconnects++
    }

    override suspend fun disconnectAndClear() {
        log?.calls?.add("db.clear")
        clearFailure?.let { throw it }
        clears++
    }
}

class FakeConnectivity(
    initial: Boolean,
) : Connectivity {
    override val online = MutableStateFlow(initial)
}

/** [AuthApi] that only answers `logout`; [logoutFailure] makes it throw. */
class FakeAuthApi(
    private val log: CallLog? = null,
) : AuthApi {
    var logoutFailure: Exception? = null

    override suspend fun logout(body: LogoutRequest) {
        log?.calls?.add("api.logout")
        logoutFailure?.let { throw it }
    }

    override suspend fun login(body: LoginRequest): SessionBody = error("not used")

    override suspend fun google(body: GoogleLoginRequest): SessionBody = error("not used")

    override suspend fun refresh(body: RefreshRequest): SessionBody = error("not used")

    override suspend fun logoutWith(
        bearer: String,
        body: LogoutRequest,
    ) = error("not used")

    override suspend fun me(): Me = error("not used")
}

/** Stands for [uk.tozzo.app.core.session.SessionRepository.signOutKeepingData]. */
class FakeSignOutService(
    private val log: CallLog? = null,
) : SignOutService {
    var signOuts = 0

    /** Makes the sign-out throw, like a secure store that cannot be written. */
    var failure: Exception? = null

    override suspend fun signOutKeepingData() {
        log?.calls?.add("session.signOut")
        signOuts++
        failure?.let { throw it }
    }
}
