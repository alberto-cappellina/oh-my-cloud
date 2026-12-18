package app.nimbus

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** Minutes until precipitation starts, if it starts 15–30 min from now (dry now). Wider is too early to trust,
 *  narrower is missed: the worker runs about every 15 minutes. */
fun rainAlertMinutes(p: List<Double>, threshold: Double = 0.02): Int? {
    val first = p.indexOfFirst { it >= threshold }
    return if (first in 1..2) first * 15 else null
}

private const val WORK = "rain-alerts"
private const val CHANNEL = "rain"
private const val QUIET_MS = 90 * 60 * 1000L // one alert per rain event: it would match again 15 min later

fun Context.rainAlertsOn() = getSharedPreferences("nimbus", 0).getBoolean("rain_alerts", false)

fun Context.setRainAlerts(on: Boolean) {
    getSharedPreferences("nimbus", 0).edit().putBoolean("rain_alerts", on).apply()
    val wm = WorkManager.getInstance(this)
    if (!on) { wm.cancelUniqueWork(WORK); return }
    val req = PeriodicWorkRequestBuilder<RainWorker>(15, TimeUnit.MINUTES)
        .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED)).build()
    wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
}

class RainWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        // shortcut: "Current location" uses the coordinates of the last fix in the app, not a fresh one; add a background location lookup if users travel
        val place = ctx.savedPlace() ?: return Result.success()
        val prefs = ctx.getSharedPreferences("nimbus", 0)
        if (System.currentTimeMillis() - prefs.getLong("last_alert", 0) < QUIET_MS) return Result.success()
        val p = runCatching { withContext(Dispatchers.IO) { fetchForecast(place) } }.getOrNull()?.precip15
            ?: return Result.success() // next run retries anyway
        rainAlertMinutes(p) ?: return Result.success()
        if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return Result.success()

        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.rain_channel), NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        nm.notify(1, NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_rain)
            .setContentTitle(place.name)
            .setContentText(precipSummary(p, { id, args -> ctx.getString(id, *args) }))
            .setContentIntent(open).setAutoCancel(true).build())
        prefs.edit().putLong("last_alert", System.currentTimeMillis()).apply()
        return Result.success()
    }
}
