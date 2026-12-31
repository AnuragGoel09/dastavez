package com.anurag.dastavez.scan

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.WorkManager
import com.anurag.dastavez.DastavezApp
import com.anurag.dastavez.MainActivity
import com.anurag.dastavez.R
import com.anurag.dastavez.core.classify.Categories
import com.anurag.dastavez.core.classify.DocumentKinds
import com.anurag.dastavez.core.classify.ExpiryExtractor
import com.anurag.dastavez.core.classify.OwnerMatcher
import com.anurag.dastavez.core.classify.Ownership
import com.anurag.dastavez.data.DocumentEntity
import com.anurag.dastavez.data.FoundFileEntity
import com.anurag.dastavez.data.suggestion
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Every notification the app sends. Each kind has its own channel, so it can be turned off by itself. */
object Notifications {
    const val PROGRESS_ID = 3
    private const val SAVED_ID = 2
    private const val QUESTION_ID = 1
    private const val EXPIRY_ID = 1000

    private const val PROGRESS = "progress"
    private const val SAVED = "saved"
    private const val QUESTION = "question"
    private const val EXPIRY = "expiry"

    private val blue = Color.parseColor("#2A55D9")
    private val green = Color.parseColor("#0D7A5F")
    private val amber = Color.parseColor("#C77700")
    private val red = Color.parseColor("#B3261E")
    private val reminderDays = listOf(1, 7, 30)

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.deleteNotificationChannel("found") // Used before version 0.4.1.
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(EXPIRY, "Expiry reminders", NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(SAVED, "Papers saved for you", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(QUESTION, "Papers that need your answer", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(PROGRESS, "Scan progress", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
            ),
        )
    }

    fun allowed(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

    // Scan progress

    fun progress(context: Context, progress: ScanProgress?, work: UUID): Notification {
        val known = progress != null && progress.total > 0
        return builder(context, PROGRESS, R.drawable.ic_type_scan, blue)
            .setContentTitle(if (progress?.sorting == true) "Sorting what was found" else "Checking your files")
            .setContentText(if (known) "${progress!!.done} of ${progress.total} done" else "Looking for files…")
            .setProgress(progress?.total ?: 0, progress?.done ?: 0, !known)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
            .setContentIntent(open(context, 3) { putExtra(MainActivity.OPEN_FOUND, true) })
            .addAction(0, "Stop", WorkManager.getInstance(context).createCancelPendingIntent(work))
            .build()
    }

    fun updateProgress(context: Context, progress: ScanProgress, work: UUID) = show(context, PROGRESS_ID, progress(context, progress, work))

    fun clearProgress(context: Context) = NotificationManagerCompat.from(context).cancel(PROGRESS_ID)

    // Scan results

    fun finished(context: Context, summary: ScanSummary, byUser: Boolean) {
        if (summary.saved.isNotEmpty()) saved(context, summary.saved)
        val single = summary.toCheck.singleOrNull()
        when {
            // Many new questions at once are easier to answer in the app.
            single != null -> question(context, single)
            summary.toCheck.isNotEmpty() -> questions(context, summary.toCheck)
            byUser && summary.saved.isEmpty() -> show(
                context, SAVED_ID,
                builder(context, SAVED, R.drawable.ic_type_saved, green).setContentTitle("Scan finished")
                    .setContentText("No new papers were found.")
                    .setContentIntent(open(context, 2) { putExtra(MainActivity.OPEN_FOUND, true) }).build(),
            )
        }
    }

    private fun saved(context: Context, documents: List<DocumentEntity>) {
        val one = documents.singleOrNull()
        val lines = NotificationCompat.InboxStyle()
        documents.take(6).forEach { lines.addLine("${it.title}  ·  ${it.category}") }
        if (documents.size > 6) lines.setSummaryText("and ${documents.size - 6} more")
        val notification = builder(context, SAVED, if (one != null) iconOf(one.type, one.category) else R.drawable.ic_type_saved, green)
            .setContentTitle(if (one != null) "${one.title} saved" else "${documents.size} papers saved for you")
            .setContentText(if (one != null) "It is in ${one.category} now." else documents.joinToString(", ") { it.title })
            .setNumber(documents.size)
            .setContentIntent(open(context, 2) { putExtra(MainActivity.OPEN_FOUND, true) })
            .addAction(secure(0, "Undo", NotificationActions.undo(context, documents.map { it.id }, SAVED_ID)))
        if (one == null) notification.setStyle(lines)
        else notification.addAction(0, "Open", open(context, 4) { putExtra(MainActivity.OPEN_DOCUMENT, one.id) })
        show(context, SAVED_ID, notification.build())
    }

    private fun question(context: Context, file: FoundFileEntity) {
        val profile = (context.applicationContext as DastavezApp).container.settings.profile
        val owner = file.suggestion()?.let { OwnerMatcher.check(it, file.text, profile) }
        val text = when {
            file.alternative.isNotBlank() -> "Is it ${file.type} or ${file.alternative}?"
            owner == Ownership.OTHER_VEHICLE -> "Its vehicle number is not one of yours."
            owner == Ownership.NO_VEHICLE_NUMBER -> "Which vehicle is it for?"
            owner == Ownership.NAME_NOT_FOUND -> "Your name was not found on it. Is it yours?"
            else -> "Is this right?"
        }
        val look = open(context, 1) { putExtra(MainActivity.OPEN_FILE, file.path) }
        show(
            context, QUESTION_ID,
            builder(context, QUESTION, iconOf(file.type, file.category), blue)
                .setContentTitle("New: ${file.title}").setContentText(text)
                .setContentIntent(look)
                .addAction(0, "Look and decide", look)
                .addAction(secure(0, "Not mine", NotificationActions.ignore(context, file.path, QUESTION_ID)))
                .build(),
        )
    }

    private fun questions(context: Context, files: List<FoundFileEntity>) {
        val lines = NotificationCompat.InboxStyle()
        files.take(6).forEach { lines.addLine(it.title) }
        if (files.size > 6) lines.setSummaryText("and ${files.size - 6} more")
        show(
            context, QUESTION_ID,
            builder(context, QUESTION, R.drawable.ic_type_scan, blue)
                .setContentTitle("${files.size} papers need your answer")
                .setContentText("Tap to look at them and decide.")
                .setStyle(lines).setNumber(files.size)
                .setContentIntent(open(context, 5) { putExtra(MainActivity.OPEN_FOUND, true) })
                .build(),
        )
    }

    // Expiry

    suspend fun expiring(context: Context) {
        val app = (context.applicationContext as DastavezApp).container
        val today = LocalDate.now().toEpochDay()
        val documents = app.database.documents().getAll()
        // Without a certificate, the PUC date on the RC is the only one there is.
        val fromRc = documents.filter { rc -> rc.type == "RC" && documents.none { it.type == "PUC" && it.vehicleNumber == rc.vehicleNumber } }.mapNotNull { rc ->
            ExpiryExtractor.pucOnRc(rc.text)?.let { rc.copy(title = "${rc.category} PUC", type = "PUC", expiryEpochDay = it.toEpochDay()) }
        }
        (documents + fromRc).forEach { document ->
            val expiry = document.expiryEpochDay ?: return@forEach
            // Last year's insurance needs no reminder once a newer one is saved.
            if (documents.any { it.isRenewalOf(document) }) return@forEach
            val left = expiry - today
            val step = reminderDays.firstOrNull { left in 0..it.toLong() } ?: return@forEach
            if (step >= app.settings.remindedDays(document.id, expiry)) return@forEach
            val date = when (left) { 0L -> "today"; 1L -> "tomorrow"; else -> "in $left days" }
            val tap = open(context, EXPIRY_ID + document.id.toInt()) { putExtra(MainActivity.OPEN_DOCUMENT, document.id) }
            val color = if (left <= 7) red else amber
            show(
                context, EXPIRY_ID + document.id.toInt(),
                builder(context, EXPIRY, iconOf(document.type, document.category), color)
                    .setContentTitle("${document.title} expires $date")
                    .setContentText("Valid till ${LocalDate.ofEpochDay(expiry).format(DateTimeFormatter.ofPattern("d MMM yyyy"))}. Renew it, then save the new one.")
                    .setCategory(NotificationCompat.CATEGORY_REMINDER)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setContentIntent(tap).addAction(0, "Open", tap)
                    .build(),
            )
            app.settings.setReminded(document.id, expiry, step)
        }
    }

    private fun DocumentEntity.isRenewalOf(old: DocumentEntity) =
        id != old.id && type.isNotBlank() && type == old.type && category == old.category && vehicleNumber == old.vehicleNumber &&
            (expiryEpochDay ?: 0L) > (old.expiryEpochDay ?: 0L)

    // Building blocks

    private fun builder(context: Context, channel: String, @DrawableRes icon: Int, color: Int) =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setLargeIcon(tile(context, icon, color))
            .setColor(color)
            .setAutoCancel(true)
            // A locked phone shows only that Tuck has news, not which paper it is about.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_notification).setColor(color)
                    .setContentTitle("Tuck").setContentText("Unlock to see the details.").build(),
            )

    /** Changing papers from a locked phone needs an unlock first. */
    private fun secure(@DrawableRes icon: Int, title: String, intent: PendingIntent) =
        NotificationCompat.Action.Builder(icon, title, intent).setAuthenticationRequired(true).build()

    private fun open(context: Context, request: Int, extras: Intent.() -> Unit): PendingIntent = PendingIntent.getActivity(
        context, request, Intent(context, MainActivity::class.java).apply(extras),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    @DrawableRes
    private fun iconOf(type: String, category: String): Int = when (type) {
        DocumentKinds.INSURANCE, "Health Insurance", "Life Insurance" -> R.drawable.ic_type_insurance
        DocumentKinds.PUC -> R.drawable.ic_type_puc
        else -> when (category) {
            Categories.BIKE -> R.drawable.ic_type_bike
            Categories.CAR -> R.drawable.ic_type_car
            Categories.EDUCATION -> R.drawable.ic_type_education
            Categories.IDENTITY -> R.drawable.ic_type_identity
            Categories.HOUSE -> R.drawable.ic_type_house
            Categories.WORK -> R.drawable.ic_type_work
            Categories.FINANCE, Categories.BILLS -> R.drawable.ic_type_finance
            else -> R.drawable.ic_type_document
        }
    }

    /** A white icon on a coloured rounded tile, like the icons inside the app. */
    private fun tile(context: Context, @DrawableRes icon: Int, color: Int): Bitmap {
        val size = (48 * context.resources.displayMetrics.density).toInt()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        canvas.drawRoundRect(0f, 0f, size.toFloat(), size.toFloat(), size * 0.3f, size * 0.3f, paint)
        val inset = (size * 0.24f).toInt()
        ContextCompat.getDrawable(context, icon)?.apply {
            setBounds(inset, inset, size - inset, size - inset)
            draw(canvas)
        }
        return bitmap
    }

    private fun show(context: Context, id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        NotificationManagerCompat.from(context).notify(id, notification)
    }
}

/** Handles the Undo and Not mine buttons without opening the app. Other apps cannot call it. */
class NotificationActions : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val repository = (context.applicationContext as DastavezApp).container.repository
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    UNDO -> repository.undoAutoSave(intent.getLongArrayExtra(IDS)?.toSet().orEmpty())
                    IGNORE -> intent.getStringExtra(PATH)?.let { repository.ignore(listOf(it)) }
                }
                NotificationManagerCompat.from(context).cancel(intent.getIntExtra(NOTIFICATION, 0))
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val UNDO = "com.anurag.dastavez.UNDO"
        private const val IGNORE = "com.anurag.dastavez.IGNORE"
        private const val IDS = "ids"
        private const val PATH = "path"
        private const val NOTIFICATION = "notification"

        fun undo(context: Context, ids: List<Long>, notification: Int) =
            pending(context, notification, Intent(context, NotificationActions::class.java).setAction(UNDO).putExtra(IDS, ids.toLongArray()))

        fun ignore(context: Context, path: String, notification: Int) =
            pending(context, notification, Intent(context, NotificationActions::class.java).setAction(IGNORE).putExtra(PATH, path))

        private fun pending(context: Context, notification: Int, intent: Intent): PendingIntent = PendingIntent.getBroadcast(
            context, notification, intent.putExtra(NOTIFICATION, notification), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
