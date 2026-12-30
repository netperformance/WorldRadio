package de.worldradio.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

enum class UpdateResult { OK, MISSING, FAILED }

object Updater {
    /** Anhang des neuesten Releases. So wächst das Repository nicht mit jeder Liste. */
    const val URL_LIST = "https://github.com/netperformance/WorldRadio/releases/latest/download/${Catalog.FILE}"
    private const val MAX_BYTES = 30_000_000

    suspend fun run(app: App, address: String = URL_LIST): UpdateResult = withContext(Dispatchers.IO) {
        try {
            val c = URL(address).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "WorldRadio")
            val file = File(app.filesDir, Catalog.FILE)
            val etag = app.store.now.etag
            if (etag.isNotEmpty() && file.exists()) c.setRequestProperty("If-None-Match", etag)
            try {
                when (c.responseCode) {
                    304 -> done(app, etag)
                    404 -> UpdateResult.MISSING
                    200 -> {
                        val temp = File(app.filesDir, Catalog.FILE + ".neu")
                        c.inputStream.use { i ->
                            temp.outputStream().use { o ->
                                val buffer = ByteArray(64 * 1024)
                                var total = 0
                                while (true) {
                                    val n = i.read(buffer)
                                    if (n < 0) break
                                    total += n
                                    if (total > MAX_BYTES) throw IOException("Datei zu groß")
                                    o.write(buffer, 0, n)
                                }
                            }
                        }
                        val fresh = Catalog.parse(temp.inputStream()) // erst prüfen, dann übernehmen
                        val old = app.base.value // ohne die eigenen Listen
                        if (old != null && fresh.stations.size < old.stations.size / 3) throw IOException("Liste unvollständig")
                        if (!temp.renameTo(file)) throw IOException("Nicht gespeichert")
                        if (old == null || fresh.date >= old.date) {
                            app.take(fresh)
                            if (old != null) tellOutages(app, old, app.catalog.value ?: fresh)
                        }
                        done(app, c.getHeaderField("ETag").orEmpty())
                    }
                    else -> UpdateResult.FAILED
                }
            } finally {
                c.disconnect()
            }
        } catch (e: IOException) {
            UpdateResult.FAILED
        }
    }

    private fun done(app: App, etag: String): UpdateResult {
        app.store.edit { it.copy(lastUpdate = System.currentTimeMillis(), etag = etag) }
        return UpdateResult.OK
    }

    private fun tellOutages(app: App, old: Catalog, fresh: Catalog) {
        val saved = app.store.now
        if (!saved.tellOutage) return
        val gone = saved.playlists.flatMap { it.stations }.distinctBy { it.url }
            .filter { it.url in old.byUrl && it.url !in fresh.byUrl }
        if (gone.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 33 &&
            app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("ausfall", app.text(R.string.outage), NotificationManager.IMPORTANCE_LOW))
        val text = app.text(R.string.outage_note, gone.joinToString { it.name })
        val open = PendingIntent.getActivity(app, 1, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        manager.notify(7, NotificationCompat.Builder(app, "ausfall").setSmallIcon(R.drawable.ic_radio)
            .setContentTitle(app.text(R.string.app_name)).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open).setAutoCancel(true).build())
    }
}

class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext.app
        if (app.base.value == null) withContext(Dispatchers.IO) { app.take(Catalog.load(app)) }
        return if (Updater.run(app) == UpdateResult.FAILED && runAttemptCount < 3) Result.retry() else Result.success()
    }

    companion object {
        fun schedule(context: Context, days: Int, wifiOnly: Boolean) {
            val manager = WorkManager.getInstance(context)
            if (days == 0) { manager.cancelUniqueWork("liste"); return }
            val net = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
            manager.enqueueUniquePeriodicWork("liste", ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<UpdateWorker>(days.toLong(), TimeUnit.DAYS)
                    .setConstraints(Constraints(requiredNetworkType = net)).build())
        }
    }
}
