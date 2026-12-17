package com.kestrel.app.automation

import com.kestrel.app.model.RiskLevel
import com.kestrel.app.model.ToolDefinition
import com.kestrel.app.model.ToolResult
import com.kestrel.app.tools.Tool
import com.kestrel.app.tools.ToolRegistry
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.floatOrNull

class AutomationTools {
    fun register(registry: ToolRegistry) {
        fun service(): KestrelAccessibilityService =
            KestrelAccessibilityService.current()
                ?: throw IllegalStateException("Kestrel Accessibility is not active. Enable it in Android Accessibility settings.")

        registry.register(Tool(ToolDefinition(
            "read_screen",
            "Read visible text from the foreground app. Requires Kestrel automation opt-in.",
            RiskLevel.EXTERNAL
        )) { _, _ -> ToolResult(service().readScreen()) })

        registry.register(Tool(ToolDefinition(
            "tap_node",
            "Tap a visible control by accessible text. Requires approval for every action.",
            RiskLevel.EXTERNAL,
            """{"type":"object","properties":{"text":{"type":"string"}},"required":["text"]}"""
        )) { args, _ ->
            val value = args["text"]?.jsonPrimitive?.content.orEmpty()
            if (service().tapText(value)) ToolResult("Tapped the matching accessible control.")
            else ToolResult("No clickable control matching that text was found.", true)
        })

        registry.register(Tool(ToolDefinition(
            "tap_xy",
            "Tap screen coordinates after reading the current screen. Requires approval for every action.",
            RiskLevel.EXTERNAL,
            """{"type":"object","properties":{"x":{"type":"number"},"y":{"type":"number"}},"required":["x","y"]}"""
        )) { args, _ ->
            val x = args["x"]?.jsonPrimitive?.floatOrNull ?: error("x must be a number.")
            val y = args["y"]?.jsonPrimitive?.floatOrNull ?: error("y must be a number.")
            if (service().tap(x, y)) ToolResult("Tap gesture completed.")
            else ToolResult("Android did not complete the tap gesture.", true)
        })

        registry.register(Tool(ToolDefinition(
            "swipe",
            "Swipe between screen coordinates. Requires approval for every action.",
            RiskLevel.EXTERNAL,
            """{"type":"object","properties":{"x1":{"type":"number"},"y1":{"type":"number"},"x2":{"type":"number"},"y2":{"type":"number"}},"required":["x1","y1","x2","y2"]}"""
        )) { args, _ ->
            val x1 = args["x1"]?.jsonPrimitive?.floatOrNull ?: error("x1 must be a number.")
            val y1 = args["y1"]?.jsonPrimitive?.floatOrNull ?: error("y1 must be a number.")
            val x2 = args["x2"]?.jsonPrimitive?.floatOrNull ?: error("x2 must be a number.")
            val y2 = args["y2"]?.jsonPrimitive?.floatOrNull ?: error("y2 must be a number.")
            if (service().swipe(x1, y1, x2, y2)) ToolResult("Swipe gesture completed.")
            else ToolResult("Android did not complete the swipe gesture.", true)
        })

        registry.register(Tool(ToolDefinition(
            "type_text",
            "Enter text into the focused text field. Requires approval for every action.",
            RiskLevel.EXTERNAL,
            """{"type":"object","properties":{"text":{"type":"string"}},"required":["text"]}"""
        )) { args, _ ->
            val value = args["text"]?.jsonPrimitive?.content.orEmpty()
            if (service().typeText(value)) ToolResult("Text was entered into the focused field.")
            else ToolResult("The focused field did not accept text.", true)
        })

        registry.register(Tool(ToolDefinition("press_back", "Press Android Back. Requires approval.", RiskLevel.EXTERNAL)) { _, _ ->
            if (service().back()) ToolResult("Back action completed.") else ToolResult("Android did not handle Back.", true)
        })
        registry.register(Tool(ToolDefinition("press_home", "Return to Android Home. Requires approval.", RiskLevel.EXTERNAL)) { _, _ ->
            if (service().home()) ToolResult("Home action completed.") else ToolResult("Android did not handle Home.", true)
        })
        registry.register(Tool(ToolDefinition(
            "open_app",
            "Open an installed Android app by package name. Requires approval.",
            RiskLevel.EXTERNAL,
            """{"type":"object","properties":{"package_name":{"type":"string"}},"required":["package_name"]}"""
        )) { args, _ ->
            val name = args["package_name"]?.jsonPrimitive?.content.orEmpty()
            if (service().openApp(name)) ToolResult("Opened " + name + ".")
            else ToolResult("The app could not be opened.", true)
        })
    }
}
