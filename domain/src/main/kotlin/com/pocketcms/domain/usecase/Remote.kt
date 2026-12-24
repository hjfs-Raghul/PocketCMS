package com.pocketcms.domain.usecase

import com.pocketcms.domain.model.RepoEntry
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.util.Base64

const val MAX_VIEW_BYTES = 1_000_000L

sealed interface PollStep {
    data class Wait(val intervalSeconds: Long) : PollStep
    data class Stop(val reason: String) : PollStep
}

/** Handles the "error" field GitHub returns while a device code is pending. */
fun pollStep(error: String, intervalSeconds: Long): PollStep = when (error) {
    "authorization_pending" -> PollStep.Wait(intervalSeconds)
    "slow_down" -> PollStep.Wait(intervalSeconds + 5)
    "expired_token" -> PollStep.Stop("The code expired. Start sign-in again.")
    "access_denied" -> PollStep.Stop("Sign-in was cancelled on GitHub.")
    "device_flow_disabled" -> PollStep.Stop("Device Flow is not enabled for this GitHub App.")
    "incorrect_client_credentials" -> PollStep.Stop("GitHub rejected the client ID.")
    else -> PollStep.Stop("Sign-in failed ($error).")
}

fun encodeSegment(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

fun encodePath(path: String): String = path.split('/').joinToString("/", transform = ::encodeSegment)

fun parentPath(path: String): String = path.substringBeforeLast('/', "")

fun sortEntries(entries: List<RepoEntry>): List<RepoEntry> =
    entries.sortedWith(compareBy<RepoEntry> { !it.isDirectory }.thenBy { it.name.lowercase() })

fun fileKind(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
    "md", "mdx" -> "Markdown"
    "json" -> "JSON"
    "yaml", "yml" -> "YAML"
    "toml" -> "TOML"
    "txt" -> "Text"
    "jpg", "jpeg", "png", "webp", "gif", "svg" -> "Image"
    else -> "File"
}

/** Returns null for anything that is not valid UTF-8 text. */
fun decodeText(base64: String): String? {
    val bytes = Base64.getMimeDecoder().decode(base64)
    if (bytes.any { it == 0.toByte() }) return null
    return try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    } catch (e: CharacterCodingException) {
        null
    }
}
