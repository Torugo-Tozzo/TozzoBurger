package uk.tozzo.app.core.network

import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path

@Serializable
data class CreateExportRequest(
    val format: String,
    val from: String,
    val to: String,
    val productTypeId: String? = null,
    val locale: String,
    val tzOffsetMinutes: Int,
)

/** [status] is pending, done or failed; [downloadUrl] comes while done and not expired. */
@Serializable
data class ReportExport(
    val id: String,
    val status: String,
    val downloadUrl: String? = null,
)

interface ReportApi {
    @POST("/v1/reports/exports")
    suspend fun createExport(
        @Body body: CreateExportRequest,
    ): ReportExport

    @GET("/v1/reports/exports/{id}")
    suspend fun export(
        @Path("id") id: String,
    ): ReportExport
}
