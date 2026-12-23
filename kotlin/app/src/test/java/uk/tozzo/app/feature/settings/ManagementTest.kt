package uk.tozzo.app.feature.settings

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import retrofit2.create
import uk.tozzo.app.core.data.ApiCache
import uk.tozzo.app.core.data.HoursBlock
import uk.tozzo.app.core.network.AdminApi
import uk.tozzo.app.core.network.ListedDevice
import uk.tozzo.app.core.network.NetworkModule
import uk.tozzo.app.core.network.UpdateMemberRequest
import uk.tozzo.app.domain.BusinessModule
import uk.tozzo.app.domain.BusinessProfile
import uk.tozzo.app.domain.Role
import uk.tozzo.app.domain.canManage
import uk.tozzo.app.domain.toBlocks
import uk.tozzo.app.domain.toggleModule
import uk.tozzo.app.domain.toggleProfile
import uk.tozzo.app.domain.weekHours
import uk.tozzo.app.feature.devices.deviceName
import uk.tozzo.app.testing.RobolectricSql

@RunWith(RobolectricTestRunner::class)
class ManagementTest {
    @Test
    fun rolesFollowTheApi() {
        assertFalse(canManage(Role.OWNER, Role.OWNER))
        assertTrue(canManage(Role.OWNER, Role.MANAGER))
        assertFalse(canManage(Role.MANAGER, Role.MANAGER))
        assertTrue(canManage(Role.MANAGER, Role.COOK))
        assertFalse(canManage(Role.EMPLOYEE, Role.COOK))
    }

    @Test
    fun hoursGoBackAsOneBlockPerOpenDay() {
        val days = weekHours(listOf(HoursBlock(listOf(0, 1), "18:00", "02:00")))
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 0), days.map { it.day })
        assertEquals(
            listOf(HoursBlock(listOf(1), "18:00", "02:00"), HoursBlock(listOf(0), "18:00", "02:00")),
            toBlocks(days),
        )
    }

    @Test
    fun aProfileBringsAndTakesItsModules() {
        val (profiles, modules) =
            toggleProfile(
                listOf(BusinessProfile.FOOD),
                listOf(BusinessModule.ORDERS),
                BusinessProfile.SERVICES,
            )
        assertEquals(listOf(BusinessProfile.FOOD, BusinessProfile.SERVICES), profiles)
        assertTrue(BusinessModule.ESTIMATES in modules && BusinessModule.ORDERS in modules)
        val (left, after) = toggleProfile(profiles, modules, BusinessProfile.FOOD)
        assertEquals(listOf(BusinessProfile.SERVICES), left)
        assertFalse(BusinessModule.ORDERS in after)
        // Required modules stay.
        assertTrue(BusinessModule.SALES in toggleModule(after, BusinessModule.SALES))
    }

    @Test
    fun anEditWithoutPasswordDoesNotSendOne() =
        runBlocking {
            val server = MockWebServer()
            server.enqueue(MockResponse(code = 200, body = "{}"))
            server.enqueue(
                MockResponse(
                    code = 200,
                    body = """{"tradeName":"Loja","plan":"FREE","limits":{"printsPerDay":30},"extra":1}""",
                ),
            )
            server.start()
            val api =
                NetworkModule.apiRetrofit(server.url("/").toString(), OkHttpClient()).create<AdminApi>()
            api.updateUser("u1", UpdateMemberRequest("Ana", "a@b.co", "COOK"))
            val patch = server.takeRequest()
            assertEquals("PATCH", patch.method)
            assertEquals("""{"name":"Ana","email":"a@b.co","role":"COOK"}""", patch.body!!.utf8())
            assertEquals(30, api.establishment().limits.printsPerDay)
            server.close()
        }

    @Test
    fun theLastAnswerIsReadBackAndTheDeviceHasAName() =
        runBlocking {
            val cache = ApiCache(RobolectricSql())
            val serializer = ListSerializer(ListedDevice.serializer())
            assertNull(cache.read("devices", serializer))
            cache.write("devices", serializer, listOf(ListedDevice("a")))
            cache.write("devices", serializer, listOf(ListedDevice("b")))
            assertEquals(listOf("b"), cache.read("devices", serializer)!!.map { it.id })
            assertNull(deviceName(null))
        }
}
