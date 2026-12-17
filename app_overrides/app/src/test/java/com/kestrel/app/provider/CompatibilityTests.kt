package com.kestrel.app.provider

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class CompatibilityTests {
    @Test fun acceptsToolArgumentsAsStringOrObjectAndGeneratesMissingIds() {
        val items = Json.parseToJsonElement(
            """[
                {"id":"call_1","function":{"name":"search","arguments":"{\"q\":\"hello\"}"}},
                {"function":{"name":"read","arguments":{"path":"README.md"}}}
            ]"""
        ).jsonArray
        val calls = ProviderCompatibility.parseToolCalls(items)
        assertEquals(2, calls.size)
        assertEquals("{\"q\":\"hello\"}", calls[0].arguments)
        assertEquals("""{"path":"README.md"}""", calls[1].arguments)
        assertTrue(calls[1].id.startsWith("kestrel_"))
    }

    @Test fun parsesNullContentWhenToolCallsArePresent() {
        val message = Json.parseToJsonElement(
            """{"content":null,"tool_calls":[{"function":{"name":"ping","arguments":"{}"}}]}"""
        ).jsonObject
        val result = ProviderCompatibility.parseAssistantMessage(message)
        assertEquals("", result.content)
        assertEquals("ping", result.toolCalls.single().name)
    }

    @Test fun removesThinkMarkupFromVisibleText() {
        assertEquals("Hello world", ProviderCompatibility.stripThinkBlocks("Hello <think>private</think> world"))
    }

    @Test fun sseParserIgnoresCommentsAndSupportsNoSpaceAfterData() {
        val parser = OpenAiStreamAccumulator()
        assertNull(parser.acceptLine(": keep alive"))
        assertNull(parser.acceptLine("event: message"))
        val chunk = parser.acceptLine("""data:{"choices":[{"delta":{"content":"hello"}}]}""")
        assertEquals("hello", chunk?.text)
        assertTrue(parser.acceptLine("data:[DONE]")!!.done)
    }

    @Test fun sseParserAccumulatesToolCallDeltasWithoutIndex() {
        val parser = OpenAiStreamAccumulator()
        parser.acceptLine(
            """data: {"choices":[{"delta":{"tool_calls":[{"id":"call_a","function":{"name":"lookup","arguments":"{\"city\":"}}]}}]}"""
        )
        parser.acceptLine(
            """data:{"choices":[{"delta":{"tool_calls":[{"function":{"arguments":"\"Dhaka\"}"}}]}}]}"""
        )
        val result = parser.acceptLine("data: [DONE]")!!
        assertEquals(1, result.toolCalls.size)
        assertEquals("lookup", result.toolCalls[0].name)
        assertEquals("""{"city":"Dhaka"}""", result.toolCalls[0].arguments)
    }

    @Test fun finishReasonFunctionCallIsRecognized() {
        val parser = OpenAiStreamAccumulator()
        val result = parser.acceptLine(
            """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"name":"ping","arguments":"{}"}}]},"finish_reason":"function_call"}]}"""
        )
        assertTrue(result!!.done)
        assertEquals("ping", result.toolCalls.single().name)
    }

    @Test fun textProtocolParsesMultipleBlocksAndRepairsTrailingComma() {
        val reply = """Checking now.
            <kestrel_tool name="first">{"value":1,}</kestrel_tool>
            <kestrel_tool name="second">```json
            {"path":"a.txt"}
            ```</kestrel_tool>
            Finished."""
        val parsed = TextToolProtocolParser.parse(reply)
        assertEquals(2, parsed.calls.size)
        assertEquals(1, parsed.calls[0].arguments["value"]!!.jsonPrimitive.int)
        assertEquals("a.txt", parsed.calls[1].arguments["path"]!!.jsonPrimitive.content)
        assertTrue(parsed.text.contains("Checking now."))
        assertTrue(parsed.text.contains("Finished."))
        assertTrue(parsed.errors.isEmpty())
    }

    @Test fun textProtocolEscapesNewlinesInsideJsonStrings() {
        val repaired = TextToolProtocolParser.repairJson("{\"message\":\"first\nsecond\",}")
        val parsed = Json.parseToJsonElement(repaired).jsonObject
        assertEquals("first\nsecond", parsed["message"]!!.jsonPrimitive.content)
    }

    @Test fun invalidTextProtocolJsonReturnsReadablePosition() {
        val parsed = TextToolProtocolParser.parse("""<kestrel_tool name="broken">{bad json}</kestrel_tool>""")
        assertTrue(parsed.calls.isEmpty())
        assertTrue(parsed.errors.single().contains("character"))
    }

    @Test fun mapsCommonHttpFailures() {
        assertTrue(ProviderCompatibility.mapHttpError(401, """{"error":{"message":"bad key"}}""") is ProviderError.Unauthorized)
        assertTrue(ProviderCompatibility.mapHttpError(403, """{"message":"denied"}""") is ProviderError.Forbidden)
        assertTrue(ProviderCompatibility.mapHttpError(404, """{"detail":"missing"}""") is ProviderError.NotFound)
        val rate = ProviderCompatibility.mapHttpError(429, "slow down", "12")
        assertTrue(rate is ProviderError.RateLimited)
        assertEquals(12L, (rate as ProviderError.RateLimited).retryAfter)
        assertTrue(ProviderCompatibility.mapHttpError(500, "failure") is ProviderError.ServerError)
        assertTrue(ProviderCompatibility.mapHttpError(400, "maximum context length is 32768 tokens") is ProviderError.ContextTooLong)
        assertTrue(ProviderCompatibility.mapHttpError(200, "<html>proxy error</html>") is ProviderError.InvalidResponse)
    }

    @Test fun extractsErrorsFromJsonAndHtmlBodies() {
        assertEquals("upstream unavailable", ProviderCompatibility.errorMessage("""{"error":{"message":"upstream unavailable"}}"""))
        assertTrue(ProviderCompatibility.errorMessage("<html>gateway</html>").contains("HTML"))
    }

    @Test fun fallbackLadderChoosesSafestAvailableProtocol() {
        assertEquals(
            ProviderFallbackLevel.NATIVE_TOOLS,
            ProviderFallbackLadder.choose(CapabilityProfile(nativeTools=true, systemRole=true, toolRole=true))
        )
        assertEquals(
            ProviderFallbackLevel.NATIVE_WITH_ROLE_WORKAROUNDS,
            ProviderFallbackLadder.choose(CapabilityProfile(nativeTools=true, systemRole=false, toolRole=false))
        )
        assertEquals(
            ProviderFallbackLevel.TEXT_TOOL_PROTOCOL,
            ProviderFallbackLadder.choose(CapabilityProfile(textProtocolWorks=true))
        )
        assertEquals(
            ProviderFallbackLevel.CHAT_ONLY,
            ProviderFallbackLadder.choose(CapabilityProfile())
        )
    }
}
