// SPDX-License-Identifier: MIT
package moe.keydroid.app

import java.io.File
import java.io.IOException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class GameProbeResult(
    val id: String,
    val root: String,
    val engine: String,
    @SerialName("engine_name") val engineName: String,
    val supported: Boolean,
    @SerialName("unsupported_reason") val unsupportedReason: String?,
    val title: String,
    val cover: String?,
    @SerialName("cover_kind") val coverKind: String?,
    val nls: String?,
    @SerialName("nls_options") val nlsOptions: List<NlsOption>,
    val evidence: List<String>,
)

@Serializable
data class NlsOption(val id: String, val label: String)

object NativeProbe {
    private val json = Json { ignoreUnknownKeys = true }
    private val libraries = runCatching {
        System.loadLibrary("game_launcher")
        System.loadLibrary("keydroid_jni")
    }

    private external fun probeJson(root: ByteArray, nls: ByteArray?, cache: ByteArray?): ByteArray
    private external fun scanJson(root: ByteArray, depth: Int, cache: ByteArray?): ByteArray

    fun probe(rootDir: File, nls: String? = null, coverCacheDir: File? = null): Result<GameProbeResult> =
        runCatching {
            libraries.getOrThrow()
            val bytes = probeJson(rootDir.absolutePath.encodeToByteArray(), nls?.encodeToByteArray(),
                coverCacheDir?.absolutePath?.encodeToByteArray())
            decodeGame(json.parseToJsonElement(bytes.decodeToString()))
        }

    fun scan(rootDir: File, depth: Int = 1, coverCacheDir: File? = null): Result<List<GameProbeResult>> =
        runCatching {
            libraries.getOrThrow()
            val bytes = scanJson(rootDir.absolutePath.encodeToByteArray(), depth,
                coverCacheDir?.absolutePath?.encodeToByteArray())
            json.parseToJsonElement(bytes.decodeToString()).jsonArray.map(::decodeGame)
        }

    private fun decodeGame(value: JsonElement): GameProbeResult {
        // ffi.rs emits a shorter object on I/O failure; preserve the Rust error.
        val fields = value.jsonObject
        if ("id" !in fields && "unsupported_reason" in fields) {
            throw IOException("${fields["root"]?.jsonPrimitive?.content}: ${fields["unsupported_reason"]?.jsonPrimitive?.content}")
        }
        return json.decodeFromJsonElement<GameProbeResult>(value)
    }
}
