package io.github.jackwener.dsh.feature.conversation

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import io.github.jackwener.dsh.core.engine.RpcJson
import io.github.jackwener.dsh.core.session.LoggedEvent
import io.github.jackwener.dsh.core.session.Projector
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyBodyRendererTest {
    private val type = "plugin:example/answer"

    private val exampleRenderer = ReplyBodyRenderer(type) { record ->
        val text = (record["text"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (record["version"] == JsonPrimitive(1) && !text.isNullOrBlank()) {
            val body: @Composable () -> Unit = { Text(text) }
            body
        } else null
    }

    private fun event(seq: Long, type: String, data: String) =
        LoggedEvent(seq, type, seq, RpcJson.parseToJsonElement(data) as JsonObject)

    private fun record(seq: Long, step: Int = 2, text: String, type: String = this.type) =
        event(seq, type, """{"turn":1,"step":$step,"version":1,"text":"$text"}""")

    private fun completed(interrupted: Boolean = false) = listOf(
        event(1, "turn/start", """{"turn":1}"""),
        event(2, "assistant/message", """{"turn":1,"step":1,"message":{"content":[{"type":"text","text":"Working"}]}}"""),
        event(3, "assistant/message", """{"turn":1,"step":2,"interrupted":$interrupted,"message":{"content":[{"type":"text","text":"Original answer"}]}}"""),
        event(4, "turn/end", """{"turn":1,"reason":{"kind":"completed"}}"""),
    )

    @Test fun matchesOnlyTheFinalStepAndUsesTheLatestRecordPerType() {
        val turn = Projector.conversation(
            completed() + listOf(
                record(5, text = "first"),
                record(6, text = "latest"),
                record(7, step = 1, text = "intermediate"),
                record(8, text = "unrelated renderer", type = "plugin:other/answer"),
                event(9, type, """{"turn":2,"step":2,"version":1,"text":"next turn"}"""),
            ),
            running = false,
        ).turns.single()

        assertEquals("Original answer", turn.reply?.text)
        assertEquals(JsonPrimitive("latest"), turn.replyRecords[type]?.get("text"))
        val declines = ReplyBodyRenderer(type) { null }
        assertNotNull(resolveReplyBody(turn.replyRecords, listOf(declines, exampleRenderer)))
        assertNull(resolveReplyBody(turn.replyRecords, emptyList()))
    }

    @Test fun replayUsesOnlyTheRecordsFromItsOwnSession() {
        val firstLog = completed() + record(5, text = "first conversation")
        val secondLog = completed() + record(5, text = "second conversation")

        val first = Projector.conversation(firstLog, running = false).turns.single()
        val second = Projector.conversation(secondLog, running = false).turns.single()
        assertEquals(JsonPrimitive("first conversation"), first.replyRecords[type]?.get("text"))
        assertEquals(JsonPrimitive("second conversation"), second.replyRecords[type]?.get("text"))

        val legacy = Projector.conversation(completed(), running = false).turns.single()
        assertNull(resolveReplyBody(legacy.replyRecords, listOf(exampleRenderer)))
        assertEquals("Original answer", legacy.reply?.text)
    }

    @Test fun malformedOrUnsupportedRecordsFallBackToTheOriginalReply() {
        for (record in listOf(
            """{"turn":1,"step":2,"version":1,"text":false}""",
            """{"turn":1,"step":2,"version":2,"text":"unsupported"}""",
            """{"turn":1,"version":1,"text":"missing step"}""",
        )) {
            val turn = Projector.conversation(completed() + event(5, type, record), running = false).turns.single()
            assertNull(resolveReplyBody(turn.replyRecords, listOf(exampleRenderer)))
            assertEquals("Original answer", turn.reply?.text)
        }
    }

    @Test fun unfinishedTurnDoesNotReplaceTheReply() {
        val events = completed().dropLast(1) + record(5, text = "premature")
        assertTrue(Projector.conversation(events, running = true).turns.single().replyRecords.isEmpty())
        val stopped = Projector.conversation(events, running = false).turns.single()
        assertTrue(stopped.replyRecords.isEmpty())
        assertEquals("Original answer", stopped.reply?.text)

        val interrupted = Projector.conversation(
            completed(interrupted = true) + record(5, text = "partial"),
            running = false,
        ).turns.single()
        assertTrue(interrupted.replyRecords.isEmpty())
        assertEquals("Original answer", interrupted.reply?.text)
    }
}
