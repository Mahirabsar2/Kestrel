package com.kestrel.app.provider

import org.junit.Assert.*
import org.junit.Test

class AnthropicStreamingTests {
    @Test fun emitsTextDeltaAsItArrives() {
        val parser = AnthropicStreamAccumulator()
        val chunk = parser.acceptEvent(
            "content_block_delta",
            """{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"Hello"}}"""
        )
        assertEquals("Hello", chunk?.text)
    }

    @Test fun assemblesToolUseAndPartialJsonDeltas() {
        val parser = AnthropicStreamAccumulator()
        parser.acceptEvent(
            "content_block_start",
            """{"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"tool-1","name":"lookup","input":{}}}"""
        )
        parser.acceptEvent(
            "content_block_delta",
            """{"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"{\"query\":"}}"""
        )
        parser.acceptEvent(
            "content_block_delta",
            """{"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"\"Kestrel\"}"}}"""
        )
        val result = parser.acceptEvent("message_stop", """{"type":"message_stop"}""")!!
        assertTrue(result.done)
        assertEquals("lookup", result.toolCalls.single().name)
        assertEquals("""{"query":"Kestrel"}""", result.toolCalls.single().arguments)
    }

    @Test fun missingToolUseIdIsGenerated() {
        val parser = AnthropicStreamAccumulator()
        parser.acceptEvent(
            "content_block_start",
            """{"type":"content_block_start","index":0,"content_block":{"type":"tool_use","name":"echo","input":{}}}"""
        )
        val result = parser.finish()
        assertTrue(result.toolCalls.single().id.startsWith("kestrel_"))
    }
}
