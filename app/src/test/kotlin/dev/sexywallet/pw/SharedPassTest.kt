package dev.sexywallet.pw

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** Opens what pass.devh.in (extension/lib/teams.ts) wrote: fixture made with the web code. */
class SharedPassTest {
    @Test fun opensWebSharedCollection() = runBlocking {
        val fx = Json.parseToJsonElement(javaClass.classLoader!!.getResource("shared-fixture.json")!!.readText()).jsonObject
        val vk = PwCrypto.b64d(fx["vk"]!!.jsonPrimitive.content)
        SharedPass.refresh(fx["account"]!!.jsonPrimitive.content, vk) { _, path, _ ->
            when {
                path == "/api/keys" -> fx["keys"].toString()
                path == "/api/collections" -> fx["collections"].toString()
                path.startsWith("/api/collections/col1/items") -> fx["items"].toString()
                else -> null
            }?.toByteArray()
        }
        val items = SharedPass.items.value
        assertEquals(1, items.size)
        assertEquals("hunter2", items[0].password)
        assertEquals("Ops logins", items[0].folder)
        assertEquals("s~col1~i1", items[0].id)
    }
}
