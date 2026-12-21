package com.easydev.app.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.easydev.app.data.ServerProfile
import com.easydev.app.network.Api
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

/**
 * Background monitor: while an agent run is in flight (or after the app is
 * backgrounded), polls the server for pending permission requests and for
 * the session finishing, then posts a notification. Bounded to ~12 minutes.
 */
class MonitorWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val url = inputData.getString(KEY_URL) ?: return Result.success()
        val token = inputData.getString(KEY_TOKEN) ?: ""
        val sessionId = inputData.getString(KEY_SESSION) ?: ""
        val title = inputData.getString(KEY_TITLE) ?: "Easy Dev"
        val startUpdated = inputData.getLong(KEY_START_UPDATED, 0L)
        val api = Api(ServerProfile(id = "monitor", name = title, url = url, token = token))

        val notifiedPermissions = mutableSetOf<String>()
        var polls = 0
        while (polls < MAX_POLLS) {
            polls++
            try {
                for (perm in api.pendingPermissions()) {
                    if (notifiedPermissions.add(perm.id)) {
                        Notifications.notify(
                            applicationContext,
                            perm.id.hashCode(),
                            "Easy Dev — permission requested",
                            "${perm.tool} → ${perm.target}",
                        )
                    }
                }
                if (sessionId.isNotBlank()) {
                    val session = api.sessions().firstOrNull { it.id == sessionId }
                    if (session != null && startUpdated > 0 && session.updated > startUpdated &&
                        api.pendingPermissions().isEmpty()
                    ) {
                        // Give the run a moment; if updated stops moving, it finished.
                        delay(8_000)
                        val again = api.sessions().firstOrNull { it.id == sessionId }
                        if (again != null && again.updated == session.updated) {
                            Notifications.notify(
                                applicationContext,
                                sessionId.hashCode(),
                                "Easy Dev — finished",
                                "${again.title} · cost $${"%.4f".format(again.cost)}",
                            )
                            return Result.success()
                        }
                    }
                }
            } catch (e: Exception) {
                // Server unreachable right now; keep polling until the bound.
            }
            delay(POLL_MS)
        }
        return Result.success()
    }

    companion object {
        private const val KEY_URL = "url"
        private const val KEY_TOKEN = "token"
        private const val KEY_SESSION = "session"
        private const val KEY_TITLE = "title"
        private const val KEY_START_UPDATED = "start_updated"
        private const val POLL_MS = 15_000L
        private const val MAX_POLLS = 48 // ~12 minutes

        fun enqueue(context: Context, profile: ServerProfile, sessionId: String?, startUpdated: Long) {
            val request = OneTimeWorkRequestBuilder<MonitorWorker>()
                .setInputData(
                    workDataOf(
                        KEY_URL to profile.url,
                        KEY_TOKEN to profile.token,
                        KEY_SESSION to (sessionId ?: ""),
                        KEY_TITLE to profile.name,
                        KEY_START_UPDATED to startUpdated,
                    )
                )
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                "easydev-monitor-${sessionId ?: "global"}",
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }
}
