package uk.tozzo.app.core.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import uk.tozzo.app.core.network.ApiJson
import javax.inject.Inject

/**
 * The last answer of an online-only screen, to read offline. A local-only table: it is never uploaded and
 * unbinding the device wipes it with the rest.
 */
class ApiCache
    @Inject
    constructor(
        private val sql: LocalSql,
    ) {
        suspend fun <T> read(
            key: String,
            serializer: KSerializer<T>,
        ): T? {
            val body = sql.getAll("SELECT body FROM api_cache WHERE id = ?", listOf(key)) { it.string("body") }
            return try {
                body.firstOrNull()?.let { ApiJson.decodeFromString(serializer, it) }
            } catch (_: SerializationException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }

        suspend fun <T> write(
            key: String,
            serializer: KSerializer<T>,
            value: T,
        ) = sql.writeTransaction { tx ->
            tx.execute("DELETE FROM api_cache WHERE id = ?", listOf(key))
            tx.execute(
                "INSERT INTO api_cache (id, body) VALUES (?, ?)",
                listOf(key, ApiJson.encodeToString(serializer, value)),
            )
        }
    }
