package com.paisaplus.compose.messages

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
import com.paisaplus.compose.MainActivity
import com.paisaplus.compose.R
import com.paisaplus.compose.data.ExpenseEntity
import com.paisaplus.compose.data.Money
import com.paisaplus.compose.data.TransactionType
import com.paisaplus.compose.str

/** "Added ₹250 · Swiggy" after an alert was posted without review, so nothing is added silently. */
object AutoAddNotice {
    const val CHANNEL = "transactions"

    /**
     * Tapping it opens transaction [e] in the editor. [ask]: buttons for what the alert didn't say.
     * [answered]: shown again after a button was tapped, silently; with nothing left to ask it goes away by itself.
     */
    fun show(ctx: Context, e: ExpenseEntity, account: String, category: String, ask: QuickTag?, answered: Boolean = false) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, str(R.string.auto_added_transactions), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            ctx, e.id.toInt(),
            Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN, "tx/${e.id}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = str(if (e.type == TransactionType.INCOME) R.string.auto_added_income_x else R.string.auto_added_expense_x, Money.format(e.amount), e.name)
        val question = when (ask) {
            is QuickTag.Category -> str(R.string.which_category)
            is QuickTag.App -> str(R.string.paid_with_which_app)
            null -> null
        }
        val text = listOfNotNull(account, category.takeIf { ask !is QuickTag.Category }, question).joinToString(" · ")
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_paisa).setContentTitle(title).setContentText(text)
            .setContentIntent(open).setAutoCancel(true).setSilent(answered)
        fun button(label: String, tap: Intent) = b.addAction(0, label, PendingIntent.getBroadcast(ctx, 0, tap, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        when (ask) {
            is QuickTag.Category -> ask.options.forEach { button(it.name, QuickTagReceiver.category(ctx, e.id, it)) }
            is QuickTag.App -> ask.options.forEach { button(it.label, QuickTagReceiver.app(ctx, e.id, it)) }
            null -> if (answered) b.setTimeoutAfter(4_000)
        }
        nm.notify(TAG, e.id.toInt(), b.build())
    }

    /** The transaction is gone: so is its notification. */
    fun cancel(ctx: Context, id: Long) = ctx.getSystemService(NotificationManager::class.java).cancel(TAG, id.toInt())

    /** What the daily SMS check found; tapping it opens Review. */
    fun showCheck(ctx: Context, added: Int, review: Int) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, str(R.string.auto_added_transactions), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            ctx, CHECK_ID,
            Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN, com.paisaplus.compose.Routes.PAYMENTS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        nm.notify(CHECK_ID, NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_paisa).setContentTitle(str(R.string.daily_check)).setContentText(str(R.string.daily_check_found_x, added, review))
            .setContentIntent(open).setAutoCancel(true).build())
    }

    /** Keeps transaction ids apart from other notifications' ids. */
    private const val TAG = "added"
    private const val CHECK_ID = 3_000_001
}
