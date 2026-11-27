package io.github.jackwener.dsh.feature.conversation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.serialization.json.JsonObject

/**
 * A renderer compiled into the Android host for one exact plugin record type.
 * [resolve] decodes the record and returns null for unsupported or invalid data.
 */
class ReplyBodyRenderer(
    val recordType: String,
    val resolve: (JsonObject) -> (@Composable () -> Unit)?,
)

/** Hosts provide renderers in priority order. The first one that accepts a record renders the reply. */
val LocalReplyBodyRenderers = staticCompositionLocalOf<List<ReplyBodyRenderer>> { emptyList() }

internal fun resolveReplyBody(
    records: Map<String, JsonObject>,
    renderers: List<ReplyBodyRenderer>,
): (@Composable () -> Unit)? = renderers.firstNotNullOfOrNull { renderer ->
    records[renderer.recordType]?.let(renderer.resolve)
}
