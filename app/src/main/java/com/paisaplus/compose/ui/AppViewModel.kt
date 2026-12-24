package com.paisaplus.compose.ui

import com.paisaplus.compose.R
import com.paisaplus.compose.plural
import com.paisaplus.compose.str

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.paisaplus.compose.data.BalanceMode
import com.paisaplus.compose.data.WidgetPrefs
import com.paisaplus.compose.data.AccountEntity
import com.paisaplus.compose.data.AccountRepository
import com.paisaplus.compose.Tab
import com.paisaplus.compose.TabConfig
import com.paisaplus.compose.data.BackupManager
import com.paisaplus.compose.data.CsvImporter
import com.paisaplus.compose.data.ImportPreview
import androidx.room.withTransaction
import com.paisaplus.compose.data.TransactionType
import com.paisaplus.compose.data.CardType
import com.paisaplus.compose.data.csvExport
import com.paisaplus.compose.data.loansCsv
import com.paisaplus.compose.data.parseLoansCsv
import com.paisaplus.compose.data.LockSettings
import com.paisaplus.compose.data.MoneyFormat
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import com.paisaplus.compose.data.DebtEntity
import com.paisaplus.compose.data.DebtRepository
import com.paisaplus.compose.data.DebtTransactionEntity
import com.paisaplus.compose.data.CategoryEntity
import com.paisaplus.compose.data.settleCardEmis
import com.paisaplus.compose.data.CategoryRepository
import com.paisaplus.compose.data.CreditUsage
import com.paisaplus.compose.data.ExpenseEntity
import com.paisaplus.compose.data.ExpenseRepository
import com.paisaplus.compose.data.LoanEntity
import com.paisaplus.compose.data.LoanKind
import com.paisaplus.compose.data.LoanRepository
import com.paisaplus.compose.data.AutoPoster
import com.paisaplus.compose.data.PaisaDatabase
import com.paisaplus.compose.data.RecurringRepository
import com.paisaplus.compose.data.RecurringRuleEntity
import com.paisaplus.compose.work.Reminders
import com.paisaplus.compose.data.SettingsStore
import com.paisaplus.compose.data.ThemeSettings
import com.paisaplus.compose.data.NextBill
import com.paisaplus.compose.data.creditUsage
import com.paisaplus.compose.data.nextBill
import java.time.LocalDate
import java.time.ZoneId
import com.paisaplus.compose.data.transferIds
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class AccountRow(val account: AccountEntity, val credit: CreditUsage?, val emiRemaining: Double, val nextBill: NextBill? = null, val emiIncluded: Double = 0.0, val lastBill: com.paisaplus.compose.data.StatementEntity? = null) {
    // emiIncluded: principal still owed on EMIs whose purchase is already a charge on the card (inside [owed], not added on top).
    // lastBill: newest paid statement, shown as "paid" until a while after its due date.
    /** Credit only: charges − payments, incl. installments already posted. */
    val owed get() = -account.amount
    val totalOutstanding get() = owed + emiRemaining
}

data class AppData(
    val loading: Boolean = true,
    val accounts: List<AccountRow> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    val expenses: List<ExpenseEntity> = emptyList(),
    val loans: List<LoanEntity> = emptyList(),
    val rules: List<RecurringRuleEntity> = emptyList(),
    val statements: List<com.paisaplus.compose.data.StatementEntity> = emptyList(),
) {
    val accountById = accounts.associate { it.account.id to it.account }
    val categoryById = categories.associateBy { it.id }
    val balance get() = accounts.sumOf { it.account.amount }
    private val transferCats by lazy { transferIds(categories) }

    /**
     * Transfer legs paired up: out-leg with in-leg on another account, same amount, within 3 days. Closest pairs are
     * taken first and each leg is used once, so two same-amount transfers minutes apart don't both claim one leg.
     */
    private val transferPairs: Map<Long, ExpenseEntity> by lazy {
        val legs = expenses.filter { it.categoryId in transferCats }
        val outs = legs.filter { it.type == TransactionType.EXPENSE }
        val ins = legs.filter { it.type != TransactionType.EXPENSE }
        val candidates = outs.flatMap { o -> ins.filter { i -> i.accountId != o.accountId && kotlin.math.abs(i.amount - o.amount) < 0.005 && kotlin.math.abs(i.time - o.time) <= 3 * 86_400_000L }.map { o to it } }
            .sortedBy { (o, i) -> kotlin.math.abs(o.time - i.time) }
        val m = HashMap<Long, ExpenseEntity>()
        for ((o, i) in candidates) if (o.id !in m && i.id !in m) { m[o.id] = i; m[i.id] = o }
        m
    }

    /** The other leg of transfer [e], if one is found. */
    fun transferLeg(e: ExpenseEntity): ExpenseEntity? = transferPairs[e.id]

    /** (from, to) account names of transfer [e], or null if it isn't one. The other end falls back to the saved name. */
    fun transferEnds(e: ExpenseEntity): Pair<String, String>? {
        if (e.categoryId !in transferCats) return null
        val mine = accountById[e.accountId]?.name.orEmpty()
        val other = transferLeg(e)?.let { accountById[it.accountId]?.name } ?: e.name
        return if (e.type == TransactionType.EXPENSE) mine to other else other to mine
    }
}

data class DebtRow(val debt: DebtEntity, val payments: List<DebtTransactionEntity>) {
    val paid get() = payments.sumOf { it.amount }
    val remaining get() = (debt.amount - paid).coerceAtLeast(0.0)
    val settled get() = debt.amount > 0 && paid >= debt.amount
}

private val DEFAULT_CATEGORIES = listOf(
    Triple("Food & Dining", 0xf0a70, 0xFFFF9800),
    Triple("Groceries", 0xf0110, 0xFF4CAF50),
    Triple("Transport", 0xf00e7, 0xFF2196F3),
    Triple("Shopping", 0xf049a, 0xFFE91E63),
    Triple("Bills & Utilities", 0xf02dc, 0xFF9C27B0),
    Triple("Health", 0xf06ef, 0xFFF44336),
    Triple("Entertainment", 0xf0381, 0xFF673AB7),
    Triple("Education", 0xf0474, 0xFF3F51B5),
    Triple("Travel", 0xf001d, 0xFF009688),
    Triple("Salary", 0xf0116, 0xFF8BC34A),
    Triple("Mobile Recharge", 0xf011c, 0xFF00BCD4),
    Triple("Other", 0xf04f9, 0xFF795548),
)

/** [sticky]: stays until dismissed or replaced (used for Undo). [holdMs]: stays this long, or until swiped away. */
data class UiMessage(val text: String, val action: String? = null, val sticky: Boolean = false, val holdMs: Long = 0, val onAction: () -> Unit = {})

/** Activity-scoped: shared by every tab so data and snackbars survive navigation. */
@HiltViewModel
class AppViewModel @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val accounts: AccountRepository,
    private val expenses: ExpenseRepository,
    private val categories: CategoryRepository,
    private val loans: LoanRepository,
    private val recurring: RecurringRepository,
    private val poster: AutoPoster,
    private val db: PaisaDatabase,
    private val settings: SettingsStore,
    private val backup: BackupManager,
    private val debtRepo: DebtRepository,
    private val csv: CsvImporter,
    private val guard: com.paisaplus.compose.data.BalanceGuard,
    private val statementRepo: com.paisaplus.compose.data.StatementRepository,
) : ViewModel() {
    // CSV statement import (ImportCsvScreen); kept here so a commit survives leaving the screen.
    var csvPreview by mutableStateOf<ImportPreview?>(null)
        private set
    var csvProgress by mutableStateOf<Float?>(null)
        private set
    /** Bumped after each successful commit; onboarding watches it (progress can flip too fast to observe). */
    var csvCommits by mutableStateOf(0)
        private set
    var csvBusy by mutableStateOf(false)
        private set

    fun previewCsv(uri: Uri) = viewModelScope.launch {
        csvBusy = true
        runCatching {
            val text = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } }
            csvPreview = withContext(Dispatchers.Default) { csv.preview(text) }
        }.onFailure { messages.emit(UiMessage(str(R.string.couldn_t_read_file_x, it.message))) }
        csvBusy = false
    }

    fun commitCsv() {
        val p = csvPreview ?: return
        viewModelScope.launch {
            csvBusy = true; csvProgress = 0f
            val msg = runCatching { str(R.string.imported_x_transactions, csv.commit(p) { csvProgress = it }).also { csvCommits++ } }.getOrElse { str(R.string.import_stopped_x_rows_already, it.message) }
            csvBusy = false; csvProgress = null; csvPreview = null
            messages.emit(UiMessage(msg))
        }
    }

    /** Debts with their payments (debt_transactions), newest payment first. */
    val debts = combine(debtRepo.all(), debtRepo.allTransactions()) { d, t ->
        val byDebt = t.groupBy { it.debtId }
        d.map { DebtRow(it, byDebt[it.id].orEmpty()) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Every name you've used, most used first: payees, people in Debts, recurring and loan names. For [NameField]. */
    val names by lazy { combine(data, debts) { d, debts ->
        (d.expenses.map { it.name } + debts.map { it.debt.name } + d.rules.map { it.name } + d.loans.map { it.name })
            .map { it.trim() }.filter { it.isNotEmpty() }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList()) }

    fun saveDebt(d: DebtEntity) = viewModelScope.launch { debtRepo.save(d) }
    fun deleteDebt(d: DebtEntity) = viewModelScope.launch {
        debtRepo.delete(d)
        messages.emit(UiMessage(str(R.string.deleted_x, d.name)))
    }
    fun addPayment(debtId: Long, amount: Double, time: Long) = viewModelScope.launch { debtRepo.addTransaction(DebtTransactionEntity(debtId = debtId, amount = amount, time = time)) }
    fun deletePayment(t: DebtTransactionEntity) = viewModelScope.launch { debtRepo.deleteTransaction(t) }

    val data = combine(accounts.all(), combine(loans.all(), statementRepo.all()) { l, st -> l to st }, expenses.all(), categories.all(), recurring.all()) { a, ls, e, c, r ->
        val (l, st) = ls
        val today = LocalDate.now()
        AppData(
            loading = false,
            accounts = a.map { acc ->
                val emi = l.filter { it.kind == LoanKind.EMI && !it.charged && it.account.equals(acc.name, ignoreCase = true) }.sumOf { it.owedOnCard }
                AccountRow(acc, creditUsage(acc, a, l), emi, nextBill(acc, e, l, today, ZoneId.systemDefault(), st, a),
                    l.filter { it.kind == LoanKind.EMI && it.charged && !it.closed && it.account.equals(acc.name, ignoreCase = true) }.sumOf { it.owedOnCard },
                    st.filter { it.accountId == acc.id && it.paid }.maxByOrNull { it.statementDate })
            },
            categories = c,
            expenses = e,
            loans = l,
            rules = r,
            statements = st,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AppData())

    val theme = settings.theme.stateIn(viewModelScope, SharingStarted.Eagerly, ThemeSettings())
    val hideBalance = settings.hideBalance.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val excludeTransfers = settings.excludeTransfers.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    fun setExcludeTransfers(v: Boolean) = viewModelScope.launch { settings.setExcludeTransfers(v) }
    val debugInfo = settings.debugInfo.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    fun setDebugInfo(v: Boolean) = viewModelScope.launch { settings.setDebugInfo(v) }
    val widget = settings.widget.stateIn(viewModelScope, SharingStarted.Eagerly, WidgetPrefs())
    /** Names alerts use for people, and who they are saved as (shown on the payee page). */
    val aliases = expenses.aliases().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    fun addAlias(name: String, alias: String) = viewModelScope.launch { expenses.addAlias(name, alias) }
    fun removeAlias(key: String) = viewModelScope.launch { expenses.removeAlias(key) }
    fun editAlias(oldKey: String, name: String, alias: String) = viewModelScope.launch { expenses.editAlias(oldKey, name, alias) }
    val messagePrefs = settings.messages.stateIn(viewModelScope, SharingStarted.Eagerly, com.paisaplus.compose.data.MessagePrefs())
    fun setMessagePrefs(m: com.paisaplus.compose.data.MessagePrefs) = viewModelScope.launch { settings.setMessages(m) }
    val smartRules = db.smartRules().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    fun saveSmartRule(r: com.paisaplus.compose.data.SmartRuleEntity) = viewModelScope.launch { db.smartRules().upsert(r) }
    fun deleteSmartRule(r: com.paisaplus.compose.data.SmartRuleEntity) = viewModelScope.launch { db.smartRules().delete(r) }
    /** Runs the rules over saved transactions still in "Other". */
    fun applySmartRules(moves: Map<Long, List<Long>>) = viewModelScope.launch {
        moves.forEach { (category, ids) -> ids.chunked(500).forEach { expenses.setCategory(it, category) } }
        messages.emit(UiMessage(plural(R.plurals.category_set_for_x, moves.values.sumOf { it.size })))
    }
    fun setDailyMinute(minute: Int) = viewModelScope.launch {
        settings.setMessages(messagePrefs.value.copy(dailyMinute = minute))
        com.paisaplus.compose.work.SmsCheck.schedule(ctx, minute, replace = true)
    }
    fun setWidget(w: WidgetPrefs) = viewModelScope.launch { settings.setWidget(w) }
    val monthStart = settings.monthStart.stateIn(viewModelScope, SharingStarted.Eagerly, 1)
    fun setMonthStart(day: Int) = viewModelScope.launch { settings.setMonthStart(day) }
    /** Category ids Home/Reports leave out of income/expense totals. */
    val totalsSkip = combine(data, excludeTransfers) { d, on -> if (on) transferIds(d.categories) else emptySet() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    val userName = settings.userName.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    val welcomeMessages = settings.welcomeMessages.stateIn(viewModelScope, SharingStarted.Eagerly, "")
    fun setWelcomeMessages(v: String) = viewModelScope.launch { settings.setWelcomeMessages(v) }
    val userImage = settings.userImage.stateIn(viewModelScope, SharingStarted.Eagerly, "")

    /** Copies [uri] into app storage, downscaled to 512px (null = remove the photo). */
    fun setUserImage(uri: Uri?) = viewModelScope.launch {
        val old = userImage.value
        val path = runCatching {
            if (uri == null) "" else withContext(Dispatchers.IO) {
                val r = ctx.contentResolver
                val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                r.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
                o.inSampleSize = generateSequence(1) { it * 2 }.first { maxOf(o.outWidth, o.outHeight) / it <= 1024 || it >= 64 }
                o.inJustDecodeBounds = false
                val src = r.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }!!
                // Camera photos store rotation in EXIF; bake it in.
                val deg = r.openInputStream(uri)!!.use {
                    when (android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                        android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                        android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                        android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                        else -> 0f
                    }
                }
                val k = (512f / maxOf(src.width, src.height)).coerceAtMost(1f)
                val m = android.graphics.Matrix().apply { postScale(k, k); postRotate(deg) }
                val bmp = android.graphics.Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
                // New name each time so the UI reloads it.
                val f = java.io.File(ctx.filesDir, "profile-${System.currentTimeMillis()}.jpg")
                f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
                f.absolutePath
            }
        }.getOrElse { messages.emit(UiMessage(str(R.string.couldn_t_use_that_photo))); return@launch }
        settings.setUserImage(path)
        if (old.isNotEmpty() && old != path) withContext(Dispatchers.IO) { java.io.File(old).delete() }
    }
    /** null until DataStore has loaded (avoids flashing onboarding for existing users). */
    val automationIntroSeen = settings.automationIntroSeen.stateIn(viewModelScope, SharingStarted.Eagerly, null as Boolean?)
    fun finishAutomationIntro() = viewModelScope.launch { settings.finishAutomationIntro() }

    val onboarded = settings.onboarded.stateIn(viewModelScope, SharingStarted.Eagerly, null as Boolean?)
    val tabs = settings.tabs.map(TabConfig::parse).stateIn(viewModelScope, SharingStarted.Eagerly, TabConfig.DEFAULT)
    val money = settings.money.stateIn(viewModelScope, SharingStarted.Eagerly, MoneyFormat())
    val lock = settings.lock.stateIn(viewModelScope, SharingStarted.Eagerly, LockSettings())
    val balanceModes = settings.balanceModes.stateIn(viewModelScope, SharingStarted.Eagerly, BalanceMode.DEFAULT)

    init {
        // A payment (or any entry) moves a card's bill, so its reminders follow.
        viewModelScope.launch { expenses.all().drop(1).debounce(2000).collect { db.settleCardEmis(); Reminders.reschedule(ctx, db) } }
        // Fail-safe: a balance that moved away from its transactions without you editing the account is put back, and you're told.
        // The check runs at start, before the screen is listening to [messages] (it has no replay): wait for a listener.
        viewModelScope.launch {
            guard.fixed.collect { f ->
                messages.subscriptionCount.first { it > 0 }
                messages.emit(UiMessage(str(R.string.balance_fixed_x, f.account, "%,.2f".format(kotlin.math.abs(f.by))), holdMs = 12_000))
            }
        }
        viewModelScope.launch { runCatching { guard.check() }.onFailure { android.util.Log.e("BalanceGuard", "balance check failed", it) } }
        // One time: automatic aliases saved before they had to look alike (some paired people with unrelated statement rows) go.
        viewModelScope.launch {
            if (settings.aliasesPruned.first()) return@launch
            db.payeeAlias().list().filterNot { com.paisaplus.compose.messages.AutoAdd.plausibleAlias(it.alias, it.name) }.forEach { db.payeeAlias().delete(it.key) }
            settings.setAliasesPruned()
        }
        // Existing ledgers get "Mobile Recharge" once (new ones get it from the defaults); deleting it later sticks.
        viewModelScope.launch {
            if (settings.rechargeCategoryAdded.first()) return@launch
            val all = db.categories().list()
            if (all.isEmpty()) return@launch
            if (all.none { it.name.contains("recharge", ignoreCase = true) }) DEFAULT_CATEGORIES.first { it.first == "Mobile Recharge" }.let { (name, icon, color) ->
                categories.save(CategoryEntity(name = name, icon = icon, color = color.toInt(), isDefault = true))
            }
            settings.setRechargeCategoryAdded()
        }
        viewModelScope.launch {
            settings.updates.map { it.frequency }.distinctUntilChanged().collect { com.paisaplus.compose.update.scheduleUpdateChecks(ctx, it) }
        }
        // Keep the home-screen widgets current: data, masking, currency, balance modes, month start, transfers, theme or opacity changed.
        @OptIn(kotlinx.coroutines.FlowPreview::class)
        viewModelScope.launch {
            combine(data, hideBalance, money, balanceModes, combine(monthStart, excludeTransfers, theme, widget) { a, b, c, e -> listOf(a, b, c, e) }) { d, h, m, b, s -> listOf(d.accounts, d.loans, d.expenses.size, h, m, b, s) }
                .drop(1).debounce(800).collect { com.paisaplus.compose.widget.BalanceWidget.refresh(ctx) }
        }
    }

    fun setOnboarded() = viewModelScope.launch { settings.setOnboarded(true) }
    fun setUserName(v: String) = viewModelScope.launch { settings.setUserName(v.trim()) }
    fun setTabs(t: List<Tab>) = viewModelScope.launch { settings.setTabs(TabConfig.format(t)) }
    fun setMoney(m: MoneyFormat) = viewModelScope.launch { settings.setMoney(m) }
    fun setBalanceModes(m: List<BalanceMode>) = viewModelScope.launch { settings.setBalanceModes(m) }
    fun setLock(l: LockSettings) = viewModelScope.launch { settings.setLock(l) }

    /** Onboarding "Start fresh": a Cash account and common categories (skipped if any exist). */
    fun startFresh() { viewModelScope.launch {
        if (data.value.categories.isEmpty()) DEFAULT_CATEGORIES.forEach { (name, icon, color) ->
            categories.save(CategoryEntity(name = name, icon = icon, color = color.toInt(), isDefault = true))
        }
        if (data.value.accounts.isEmpty()) accounts.save(AccountEntity(name = "Cash", icon = 0xf0114, bankName = "", cardType = CardType.CASH))
        settings.setOnboarded(true)
    }
    }
    val messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 4)
    var importing by mutableStateOf(false)
        private set

    fun setTheme(t: ThemeSettings) = viewModelScope.launch { settings.setTheme(t) }
    fun toggleHideBalance() = viewModelScope.launch { settings.setHideBalance(!hideBalance.value) }

    fun saveExpense(e: ExpenseEntity) = viewModelScope.launch {
        if (e.id == 0L) expenses.add(e) else expenses.update(e)
    }

    /**
     * Money between two of your accounts, or a card bill payment: an expense on [fromId] and an income on [toId], both in
     * the Transfer category (made if missing). [method]: how it was paid (a PaymentMethod name or your own type), if set;
     * [bankApp]: the UPI or banking app (built-in name or your own), kept only for UPI / Bank app.
     */
    fun saveTransfer(fromId: Long, toId: Long, amount: Double, time: Long, method: String?, bankApp: String?) = viewModelScope.launch {
        val accs = data.value.accountById
        val from = accs[fromId] ?: return@launch
        val to = accs[toId] ?: return@launch
        if (fromId == toId || amount <= 0) return@launch
        val cat = transferCategory()
        val withApp = method == com.paisaplus.compose.data.PaymentMethod.UPI.name || method == com.paisaplus.compose.data.PaymentMethod.BANK_APP.name
        val bankApp = bankApp.takeIf { withApp }
        db.withTransaction {
            expenses.add(ExpenseEntity(name = to.name, amount = amount, time = time, type = TransactionType.EXPENSE, accountId = fromId, categoryId = cat, method = method, upiApp = bankApp))
            expenses.add(ExpenseEntity(name = from.name, amount = amount, time = time, type = TransactionType.INCOME, accountId = toId, categoryId = cat, method = method, upiApp = bankApp))
        }
        messages.emit(UiMessage(str(R.string.transfer_saved)))
    }

    private suspend fun transferCategory() = data.value.categories.firstOrNull { it.name.trim().equals("Transfer", ignoreCase = true) }?.id
        ?: categories.save(CategoryEntity(name = "Transfer", icon = 0xf04e1, color = 0xFF607D8B.toInt(), isDefault = false))

    /** The entry on [otherId] that already is the other leg of [e]: opposite direction, same amount, within 3 days, not yet a transfer. */
    fun transferLegOf(e: ExpenseEntity, otherId: Long): ExpenseEntity? {
        val transfers = com.paisaplus.compose.data.transferIds(data.value.categories)
        return data.value.expenses.filter { it.accountId == otherId && it.type != e.type && it.categoryId !in transfers && kotlin.math.abs(it.amount - e.amount) < 0.005 && kotlin.math.abs(it.time - e.time) <= 3 * 86_400_000L }
            .minByOrNull { kotlin.math.abs(it.time - e.time) }
    }

    /**
     * Turns [e] into one side of a transfer with [otherId]: [e] becomes Transfer, and the other account gets the opposite
     * entry, or the one already there (same amount within 3 days) is marked Transfer too. Both then show in Transactions.
     */
    fun makeTransfer(e: ExpenseEntity, otherId: Long) = viewModelScope.launch {
        val accs = data.value.accountById
        val other = accs[otherId] ?: return@launch
        val mine = accs[e.accountId] ?: return@launch
        if (otherId == e.accountId) return@launch
        val cat = transferCategory()
        val expenseSide = e.type == TransactionType.EXPENSE
        val leg = transferLegOf(e, otherId)
        db.withTransaction {
            // Each leg is named after the other account, as saveTransfer does, so a bank-SMS name like "ICICI Bank" doesn't stick.
            expenses.update(e.copy(categoryId = cat, name = other.name))
            if (leg != null) expenses.update(leg.copy(categoryId = cat, name = mine.name))
            else expenses.add(ExpenseEntity(
                name = mine.name, // the other side is named after the account it came from / went to
                amount = e.amount, time = e.time, type = if (expenseSide) TransactionType.INCOME else TransactionType.EXPENSE,
                accountId = otherId, categoryId = cat, method = e.method, upiApp = e.upiApp,
            ))
        }
        messages.emit(UiMessage(str(R.string.marked_as_transfer)))
    }

    val recentlyDeleted = expenses.recentlyDeleted().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun renamePayee(from: String, to: String, merged: Boolean) = viewModelScope.launch {
        expenses.renamePayee(from, to)
        messages.emit(UiMessage(str(if (merged) R.string.merged_into_x else R.string.renamed_to_x, to)))
    }

    fun setCategory(ids: List<Long>, categoryId: Long) = viewModelScope.launch {
        expenses.setCategory(ids, categoryId)
        messages.emit(UiMessage(plural(R.plurals.category_set_for_x, ids.size)))
    }

    fun deleteExpense(e: ExpenseEntity) = viewModelScope.launch {
        val deletedId = expenses.delete(e)
        messages.emit(UiMessage(if (e.name.isBlank()) str(R.string.deleted_transaction) else str(R.string.deleted_x, e.name), str(R.string.undo), sticky = true) { restore(deletedId) })
    }

    fun restore(deletedId: Long) = viewModelScope.launch { expenses.restore(deletedId) }

    /** A new statement or due day moves the cycle: the auto-made statement is rebuilt for it and reminders follow. */
    fun saveAccount(a: AccountEntity) = viewModelScope.launch {
        val old = data.value.accountById[a.id]
        accounts.save(a)
        // Loans and rules refer to their account by name.
        if (old != null && old.name != a.name) { db.loans().renameAccount(old.name, a.name); db.recurring().renameAccount(old.name, a.name) }
        if (old != null && (old.statementDay != a.statementDay || old.dueDay != a.dueDay)) db.statements().clearAuto(a.id)
        postDueNow(report = false).join()
    }
    fun saveStatement(st: com.paisaplus.compose.data.StatementEntity) = viewModelScope.launch { statementRepo.save(st); Reminders.reschedule(ctx, db) }
    fun deleteStatement(st: com.paisaplus.compose.data.StatementEntity) = viewModelScope.launch { statementRepo.delete(st); Reminders.reschedule(ctx, db) }
    fun deleteAccount(a: AccountEntity) = viewModelScope.launch {
        accounts.delete(a)
        messages.emit(UiMessage(str(R.string.deleted_account_x, a.name)))
    }

    fun saveCategory(c: CategoryEntity) = viewModelScope.launch { categories.save(c) }
    fun deleteCategory(c: CategoryEntity) = viewModelScope.launch {
        categories.delete(c)
        messages.emit(UiMessage(str(R.string.deleted_category_x, c.name)))
    }

    /** Flutter runs applyDue right after a loan/rule is added; same here. */
    fun postDueNow(report: Boolean = true) = viewModelScope.launch {
        val n = poster.run()
        Reminders.reschedule(ctx, db)
        if (report || n > 0) messages.emit(UiMessage(if (n == 0) str(R.string.nothing_due) else if (n == 1) str(R.string.posted_1_transaction) else str(R.string.posted_x_transactions, n)))
    }

    /** [addPurchase]: a new Card EMI also records its purchase as a charge on the card (the loan is then marked as already on the card). */
    fun saveLoan(l: LoanEntity, addPurchase: Boolean = false) = viewModelScope.launch {
        loans.save(if (addPurchase) l.copy(charged = true) else l)
        if (addPurchase && l.principal > 0) {
            val d = data.value
            val card = d.accounts.firstOrNull { it.account.name.equals(l.account, ignoreCase = true) }?.account
            val cat = d.categories.firstOrNull { it.name.equals("Shopping", ignoreCase = true) } ?: d.categories.firstOrNull()
            if (card != null && cat != null) expenses.add(ExpenseEntity(name = l.label.ifBlank { l.name }, amount = l.principal, time = System.currentTimeMillis(), type = TransactionType.EXPENSE, accountId = card.id, categoryId = cat.id, note = "Card EMI purchase"))
        }
        postDueNow(report = false)  // reschedules reminders
    }
    fun deleteLoan(l: LoanEntity) = viewModelScope.launch { loans.delete(l) }
    fun saveRule(r: RecurringRuleEntity) = viewModelScope.launch { recurring.save(r); postDueNow(report = false) }
    fun deleteRule(r: RecurringRuleEntity) = viewModelScope.launch { recurring.delete(r); Reminders.reschedule(ctx, db) }

    /** Restores a paisa+ backup or imports a Flutter Paisa backup (detected from the file). */
    fun import(uri: Uri) = viewModelScope.launch {
        importing = true
        val msg = runCatching { backup.restoreFrom(uri).also { settings.setOnboarded(true) } }.getOrElse { str(R.string.restore_failed_nothing_changed_x, it.message) }
        importing = false
        messages.emit(UiMessage(msg))
    }

    val backupDir = settings.backupDir.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val lastBackup = settings.lastBackup.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun exportTo(uri: Uri) = viewModelScope.launch {
        val msg = runCatching { backup.exportTo(uri); str(R.string.backup_saved) }.getOrElse { str(R.string.backup_failed_x, it.message) }
        messages.emit(UiMessage(msg))
    }

    /** Settings › Data › Export CSV: every transaction in the import format (see [csvExport]). */
    fun exportCsv(uri: Uri) = viewModelScope.launch {
        val msg = runCatching {
            val d = data.value
            val text = csvExport(d.expenses, d.accounts.map { it.account }, d.categories, d.loans, aliases = db.payeeAlias().list())
            withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { it.write(text) } }
            str(R.string.saved)
        }.getOrElse { str(R.string.couldn_t_save_the_file) }
        messages.emit(UiMessage(msg))
    }

    /** Settings › Data › Export loans CSV: every loan and EMI with all its settings (see [loansCsv]). */
    fun exportLoans(uri: Uri) = viewModelScope.launch {
        val msg = runCatching {
            val text = loansCsv(data.value.loans)
            withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri, "wt")!!.bufferedWriter().use { it.write(text) } }
            str(R.string.saved)
        }.getOrElse { str(R.string.couldn_t_save_the_file) }
        messages.emit(UiMessage(msg))
    }

    /** Settings › Data › Import loans CSV: a loan with the same name, label and account is updated, any other is added. */
    fun importLoans(uri: Uri) = viewModelScope.launch {
        val msg = runCatching {
            val text = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } }
            val parsed = parseLoansCsv(text)
            if (parsed.loans.isEmpty()) return@runCatching parsed.errors.firstOrNull() ?: str(R.string.couldn_t_read_file_x, "")
            db.withTransaction {
                val existing = db.loans().list()
                for (l in parsed.loans) {
                    val same = existing.firstOrNull { it.name.equals(l.name, true) && it.label.equals(l.label, true) && it.account.equals(l.account, true) }
                    db.loans().upsert(l.copy(id = same?.id ?: 0, schedule = same?.schedule.orEmpty()))
                }
            }
            Reminders.reschedule(ctx, db)
            str(R.string.loans_imported_x, parsed.loans.size) + if (parsed.errors.isNotEmpty()) " · ${parsed.errors.size} skipped" else ""
        }.getOrElse { str(R.string.couldn_t_read_file_x, it.message) }
        messages.emit(UiMessage(msg))
    }

    /** Debug info › Export database: a raw copy of paisa.db (WAL folded in first), for inspecting a release build. */
    fun exportDatabase(uri: Uri) = viewModelScope.launch {
        val msg = runCatching {
            withContext(Dispatchers.IO) {
                db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL)").use { it.moveToFirst() }
                ctx.contentResolver.openOutputStream(uri)!!.use { out -> ctx.getDatabasePath("paisa.db").inputStream().use { it.copyTo(out) } }
            }
            str(R.string.backup_saved)
        }.getOrElse { str(R.string.backup_failed_x, it.message) }
        messages.emit(UiMessage(msg))
    }

    fun setBackupDir(uri: Uri?) = viewModelScope.launch {
        val r = ctx.contentResolver
        val flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        backupDir.value?.let { old -> runCatching { r.releasePersistableUriPermission(Uri.parse(old), flags) } }
        uri?.let { r.takePersistableUriPermission(it, flags) }
        settings.setBackupDir(uri?.toString())
        if (uri != null) backupNow()
    }

    fun backupNow() = viewModelScope.launch {
        val msg = runCatching { if (backup.autoBackup()) str(R.string.backed_up_to_folder) else str(R.string.choose_a_folder_first) }.getOrElse { str(R.string.backup_failed_x, it.message) }
        messages.emit(UiMessage(msg))
    }
}
