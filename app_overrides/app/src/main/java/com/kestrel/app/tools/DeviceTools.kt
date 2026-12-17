package com.kestrel.app.tools

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import android.net.Uri
import com.kestrel.app.R
import com.kestrel.app.model.RiskLevel
import com.kestrel.app.model.ToolDefinition
import com.kestrel.app.model.ToolResult
import kotlinx.serialization.json.jsonPrimitive

class DeviceTools(private val context: Context) {
    fun register(registry: ToolRegistry) {
        registry.register(Tool(ToolDefinition(
            "get_time", "Read the current local date and time.", RiskLevel.READ
        )) { _, _ -> ToolResult(java.time.ZonedDateTime.now().toString()) })

        registry.register(Tool(ToolDefinition(
            "get_battery", "Read battery percentage and charging state.", RiskLevel.READ
        )) { _, _ ->
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val pct = if (level >= 0 && scale > 0) level * 100 / scale else -1
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            ToolResult("Battery: " + (if (pct >= 0) "$pct%" else "unavailable") + "; charging: " + charging)
        })

        registry.register(Tool(ToolDefinition(
            "get_network_status", "Read network connection type and validated-internet state.", RiskLevel.READ
        )) { _, _ ->
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val caps = manager.activeNetwork?.let(manager::getNetworkCapabilities)
            val type = when {
                caps == null -> "offline"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile data"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "connected"
            }
            ToolResult("Network: $type; validated internet: " +
                (caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true))
        })

        registry.register(Tool(ToolDefinition(
            "get_storage_info", "Read available and total internal app storage.", RiskLevel.READ
        )) { _, _ ->
            val stats = StatFs(context.filesDir.absolutePath)
            ToolResult("Internal storage available: " + stats.availableBytes + " bytes; total: " + stats.totalBytes + " bytes")
        })

        registry.register(Tool(ToolDefinition(
            "read_clipboard", "Read clipboard text. May contain private data; always requires approval.", RiskLevel.EXTERNAL
        )) { _, _ ->
            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = manager.primaryClip
            val value = if (clip != null && clip.itemCount > 0) {
                clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
            } else ""
            ToolResult(value.take(8000).ifBlank { "The clipboard is empty or does not contain text." })
        })

        registry.register(Tool(ToolDefinition(
            "write_clipboard", "Copy text to the device clipboard.",
            RiskLevel.WRITE,
            """{"type":"object","properties":{"text":{"type":"string"}},"required":["text"]}"""
        )) { args, _ ->
            val value = args["text"]?.jsonPrimitive?.content.orEmpty()
            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            manager.setPrimaryClip(android.content.ClipData.newPlainText("Kestrel", value))
            ToolResult("Copied " + value.length + " characters to the clipboard.")
        })

        registry.register(Tool(ToolDefinition(
            "open_url", "Open an HTTP or HTTPS URL in the user's browser. Always requires approval.",
            RiskLevel.EXTERNAL,
            """{"type":"object","properties":{"url":{"type":"string"}},"required":["url"]}"""
        )) { args, _ ->
            val uri = Uri.parse(args["url"]?.jsonPrimitive?.content.orEmpty())
            require(uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank()) {
                "Enter a valid HTTP or HTTPS URL."
            }
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            ToolResult("Opened the URL in the browser.")
        })

        registry.register(Tool(ToolDefinition(
            "share_text", "Open Android's share sheet. The user chooses the destination. Always requires approval.",
            RiskLevel.EXTERNAL,
            """{"type":"object","properties":{"text":{"type":"string"}},"required":["text"]}"""
        )) { args, _ ->
            val value = args["text"]?.jsonPrimitive?.content.orEmpty()
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, value)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(send, "Share with").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            ToolResult("Opened the Android share sheet. The user chooses where to send the text.")
        })

        registry.register(Tool(ToolDefinition(
            "show_notification", "Show a notification from Kestrel.",
            RiskLevel.WRITE,
            """{"type":"object","properties":{"title":{"type":"string"},"body":{"type":"string"}},"required":["title","body"]}"""
        )) { args, _ ->
            val title = args["title"]?.jsonPrimitive?.content.orEmpty().take(120)
            val body = args["body"]?.jsonPrimitive?.content.orEmpty().take(1000)
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = "kestrel_user_notifications"
            if (Build.VERSION.SDK_INT >= 26 && manager.getNotificationChannel(channel) == null) {
                manager.createNotificationChannel(NotificationChannel(
                    channel, "Kestrel", NotificationManager.IMPORTANCE_DEFAULT
                ))
            }
            val notification = if (Build.VERSION.SDK_INT >= 26) {
                android.app.Notification.Builder(context, channel)
            } else {
                @Suppress("DEPRECATION")
                android.app.Notification.Builder(context)
            }.setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(body)
                .build()
            manager.notify((System.currentTimeMillis() and 0x7fffffff).toInt(), notification)
            ToolResult("Notification shown.")
        })
    }
}
