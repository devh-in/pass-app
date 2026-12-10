package dev.sexywallet.pw

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The vault on disk. Nothing in it is readable without the master password:
 *
 *  - a random 256-bit vault key encrypts every item on its own (AES-GCM, the item id bound in as AAD), so a sync
 *    target (BYOC bucket or our server) can move single records around without ever seeing plaintext;
 *  - the vault key is wrapped by a key derived from the master password with Argon2id. Changing the password only
 *    rewraps the key;
 *  - each record carries a revision and an updated time, and deletions stay as tombstones, so a future sync can merge
 *    instead of overwrite.
 */
@Serializable
data class VaultFile(
    val v: Int = 1,
    val vaultId: String = java.util.UUID.randomUUID().toString(),
    val kdf: Kdf,
    /** Vault key under the master key: iv ‖ ct, base64. */
    val wrappedKey: String,
    val rev: Long = 0,
    val items: List<Record> = emptyList(),
    /** Vault-wide data (folders, generator history), sealed like an item: iv ‖ ct, base64. */
    val meta: String = "",
    /** pass.devh.in: the newest server revision this file has seen, and the meta record's sync state. */
    val sync: SyncState? = null,
    /** The server's side of edits that clashed with this phone's, until the person picks (see [PassSync]). */
    val conflicts: List<Record> = emptyList(),
)

@Serializable
data class SyncState(
    /** The pass.devh.in account this state belongs to; another account starts over. */
    val account: String = "",
    val serverRev: Long = 0,
    /** The server has no vault (new account, or it was reset): upload the keys with the next push. */
    val sendKeys: Boolean = false,
    val metaSrev: Long = 0,
    val metaDirty: Boolean = true,
    /** The wrapped key the server still has, when the master password changed here and the server doesn't know yet. */
    val rekeyFrom: String = "",
)

/** What the vault knows beyond its items. */
@Serializable
data class VaultMeta(
    val folders: List<String> = emptyList(),
    val generated: List<PwHistory> = emptyList(),
    /** The order of the wallet's card stack, by id. */
    val walletOrder: List<String> = emptyList(),
    /** App settings that follow the person across phones ("store/key"), see [PrefSync]. */
    val prefs: Map<String, SyncedPref> = emptyMap(),
)

/** One synced setting: its type ("s", "b", "i", "l", "f", "ss", or "x" for removed), value, and when it changed. */
@Serializable
data class SyncedPref(val type: String, val v: String = "", val t: Long = 0)

@Serializable
data class Record(
    val id: String,
    val rev: Long,
    val updated: Long,
    val deleted: Boolean = false,
    /** iv ‖ ct of the item (0x01 ‖ deflate(JSON), or plain JSON in older files), base64; empty for a tombstone. */
    val blob: String = "",
    /** The server revision this record was last in step with (0 = never synced). */
    val srev: Long = 0,
    /** Changed here since it was last in step with the server. */
    val dirty: Boolean = true,
)

internal val PwJson = Json { ignoreUnknownKeys = true; encodeDefaults = false; explicitNulls = false }

internal const val WRAP_AAD = "sexywallet:vaultkey:v1"
internal fun itemAad(id: String) = "sexywallet:item:v1:$id"
internal const val META_AAD = "sexywallet:meta:v1"
/** The meta record's id on the sync server. */
internal const val META_ID = "~meta"

class PwStore(context: Context) {
    private val file = File(context.filesDir, "passwords.vault")

    fun exists() = file.exists()

    fun read(): VaultFile? = runCatching { PwJson.decodeFromString(VaultFile.serializer(), file.readText()) }.getOrNull()

    fun write(v: VaultFile) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(PwJson.encodeToString(VaultFile.serializer(), v))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    fun raw(): ByteArray = file.readBytes()

    fun delete() { file.delete() }
}
