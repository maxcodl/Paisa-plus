package com.paisaplus.compose.work

import com.paisaplus.compose.str

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.paisaplus.compose.MainActivity
import com.paisaplus.compose.R
import com.paisaplus.compose.Routes
import com.paisaplus.compose.data.AutoPoster
import com.paisaplus.compose.data.BackupManager
import com.paisaplus.compose.data.PaisaDatabase
import com.paisaplus.compose.data.SettingsStore
import com.paisaplus.compose.messages.AutoAddNotice
import com.paisaplus.compose.messages.MessageInboxRepository
import com.paisaplus.compose.messages.ScanLog
import com.paisaplus.compose.messages.scanSmsHistory
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** Posts due loan installments + recurring occurrences, then reschedules reminders. */
@HiltWorker
class AutoPostWorker @AssistedInject constructor(
    @Assisted ctx: Context,
    @Assisted params: WorkerParameters,
    private val poster: AutoPoster,
    private val db: PaisaDatabase,
) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        if (poster.run() > 0) com.paisaplus.compose.widget.BalanceWidget.refresh(applicationContext)
        Reminders.reschedule(applicationContext, db)
        Reminders.overdue(applicationContext, db)
        return Result.success()
    }
}

/** Daily copy into the user-picked folder; retries later if the folder is unavailable. */
@HiltWorker
class AutoBackupWorker @AssistedInject constructor(
    @Assisted ctx: Context,
    @Assisted params: WorkerParameters,
    private val backup: BackupManager,
) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result =
        runCatching { backup.autoBackup() }.fold({ Result.success() }, { if (runAttemptCount < 3) Result.retry() else Result.failure() })
}

/** Once a day: reads the last two days of SMS again, so an alert missed live (no notification, access off) is still found. */
@HiltWorker
class SmsCheckWorker @AssistedInject constructor(
    @Assisted ctx: Context,
    @Assisted params: WorkerParameters,
    private val inbox: MessageInboxRepository,
    private val settings: SettingsStore,
) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val prefs = settings.messages.first()
        if (!prefs.sms || !prefs.dailyCheck || ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) return Result.success()
        if (ScanLog.running) return Result.retry()
        val (added, review) = inbox.scanSmsHistory(applicationContext, 2)
        if (added > 0) com.paisaplus.compose.widget.BalanceWidget.refresh(applicationContext)
        if (added + review > 0) AutoAddNotice.showCheck(applicationContext, added, review)
        return Result.success()
    }
}

object SmsCheck {
    /** KEEP at app start; after a new time is picked, [replace] starts the schedule over. */
    fun schedule(ctx: Context, minuteOfDay: Int, replace: Boolean = false) {
        val now = java.time.LocalDateTime.now()
        val today = now.toLocalDate().atTime(minuteOfDay / 60, minuteOfDay % 60)
        val at = if (today.isAfter(now)) today else today.plusDays(1)
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            "sms-check-daily", if (replace) ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE else ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SmsCheckWorker>(1, TimeUnit.DAYS).setInitialDelay(Duration.between(now, at)).build(),
        )
    }
}

/** recurring_service.dart reschedule: one pending notification per remind rule, 9:00 on its next date. */
class ReminderWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        Reminders.show(applicationContext, inputData.getLong("id", 0), inputData.getString("name").orEmpty(), inputData.getString("amount").orEmpty(), inputData.getString("text"), inputData.getString("route"))
        return Result.success()
    }
}

object AutoPost {
    /** Daily job plus a run now (app start). KEEP: a run already queued/running isn't duplicated. */
    fun schedule(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        wm.enqueueUniquePeriodicWork("autopost-daily", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<AutoPostWorker>(1, TimeUnit.DAYS).build())
        runNow(ctx)
    }

    fun runNow(ctx: Context) {
        WorkManager.getInstance(ctx).enqueueUniqueWork("autopost-now", ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<AutoPostWorker>().build())
    }
}

object AutoBackup {
    /** Daily; the worker is a no-op until a folder is chosen. */
    fun schedule(ctx: Context) = WorkManager.getInstance(ctx)
        .enqueueUniquePeriodicWork("autobackup-daily", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<AutoBackupWorker>(1, TimeUnit.DAYS).build())

    fun runNow(ctx: Context) = WorkManager.getInstance(ctx)
        .enqueueUniqueWork("autobackup-now", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<AutoBackupWorker>().build())
}

object Reminders {
    private const val TAG = "remind"
    private const val CHANNEL = "recurring"

    suspend fun reschedule(ctx: Context, db: PaisaDatabase) {
        val wm = WorkManager.getInstance(ctx)
        wm.cancelAllWorkByTag(TAG)
        val zone = ZoneId.systemDefault()
        val now = Instant.now()
        db.recurring().list().filter { it.remind }.forEach { r ->
            val at = Instant.ofEpochMilli(r.next).atZone(zone).toLocalDate().atTime(9, 0).atZone(zone).toInstant()
            if (at.isBefore(now)) return@forEach
            wm.enqueueUniqueWork(
                "remind-${r.id}",
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<ReminderWorker>()
                    .addTag(TAG)
                    .setInitialDelay(Duration.between(now, at))
                    .setInputData(workDataOf("id" to r.id, "name" to r.name, "amount" to r.amount.toString()))
                    .build(),
            )
        }
        dues(wm, db, zone, now)
    }

    /** Credit-card bills (real statement if entered, else estimate) and standalone loans: [remindDays] before and on the due day, 9:00. */
    private suspend fun dues(wm: WorkManager, db: PaisaDatabase, zone: ZoneId, now: Instant) {
        val today = java.time.LocalDate.now(zone)
        val accounts = db.accounts().list()
        val expenses = db.expenses().list()
        val loans = db.loans().list()
        val statements = db.statements().list()
        fun fmt(v: Double) = java.text.NumberFormat.getInstance().apply { maximumFractionDigits = 0 }.format(v)
        fun queue(key: String, id: Long, name: String, amount: Double, on: java.time.LocalDate, daysLeft: Int, route: String) {
            val at = on.atTime(9, 0).atZone(zone).toInstant()
            if (at.isBefore(now)) return
            val text = if (daysLeft <= 0) str(R.string.x_due_today, fmt(amount)) else str(R.string.x_due_in_n_days, fmt(amount), daysLeft)
            wm.enqueueUniqueWork(
                "remind-$key-$on", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<ReminderWorker>().addTag(TAG).setInitialDelay(Duration.between(now, at))
                    .setInputData(workDataOf("id" to id, "name" to name, "amount" to amount.toString(), "text" to text, "route" to route)).build(),
            )
        }
        val cards = accounts.filter { it.cardType == com.paisaplus.compose.data.CardType.CREDIT }
        cards.forEach { c ->
            val b = com.paisaplus.compose.data.nextBill(c, expenses, loans, today, zone, statements, accounts) ?: return@forEach
            val due = b.due ?: return@forEach
            if (b.total <= 0 || b.minPaid) return@forEach
            val id = 1_000_000L + c.id
            queue("card${c.id}", id, c.name, b.total, due, 0, "statement/${c.id}")
            if (c.remindDays > 0) queue("card${c.id}-early", id, c.name, b.total, due.minusDays(c.remindDays.toLong()), c.remindDays, "statement/${c.id}")
        }
        val cardNames = cards.map { it.name.lowercase() }.toSet()
        loans.filter { !it.closed && !it.charged && it.account.lowercase() !in cardNames }.forEach { l ->
            val due = Instant.ofEpochMilli(l.nextDue).atZone(zone).toLocalDate()
            val id = 2_000_000L + l.id
            val name = l.label.ifBlank { l.name }
            queue("loan${l.id}", id, name, l.nextEmi, due, 0, "loan/${l.id}")
            if (l.remindDays > 0) queue("loan${l.id}-early", id, name, l.nextEmi, due.minusDays(l.remindDays.toLong()), l.remindDays, "loan/${l.id}")
        }
    }

    /** Card bills and bank-loan debits that came due in the last few days without a matching payment (checked daily). */
    suspend fun overdue(ctx: Context, db: PaisaDatabase) {
        val zone = ZoneId.systemDefault()
        val today = java.time.LocalDate.now(zone)
        val accounts = db.accounts().list(); val expenses = db.expenses().list(); val loans = db.loans().list()
        fun fmt(v: Double) = java.text.NumberFormat.getInstance().apply { maximumFractionDigits = 0 }.format(v)
        fun day(d: java.time.LocalDate) = d.format(java.time.format.DateTimeFormatter.ofPattern("d MMM"))
        com.paisaplus.compose.data.overdueCards(accounts, expenses, loans, db.statements().list(), today, zone).forEach { (c, b) ->
            show(ctx, 1_500_000L + c.id, c.name, "", str(R.string.overdue_text_x_on_x, fmt(b.total), day(b.due ?: today)), "statement/${c.id}", str(R.string.overdue_title_x, c.name))
        }
        com.paisaplus.compose.data.missedLoans(loans, accounts, expenses, today, zone, db.payeeAlias().list()).forEach { (l, due) ->
            val name = l.label.ifBlank { l.name }
            show(ctx, 2_500_000L + l.id, name, "", str(R.string.overdue_text_x_on_x, fmt(l.nextEmi), day(due)), "loan/${l.id}", str(R.string.overdue_title_x, name))
        }
    }

    fun show(ctx: Context, id: Long, name: String, amount: String, text: String? = null, route: String? = null, title: String? = null) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, str(R.string.recurring_transactions), NotificationManager.IMPORTANCE_HIGH))
        nm.notify(
            id.toInt(),
            NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_paisa)
                .setContentTitle(title ?: str(R.string.upcoming_x, name))
                .setContentText(text ?: str(R.string.x_due_today, amount))
                .setContentIntent(PendingIntent.getActivity(
                    ctx, id.toInt(),
                    Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN, route ?: Routes.RECURRING).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ))
                .setAutoCancel(true)
                .build(),
        )
    }
}

