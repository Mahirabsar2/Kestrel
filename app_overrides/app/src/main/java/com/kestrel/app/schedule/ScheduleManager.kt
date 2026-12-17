package com.kestrel.app.schedule

import android.content.Context
import androidx.work.WorkManager
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.workDataOf
import com.kestrel.app.KestrelApplication
import com.kestrel.app.data.ScheduleEntity
import com.kestrel.app.provider.ProviderSettingsStore
import com.kestrel.app.workspace.WorkspaceStore
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.UUID
import java.util.concurrent.TimeUnit

class ScheduleManager(private val context: Context) {
    private val app = context.applicationContext as KestrelApplication
    private val dao = app.database.generic()
    private val providerStore = ProviderSettingsStore(context)
    private val workspaceStore = WorkspaceStore(context)
    private val prefs = context.getSharedPreferences("kestrel_schedule_status", Context.MODE_PRIVATE)

    suspend fun all(): List<ScheduleEntity> = dao.schedules()

    suspend fun create(name: String, prompt: String, time: String, cadence: String): ScheduleEntity {
        require(name.isNotBlank()) { "Enter a schedule name." }
        require(prompt.isNotBlank()) { "Enter a prompt for this scheduled plan." }
        require(cadence == "daily" || cadence == "weekly") { "Choose daily or weekly." }
        val localTime = runCatching { LocalTime.parse(time) }.getOrElse {
            throw IllegalArgumentException("Enter a valid 24-hour time such as 08:30.")
        }
        val now = ZonedDateTime.now()
        var next = now.withHour(localTime.hour).withMinute(localTime.minute).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        if (cadence == "weekly") {
            while (next.isBefore(now.plusDays(1))) next = next.plusWeeks(1)
        }
        val provider = providerStore.active()
        val workspace = workspaceStore.current()
        val schedule = ScheduleEntity(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            prompt = prompt.trim(),
            workspaceId = workspace?.id,
            model = provider?.model,
            cadence = cadence,
            enabled = true,
            nextRunAt = next.toInstant().toEpochMilli()
        )
        dao.insertSchedule(schedule)
        ScheduledRunWorker.enqueue(context, schedule.id, schedule.nextRunAt!!)
        return schedule
    }

    suspend fun setEnabled(id: String, enabled: Boolean) {
        val item = dao.schedules().firstOrNull { it.id == id } ?: return
        val changed = item.copy(enabled = enabled)
        dao.insertSchedule(changed)
        if (enabled) {
            val next = changed.nextRunAt ?: System.currentTimeMillis()
            ScheduledRunWorker.enqueue(context, id, next)
        } else {
            WorkManager.getInstance(context).cancelUniqueWork("kestrel-schedule-$id")
        }
    }

    suspend fun runNow(id: String) {
        require(dao.schedules().any { it.id == id }) { "That schedule no longer exists." }
        val request = OneTimeWorkRequestBuilder<ScheduledRunWorker>()
            .setInputData(workDataOf(ScheduledRunWorker.KEY_SCHEDULE_ID to id))
            .build()
        WorkManager.getInstance(context).enqueue(request)
    }

    suspend fun delete(id: String) {
        dao.deleteSchedule(id)
        WorkManager.getInstance(context).cancelUniqueWork("kestrel-schedule-$id")
        prefs.edit().remove("last_run_$id").remove("last_result_$id").apply()
    }

    fun lastRun(id: String): String? = prefs.getString("last_run_$id", null)
    fun lastResult(id: String): String? = prefs.getString("last_result_$id", null)

    fun recordResult(id: String, result: String) {
        prefs.edit()
            .putString("last_run_$id", ZonedDateTime.now().toString())
            .putString("last_result_$id", result.take(3000))
            .apply()
    }
}
