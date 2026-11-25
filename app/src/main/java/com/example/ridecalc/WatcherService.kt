package com.example.ridecalc

import android.app.NotificationManager
import android.app.Service
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Watches the gallery for a screenshot the USER just took, reads fare + distances from it with
 * on-device OCR and updates the app's single notification. It never touches the inDrive app:
 * no accessibility service, no overlay, no screen capture, no internet permission.
 */
class WatcherService : Service() {

    private data class Candidate(val id: Long, val name: String, val data: String?)

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    // Touched only from the worker thread.
    private val seen = LinkedHashSet<Long>()
    private var retries = 0

    private var observer: ContentObserver? = null
    private val checkRunnable = Runnable { runOnWorker { safeScan() } }
    private val revertRunnable = Runnable { postIdle(IDLE_TEXT) }

    /** Safe to call after the service started shutting down (Stop pressed mid-OCR). */
    private fun runOnWorker(block: () -> Unit) {
        try {
            if (!worker.isShutdown) worker.execute { block() }
        } catch (e: RejectedExecutionException) {
            // service is stopping; drop the work
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onCreate() {
        super.onCreate()
        Notifs.createChannels(this)
        try {
            val n = Notifs.idle(this, IDLE_TEXT)
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(Notifs.ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(Notifs.ID, n)
            }
        } catch (e: Exception) {
            stopSelf()
            return
        }
        if (!Auth.isActive(this)) {
            stopSelf()
            return
        }
        val obs = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) {
                scheduleCheck(CHECK_DELAY_MS)
            }
        }
        contentResolver.registerContentObserver(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, obs
        )
        observer = obs
        running = true
        // Load the OCR model now so the first real screenshot isn't slow.
        runOnWorker { warmUp() }
    }

    private fun warmUp() {
        try {
            val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            recognizer.process(InputImage.fromBitmap(bmp, 0))
                .addOnCompleteListener { bmp.recycle() }
        } catch (e: Exception) {
            // warm-up is optional
        }
    }

    override fun onDestroy() {
        observer?.let { contentResolver.unregisterContentObserver(it) }
        main.removeCallbacksAndMessages(null)
        running = false
        try {
            recognizer.close()
        } catch (e: Exception) {
            // ignore: closing during shutdown
        }
        worker.shutdown()
        super.onDestroy()
    }

    // ---- finding the screenshot ---------------------------------------------------------------

    private fun scheduleCheck(delayMs: Long) {
        main.removeCallbacks(checkRunnable)
        main.postDelayed(checkRunnable, delayMs)
    }

    private fun safeScan() {
        try {
            scanRecent()
        } catch (e: SecurityException) {
            postNotice("Photos permission missing", "Open Ride Calc > Home and allow photos.")
        } catch (e: Exception) {
            postNotice("Ride Calc error", e.javaClass.simpleName)
        }
    }

    private fun scanRecent() {
        val nowSec = System.currentTimeMillis() / 1000
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.RELATIVE_PATH,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.SIZE,
            MediaStore.Images.Media.DATA
        )
        val selection = "${MediaStore.Images.Media.DATE_ADDED} >= ?"
        val args = arrayOf((nowSec - ScreenshotGuard.READ_MAX_AGE_SECONDS - 5).toString())
        val order = "${MediaStore.Images.Media.DATE_ADDED} DESC"

        var found: Candidate? = null
        contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, selection, args, order
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                if (id in seen) continue
                val name: String? = c.getString(1)
                val rel: String? = c.getString(2)
                val added = c.getLong(3)
                val size = c.getLong(4)
                val data: String? = c.getString(5)
                if (name != null &&
                    ScreenshotGuard.isRecentScreenshot(name, rel, nowSec - added, size)
                ) {
                    found = Candidate(id, name, data)
                    break
                }
            }
        }
        val target = found ?: return
        seen.add(target.id)
        while (seen.size > 200) seen.remove(seen.first())
        processImage(target)
    }

    // ---- reading it ---------------------------------------------------------------------------

    private fun processImage(t: Candidate) {
        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, t.id)
        val bmp: Bitmap? = try {
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        } catch (e: Exception) {
            null
        }
        if (bmp == null) {
            // File may still be being written. Try again a few times.
            seen.remove(t.id)
            if (retries < 6) {
                retries++
                scheduleCheck(RETRY_DELAY_MS)
            } else {
                retries = 0
                postNotice("Couldn't open the screenshot", "Take it again.")
            }
            return
        }
        retries = 0
        val height = bmp.height
        val width = bmp.width
        try {
            recognizer.process(InputImage.fromBitmap(bmp, 0))
                .addOnSuccessListener { text ->
                    // Listeners run on the main thread; do the work on the worker thread.
                    runOnWorker {
                        try {
                            val lines = toLines(text, 0f, 1f)
                            // The small white-on-colour map bubbles are what ML Kit misses most
                            // often. When only those failed, read the map again, enlarged
                            // (then inverted).
                            val first = RideParser.parse(lines, height, width)
                            if (first != null && RideParser.isMapProblem(first)) {
                                retryMap(t, lines, bmp, height, width, 0)
                            } else {
                                bmp.recycle()
                                finish(t, lines, height, width)
                            }
                        } catch (e: Exception) {
                            bmp.recycle()
                            postNotice("Ride Calc error", e.javaClass.simpleName)
                        }
                    }
                }
                .addOnFailureListener {
                    bmp.recycle()
                    runOnWorker {
                        postNotice("Couldn't read the screenshot", "Text recognition failed. Take it again.")
                    }
                }
                .addOnCompleteListener {
                    // A second screenshot may have arrived while this one was being read.
                    scheduleCheck(100)
                }
        } catch (e: Exception) {
            bmp.recycle()
            postNotice("Ride Calc error", e.javaClass.simpleName)
        }
    }

    private fun toLines(text: com.google.mlkit.vision.text.Text, topPx: Float, scale: Float): List<OcrLine> {
        val out = ArrayList<OcrLine>()
        for (block in text.textBlocks) {
            for (line in block.lines) {
                val b = line.boundingBox ?: continue
                out.add(OcrLine(line.text, topPx + b.centerY() / scale, b.left / scale))
            }
        }
        return out
    }

    /** The map part of the screen, enlarged 2x; variant 1 is also colour-inverted. */
    private fun mapCrop(bmp: Bitmap, height: Int, variant: Int): Bitmap? {
        val top = (height * RETRY_TOP).toInt()
        val h = (height * RETRY_BOTTOM).toInt() - top
        if (h < 50 || top + h > bmp.height) return null
        val crop = Bitmap.createBitmap(bmp, 0, top, bmp.width, h)
        val big = Bitmap.createScaledBitmap(crop, bmp.width * 2, h * 2, true)
        if (big !== crop) crop.recycle()
        if (variant == 0) return big
        val out = Bitmap.createBitmap(big.width, big.height, Bitmap.Config.ARGB_8888)
        val paint = Paint()
        paint.colorFilter = ColorMatrixColorFilter(
            ColorMatrix(
                floatArrayOf(
                    -1f, 0f, 0f, 0f, 255f,
                    0f, -1f, 0f, 0f, 255f,
                    0f, 0f, -1f, 0f, 255f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        Canvas(out).drawBitmap(big, 0f, 0f, paint)
        big.recycle()
        return out
    }

    /** Runs on the worker thread. Takes ownership of bmp (always recycled before returning). */
    private fun retryMap(
        t: Candidate, lines: List<OcrLine>, bmp: Bitmap, height: Int, width: Int, variant: Int
    ) {
        val crop: Bitmap? = try {
            mapCrop(bmp, height, variant)
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
        if (crop == null) {
            bmp.recycle()
            finish(t, lines, height, width)
            return
        }
        val topPx = height * RETRY_TOP
        val bottomPx = height * RETRY_BOTTOM
        try {
            recognizer.process(InputImage.fromBitmap(crop, 0))
                .addOnSuccessListener { text ->
                    runOnWorker {
                        try {
                            crop.recycle()
                            val merged = ArrayList<OcrLine>()
                            for (l in lines) if (l.centerY < topPx || l.centerY > bottomPx) merged.add(l)
                            merged.addAll(toLines(text, topPx, 2f))
                            val again = RideParser.parse(merged, height, width)
                            if (again != null && again.problem == null) {
                                bmp.recycle()
                                finish(t, merged, height, width)
                            } else if (variant == 0) {
                                retryMap(t, lines, bmp, height, width, 1)
                            } else {
                                bmp.recycle()
                                finish(t, lines, height, width)
                            }
                        } catch (e: Exception) {
                            bmp.recycle()
                            postNotice("Ride Calc error", e.javaClass.simpleName)
                        }
                    }
                }
                .addOnFailureListener {
                    crop.recycle()
                    bmp.recycle()
                    runOnWorker { finish(t, lines, height, width) }
                }
        } catch (e: Exception) {
            crop.recycle()
            bmp.recycle()
            finish(t, lines, height, width)
        }
    }

    private fun rawDump(lines: List<OcrLine>): String {
        val sb = StringBuilder()
        for (l in lines.sortedBy { it.centerY }) {
            sb.append(l.centerY.toInt()).append(" | ").append(l.text.replace('\n', ' ')).append('\n')
            if (sb.length > 3000) break
        }
        return sb.toString()
    }

    private fun finish(t: Candidate, lines: List<OcrLine>, height: Int, width: Int) {
        val now = System.currentTimeMillis()
        val result = RideParser.parse(lines, height, width)

        if (result == null) {
            // Not a ride request. Keep nothing from it (it could be any private screenshot).
            History.add(this, Entry(now, "not_ride", "Screenshot wasn't a ride request", null, null, null, null))
            postNotice("No ride request found", "That screenshot isn't an inDrive ride request, or the fare wasn't readable.")
            return
        }

        val merged = Prefs.bannerMode(this) == Prefs.BANNER_MERGED
        val comp = if (result.problem == null) Calc.compute(result, Prefs.settings(this)) else null
        if (comp == null) {
            val why = result.problem ?: "can't read the distances"
            History.add(this, Entry(now, "unreadable", why, null, result.price, null, rawDump(lines)))
            postResult(
                Notifs.problem(
                    this, "Couldn't read this request",
                    "$why. Fare NPR ${result.price}. Screenshot kept.", merged
                ),
                merged
            )
            return
        }

        // Deleting is recorded in the app's history only, never in the notification.
        val deleteNote = when (Prefs.deleteMode(this)) {
            Prefs.DELETE_ON ->
                if (deleteExact(t)) "Screenshot deleted" else "Couldn't delete the screenshot"
            Prefs.DELETE_DRY_RUN -> "Dry run: would delete ${t.name}"
            else -> null
        }
        val settings = Prefs.settings(this)
        val verdict: Suggest.Verdict? = try {
            if (Prefs.suggest(this)) Suggest.evaluate(this, result, comp, settings, now) else null
        } catch (e: Exception) {
            null   // advice is optional; never block the Rs/km result
        }
        postResult(
            Notifs.result(this, comp, Prefs.notifOptions(this), settings, merged, verdict),
            merged
        )
        History.add(
            this,
            Entry(
                now, "ok", "Read OK", comp, result.price, deleteNote, rawDump(lines),
                result.destText,
                if (verdict != null) verdict.line + "\n" + verdict.detail else null
            )
        )
        try {
            Stats.recordRide(this, result, now)
        } catch (e: Exception) {
            // learning is optional
        }
    }

    // ---- deleting exactly the screenshot that was just read -----------------------------------

    private fun deleteExact(t: Candidate): Boolean {
        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, t.id)
        val nowSec = System.currentTimeMillis() / 1000

        var name: String? = null
        var rel: String? = null
        var added = 0L
        var size = 0L
        var data: String? = null
        contentResolver.query(
            uri,
            arrayOf(
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.RELATIVE_PATH,
                MediaStore.Images.Media.DATE_ADDED,
                MediaStore.Images.Media.SIZE,
                MediaStore.Images.Media.DATA
            ),
            null, null, null
        )?.use { c ->
            if (c.moveToFirst()) {
                name = c.getString(0)
                rel = c.getString(1)
                added = c.getLong(2)
                size = c.getLong(3)
                data = c.getString(4)
            }
        }

        // Re-check everything on the row as it is right now. Any mismatch = delete nothing.
        if (name != t.name) return false
        if (!ScreenshotGuard.isRecentScreenshot(
                name, rel, nowSec - added, size, ScreenshotGuard.DELETE_MAX_AGE_SECONDS
            )
        ) return false

        try {
            if (contentResolver.delete(uri, null, null) == 1) return true
        } catch (e: Exception) {
            // fall through to the plain-file route (works with All files access)
        }

        val path = data
        if (path != null && ScreenshotGuard.isSafeFilePath(path, name)) {
            val f = File(path)
            if (f.exists() && f.delete()) {
                MediaScannerConnection.scanFile(this, arrayOf(path), null, null)
                return true
            }
        }
        return false
    }

    // ---- the one notification -----------------------------------------------------------------

    private fun nm(): NotificationManager = getSystemService(NotificationManager::class.java)

    /** A visible alert (banner) for anything the user should know about after a screenshot. */
    private fun postNotice(title: String, text: String) {
        val merged = Prefs.bannerMode(this) == Prefs.BANNER_MERGED
        postResult(Notifs.problem(this, title, text, merged), merged)
    }

    private fun postIdle(text: String) {
        main.removeCallbacks(revertRunnable)
        nm().notify(Notifs.ID, Notifs.idle(this, text))
    }

    /**
     * merged: the result replaces the status notification, then it returns to idle after a
     * minute. Otherwise the result is its own alert next to the small status one.
     */
    private fun postResult(n: android.app.Notification, merged: Boolean) {
        main.removeCallbacks(revertRunnable)
        if (merged) {
            nm().notify(Notifs.ID, n)
            main.postDelayed(revertRunnable, REVERT_AFTER_MS)
        } else {
            nm().cancel(Notifs.RESULT_ID)
            nm().notify(Notifs.RESULT_ID, n)
        }
    }

    companion object {
        @Volatile
        var running = false

        private const val IDLE_TEXT = "Watching for screenshots"
        private const val REVERT_AFTER_MS = 60_000L

        // Speed: react 0.2 s after the gallery changes (was 1.2 s), retry quickly if the file
        // is still being written.
        private const val CHECK_DELAY_MS = 200L
        private const val RETRY_DELAY_MS = 500L

        // Map part of the screen re-read when the bubbles weren't found (fractions of height).
        private const val RETRY_TOP = 0.10f
        private const val RETRY_BOTTOM = 0.465f

        fun start(c: Context) {
            c.startForegroundService(Intent(c, WatcherService::class.java))
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, WatcherService::class.java))
        }
    }
}
