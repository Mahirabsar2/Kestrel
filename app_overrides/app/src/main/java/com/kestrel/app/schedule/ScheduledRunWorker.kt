package com.kestrel.app.schedule

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.kestrel.app.KestrelApplication
import com.kestrel.app.MainActivity
import com.kestrel.app.R
import com.kestrel.app.data.ScheduleEntity
import com.kestrel.app.model.ChatMessage
import com.kestrel.app.model.ChatRequest
import com.kestrel.app.model.MessageRole
import com.kestrel.app.provider.ProviderSettingsStore
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.TimeUnit

class ScheduledRunWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? KestrelApplication
            ?: return Result.failure(workDataOf("error" to "Kestrel application database is unavailable."))
        val scheduleId = inputData.getString(KEY_SCHEDULE_ID)
            ?: return Result.failure(workDataOf("error" to "The scheduled task ID is missing."))
        val schedule = runCatching { app.database.generic().schedules().firstOrNull { it.id == scheduleId } }.getOrNull()
            ?: return Result.success()
        if (!schedule.enabled) return Result.success()

        val providerStore = ProviderSettingsStore(applicationContext)
        val savedProvider = providerStore.active()
            ?: return notifyAndReschedule(schedule, "No active model provider is configured. Open Providers and select a model.")
        val modelProvider = runCatching { providerStore.provider(savedProvider) }.getOrElse {
            return notifyAndReschedule(schedule, it.message ?: "The active provider could not be opened. Check its API key.")
        }

        val response = runCatching {
            modelProvider.complete(
                ChatRequest(
                    model = schedule.model?.takeIf { it.isNotBlank() } ?: savedProvider.model,
                    messages = listOf(
                        ChatMessage(
                            MessageRole.SYSTEM,
                            "You are Kestrel running a scheduled Plan-mode task. Do not claim to edit files, call external services, or perform actions. Produce a useful plan or text result only."
                        ),
                        ChatMessage(MessageRole.USER, schedule.prompt)
                    ),
                    maxOutputTokens = 2048,
                    stream = false
                )
            )
        }.getOrElse { error ->
            return notifyAndReschedule(
                schedule,
                error.message ?: "The scheduled provider request failed. Check the connection and provider settings."
            )
        }

        val sessionId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        runCatching {
            app.database.sessions().upsert(
                com.kestrel.app.data.SessionEntity(
                    id = sessionId,
                    workspaceId = schedule.workspaceId,
                    title = schedule.name,
                    createdAt = now,
                    updatedAt = now
                )
            )
            app.database.messages().insert(
                com.kestrel.app.data.MessageEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    role = MessageRole.USER.name,
                    content = schedule.prompt,
                    createdAt = now
                )
            )
            app.database.messages().insert(
                com.kestrel.app.data.MessageEntity(
                    id = UUID.randomUUID().toString(),
                    sessionId = sessionId,
                    role = MessageRole.ASSISTANT.name,
                    content = response.message.content,
                    createdAt = now + 1
                )
            )
        }

        val nextRun = nextRunAt(schedule)
        if (nextRun != null) {
            app.database.generic().insertSchedule(schedule.copy(nextRunAt = nextRun))
            enqueue(applicationContext, schedule.id, nextRun)
        } else {
            app.database.generic().insertSchedule(schedule.copy(enabled = false, nextRunAt = null))
        }
        ScheduleManager(applicationContext).recordResult(schedule.id, response.message.content)
        showNotification(schedule.name, response.message.content)
        return Result.success()
    }

    private suspend fun notifyAndReschedule(schedule: ScheduleEntity, message: String): Result {
        ScheduleManager(applicationContext).recordResult(schedule.id, message)
        showNotification(schedule.name, message)
        val nextRun = nextRunAt(schedule)
        if (nextRun != null) {
            val app = applicationContext as? KestrelApplication
            app?.database?.generic()?.insertSchedule(schedule.copy(nextRunAt = nextRun))
            enqueue(applicationContext, schedule.id, nextRun)
        }
        return Result.success()
    }

    private fun nextRunAt(schedule: ScheduleEntity): Long? {
        val current = schedule.nextRunAt ?: return null
        val calendar = Calendar.getInstance().apply { timeInMillis = current }
        val field = when (schedule.cadence.lowercase()) {
            "daily" -> Calendar.DAY_OF_YEAR
            "weekly" -> Calendar.WEEK_OF_YEAR
            else -> return null
        }
        calendar.add(field, 1)
        while (calendar.timeInMillis <= System.currentTimeMillis()) calendar.add(field, 1)
        return calendar.timeInMillis
    }

    private fun showNotification(title: String, body: String) {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "kestrel_scheduled_runs"
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, "Scheduled Kestrel runs", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val intent = android.content.Intent(applicationContext, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            title.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body.take(180))
            .setStyle(NotificationCompat.BigTextStyle().bigText(body.take(3000)))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(applicationContext).notify(title.hashCode(), notification) }
    }

    companion object {
        const val KEY_SCHEDULE_ID = "schedule_id"

        fun enqueue(context: Context, scheduleId: String, runAt: Long) {
            val delay = (runAt - System.currentTimeMillis()).coerceAtLeast(0L)
            val request = OneTimeWorkRequestBuilder<ScheduledRunWorker>()
                .setInputData(workDataOf(KEY_SCHEDULE_ID to scheduleId))
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "kestrel-schedule-$scheduleId",
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}
