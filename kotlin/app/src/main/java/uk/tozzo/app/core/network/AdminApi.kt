package uk.tozzo.app.core.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import uk.tozzo.app.core.data.HoursBlock

@Serializable
data class Member(
    val id: String,
    val name: String,
    val email: String = "",
    val role: String,
)

@Serializable
data class MemberPage(
    val items: List<Member>,
    val nextCursor: String? = null,
)

@Serializable
data class CreateMemberRequest(
    val name: String,
    val email: String,
    val password: String,
    val role: String,
)

/** Omitted fields stay as they are. */
@Serializable
data class UpdateMemberRequest(
    val name: String,
    val email: String,
    val role: String,
    val password: String? = null,
)

@Serializable
data class ListedDevice(
    val id: String,
    /** Free-form: the Android app sends a model, the old apps a platform. */
    val info: JsonElement? = null,
    val lastSeen: String? = null,
    val lastUserName: String? = null,
)

@Serializable
data class Address(
    val zipCode: String? = null,
    val street: String? = null,
    val number: String? = null,
    val complement: String? = null,
    val neighborhood: String? = null,
    val city: String? = null,
    val state: String? = null,
    val country: String? = null,
)

/** Null limits are unlimited. */
@Serializable
data class PlanLimits(
    val printsPerDay: Int? = null,
    val reportsPerMonth: Int? = null,
)

@Serializable
data class PlanUsage(
    val devices: Int = 0,
    val reportsThisMonth: Int = 0,
    val printsToday: Int = 0,
)

@Serializable
data class EstablishmentView(
    val tradeName: String,
    val phone: String? = null,
    val cnpj: String? = null,
    val address: Address = Address(),
    val plan: String,
    val limits: PlanLimits = PlanLimits(),
    val usage: PlanUsage = PlanUsage(),
)

@Serializable
data class UpdateEstablishmentRequest(
    val tradeName: String,
    val phone: String,
    val zipCode: String,
    val addressStreet: String,
    val addressNumber: String,
    val addressComplement: String,
    val addressNeighborhood: String,
    val addressCity: String,
    val addressState: String,
    /** ISO 3166-1 alpha-2, or blank. */
    val addressCountry: String,
    val cnpj: String,
)

@Serializable
data class Preferences(
    val profiles: List<String> = emptyList(),
    val visibleModules: List<String> = emptyList(),
    val revision: Int,
)

@Serializable
data class UpdatePreferencesRequest(
    val profiles: List<String>,
    val visibleModules: List<String>,
    val expectedRevision: Int,
)

@Serializable
data class BusinessHoursBody(
    val hours: List<HoursBlock>,
)

/** The management routes: online only. */
interface AdminApi {
    @GET("/v1/users?limit=100")
    suspend fun users(
        @Query("cursor") cursor: String?,
    ): MemberPage

    @POST("/v1/users")
    suspend fun createUser(
        @Body body: CreateMemberRequest,
    )

    @PATCH("/v1/users/{id}")
    suspend fun updateUser(
        @Path("id") id: String,
        @Body body: UpdateMemberRequest,
    )

    @DELETE("/v1/users/{id}")
    suspend fun deleteUser(
        @Path("id") id: String,
    )

    @GET("/v1/devices")
    suspend fun devices(): List<ListedDevice>

    @DELETE("/v1/devices/{id}")
    suspend fun deleteDevice(
        @Path("id") id: String,
    )

    @GET("/v1/establishment")
    suspend fun establishment(): EstablishmentView

    @PATCH("/v1/establishment")
    suspend fun updateEstablishment(
        @Body body: UpdateEstablishmentRequest,
    ): EstablishmentView

    @GET("/v1/establishment/preferences")
    suspend fun preferences(): Preferences

    @PATCH("/v1/establishment/preferences")
    suspend fun updatePreferences(
        @Body body: UpdatePreferencesRequest,
    ): Preferences

    @PUT("/v1/business-hours")
    suspend fun setBusinessHours(
        @Body body: BusinessHoursBody,
    )
}
