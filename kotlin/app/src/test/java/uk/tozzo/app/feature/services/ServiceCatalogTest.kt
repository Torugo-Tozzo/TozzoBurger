package uk.tozzo.app.feature.services

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import uk.tozzo.app.core.data.ServiceCatalog
import uk.tozzo.app.core.sync.PendingOp
import uk.tozzo.app.core.sync.UploadMapper
import uk.tozzo.app.testing.RobolectricSql

@RunWith(RobolectricTestRunner::class)
class ServiceCatalogTest {
    private fun dataOf(values: Map<String, Any?>) =
        UploadMapper.toJson(PendingOp(1, "PATCH", "services", "s1", values), "d")!!["data"]!!.jsonObject

    @Test
    fun savesEditsAndDeletes() =
        runBlocking {
            val sql = RobolectricSql()
            val catalog = ServiceCatalog(sql)
            catalog.save(null, " Wash ", "  ", 2500)
            val created = catalog.services().first().single()
            assertEquals("Wash", created.name)
            assertNull(created.description)
            assertEquals(2500L, created.referencePriceCents)

            catalog.save(created.id, "Wax", "Full", null)
            val edited = catalog.services().first().single()
            assertEquals("Full", edited.description)
            assertNull(edited.referencePriceCents)

            catalog.delete(created.id)
            assertEquals(0, catalog.services().first().size)
            sql.close()
        }

    @Test
    fun aSaveWithoutChangesUploadsNothing() {
        assertNull(UploadMapper.toJson(PendingOp(1, "PATCH", "services", "s1", emptyMap()), "d"))
    }

    @Test
    fun uploadsThePriceInCentsAndClearsItWithNull() {
        assertEquals(JsonPrimitive(1250L), dataOf(mapOf("reference_price" to "12.50"))["reference_price_cents"])
        assertEquals(JsonNull, dataOf(mapOf("reference_price" to null))["reference_price_cents"])
    }
}
