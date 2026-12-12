package dev.sexywallet.pw

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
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

    @Test fun savesEditsBackSealedForTheCollection() = runBlocking {
        val raw = javaClass.classLoader!!.getResource("shared-fixture.json")!!.readText().replace(Regex("\"id\"\\s*:\\s*\"col1\"\\s*,"), "\"id\": \"col1\", \"role\": \"editor\", \"gen\": 1,")
        val fx = Json.parseToJsonElement(raw).jsonObject
        assert(raw.contains("\"role\": \"editor\""))
        val vk = PwCrypto.b64d(fx["vk"]!!.jsonPrimitive.content)
        var posted: String? = null
        SharedPass.refresh(fx["account"]!!.jsonPrimitive.content, vk) { m, path, body ->
            when {
                m == "POST" && path == "/api/collections/col1/items" -> { posted = String(body!!); "{}" }
                path == "/api/keys" -> fx["keys"].toString()
                path == "/api/collections" -> fx["collections"].toString()
                path.startsWith("/api/collections/col1/items") -> fx["items"].toString()
                else -> null
            }?.toByteArray()
        }
        val it0 = SharedPass.items.value[0]
        assertEquals("editor", SharedPass.role(it0.id))
        val shown = SharedPass.save(it0.copy(password = "fromapp"))
        assertEquals("s~col1~i1", shown.id)
        assertEquals("Ops logins", shown.folder)
        val req = Json.parseToJsonElement(posted!!).jsonObject
        val entry = req["items"]!!.jsonArray[0].jsonObject
        assertEquals("i1", entry["id"]!!.jsonPrimitive.content)
        // Open it again with the collection key the way the web does: unwrap via refresh, then compare.
        SharedPass.refresh(fx["account"]!!.jsonPrimitive.content, vk) { _, path, _ ->
            when {
                path == "/api/keys" -> fx["keys"].toString()
                path == "/api/collections" -> fx["collections"].toString()
                path.startsWith("/api/collections/col1/items") -> """{"items":[${entry}]}"""
                else -> null
            }?.toByteArray()
        }
        val back = SharedPass.items.value.single()
        assertEquals("fromapp", back.password)
        assertEquals("hunter2", back.history.first().password)
        assertEquals("Ops logins", back.folder)
    }
}
