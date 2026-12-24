package com.paisaplus.compose.messages

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.paisaplus.compose.data.CategoryEntity
import com.paisaplus.compose.data.ExpenseEntity
import com.paisaplus.compose.data.UpiApp
import com.paisaplus.compose.data.fallbackCategoryIds
import com.paisaplus.compose.data.missingUpiApp
import com.paisaplus.compose.data.transferIds
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the "Added ₹79" notification still asks about a payment, one thing at a time: its category, then its UPI app. */
sealed interface QuickTag {
    data class Category(val options: List<CategoryEntity>) : QuickTag
    data class App(val options: List<UpiApp>) : QuickTag

    companion object {
        /** Android shows at most three buttons. */
        private const val MAX = 3
        private const val RECENT_MS = 90 * 86_400_000L

        /** Null when nothing is missing, or there is nothing to suggest yet. [selectedApps]: packages ticked in Settings › Sources. */
        fun of(e: ExpenseEntity, categories: List<CategoryEntity>, history: List<ExpenseEntity>, selectedApps: Set<String>): QuickTag? {
            val recent = history.filter { it.id != e.id && it.type == e.type && it.time in e.time - RECENT_MS..e.time }
            val fallback = fallbackCategoryIds(categories)
            if (e.categoryId in fallback) categoriesFor(e, categories, recent, fallback + transferIds(categories)).takeIf { it.isNotEmpty() }?.let { return Category(it) }
            if (e.missingUpiApp) appsFor(recent, selectedApps).takeIf { it.isNotEmpty() }?.let { return App(it) }
            return null
        }

        /** Your most used lately; payments of a similar amount (half to double) count three times, so a small fare suggests what small payments usually are. */
        private fun categoriesFor(e: ExpenseEntity, categories: List<CategoryEntity>, recent: List<ExpenseEntity>, skip: Set<Long>): List<CategoryEntity> {
            val score = recent.groupBy { it.categoryId }.mapValues { (_, list) -> list.sumOf { if (it.amount in e.amount / 2..e.amount * 2) 3L else 1L } }
            return categories.filter { it.id !in skip && it.id in score }.sortedByDescending { score.getValue(it.id) }.take(MAX)
        }

        /** The apps you pay with, most used first, and those ticked in Settings. */
        private fun appsFor(recent: List<ExpenseEntity>, selectedApps: Set<String>): List<UpiApp> {
            val used = recent.mapNotNull { it.upiApp }.groupingBy { it }.eachCount()
            val ticked = AutoAdd.upiChipApps(selectedApps)
            return UpiApp.entries.filter { it != UpiApp.OTHER && (it.name in used || it in ticked) }.sortedByDescending { used[it.name] ?: 0 }.take(MAX)
        }
    }
}

/** A button on that notification was tapped: saves the choice, then the notification asks the next thing or closes. */
@AndroidEntryPoint
class QuickTagReceiver : BroadcastReceiver() {
    @Inject lateinit var inbox: MessageInboxRepository

    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getLongExtra(ID, 0)
        val category = intent.getLongExtra(CATEGORY, 0).takeIf { it != 0L }
        val app = intent.getStringExtra(APP)?.let(UpiApp::valueOf)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { inbox.quickTag(id, category, app) } finally { pending.finish() }
        }
    }

    companion object {
        private const val ID = "id"
        private const val CATEGORY = "category"
        private const val APP = "app"

        /** The data URI makes each button's intent distinct; extras alone don't. */
        private fun intent(ctx: Context, id: Long, choice: String) =
            Intent(ctx, QuickTagReceiver::class.java).setData(android.net.Uri.parse("paisa-tag:$id/$choice")).putExtra(ID, id)
        fun category(ctx: Context, id: Long, c: CategoryEntity) = intent(ctx, id, "category/${c.id}").putExtra(CATEGORY, c.id)
        fun app(ctx: Context, id: Long, a: UpiApp) = intent(ctx, id, "app/${a.name}").putExtra(APP, a.name)
    }
}
