package com.paisaplus.compose.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.paisaplus.compose.R
import com.paisaplus.compose.str
import com.paisaplus.compose.ui.components.BackTopBar
import com.paisaplus.compose.ui.components.EmptyState
import com.paisaplus.compose.ui.components.TintCard
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.rounded.Rule
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.paisaplus.compose.data.AccountEntity
import com.paisaplus.compose.data.CategoryEntity
import com.paisaplus.compose.data.SmartRuleEntity
import com.paisaplus.compose.data.SmartRules
import com.paisaplus.compose.data.TransactionType
import com.paisaplus.compose.data.fallbackCategoryIds
import com.paisaplus.compose.ui.AmountField
import com.paisaplus.compose.ui.AppViewModel
import com.paisaplus.compose.ui.components.CategoryPicker
import com.paisaplus.compose.ui.components.rememberSheetState
import com.paisaplus.compose.ui.money
import com.paisaplus.compose.ui.plainOrEmpty
import com.paisaplus.compose.ui.toAmount

/** Settings › SMS & AI › Smart rules: which category an alert's payment goes to, by payee, direction, amount and account. */
@Composable
fun SmartRulesScreen(vm: AppViewModel, onBack: () -> Unit) {
    val rules by vm.smartRules.collectAsStateWithLifecycle()
    val d by vm.data.collectAsStateWithLifecycle()
    val accounts = remember(d.accounts) { d.accounts.map { it.account } }
    val past = remember(rules, d.expenses, d.categories) { SmartRules.forPast(rules, d.expenses, fallbackCategoryIds(d.categories)) }
    var editing by remember { mutableStateOf<SmartRuleEntity?>(null) }

    Scaffold(topBar = {
        BackTopBar(str(R.string.smart_rules), onBack) {
            IconButton({ editing = SmartRuleEntity(categoryId = -1) }) { Icon(Icons.Rounded.Add, str(R.string.new_rule)) }
        }
    }) { pad ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, pad.calculateTopPadding(), 16.dp, pad.calculateBottomPadding() + 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text(str(R.string.smart_rules_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (rules.isEmpty()) item { EmptyState(Icons.AutoMirrored.Rounded.Rule, str(R.string.no_smart_rules), action = str(R.string.new_rule)) { editing = SmartRuleEntity(categoryId = -1) } }
            items(SmartRules.ordered(rules), key = { it.id }) { r ->
                TintCard(Modifier.fillMaxWidth(), onClick = { editing = r }) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(d.categoryById[r.categoryId]?.name.orEmpty(), style = MaterialTheme.typography.titleMedium)
                            Text(conditions(r, d.accountById), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(r.enabled, { vm.saveSmartRule(r.copy(enabled = it)) })
                    }
                }
            }
            if (past.isNotEmpty()) item {
                Button({ vm.applySmartRules(past) }, Modifier.fillMaxWidth()) { Text(str(R.string.apply_rules_to_x_past, past.values.sumOf { it.size })) }
            }
        }
    }
    editing?.let { r -> RuleSheet(r, d.categories, accounts, onSave = { vm.saveSmartRule(it); editing = null }, onDelete = { vm.deleteSmartRule(r); editing = null }, onDismiss = { editing = null }) }
}

private fun conditions(r: SmartRuleEntity, accounts: Map<Long, AccountEntity>) = listOfNotNull(
    r.payee.takeIf { it.isNotBlank() }?.let { str(R.string.rule_payee_has_x, it) },
    r.type?.let(::typeName),
    r.minAmount?.let { str(R.string.rule_from_x, money(it)) },
    r.maxAmount?.let { str(R.string.rule_up_to_x, money(it)) },
    r.accountId?.let { accounts[it]?.name },
).joinToString(" · ")

private fun typeName(t: TransactionType) = str(if (t == TransactionType.INCOME) R.string.income else R.string.expense)

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun RuleSheet(rule: SmartRuleEntity, categories: List<CategoryEntity>, accounts: List<AccountEntity>, onSave: (SmartRuleEntity) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var payee by remember { mutableStateOf(rule.payee) }
    var type by remember { mutableStateOf(rule.type) }
    var min by remember { mutableStateOf((rule.minAmount ?: 0.0).plainOrEmpty()) }
    var max by remember { mutableStateOf((rule.maxAmount ?: 0.0).plainOrEmpty()) }
    var accountId by remember { mutableStateOf(rule.accountId) }
    var categoryId by remember { mutableStateOf(rule.categoryId) }
    val from = min.toAmount()
    val to = max.toAmount()
    val minBad = min.isNotBlank() && from == null
    val maxBad = max.isNotBlank() && (to == null || (from != null && to < from))
    val hasCondition = payee.isNotBlank() || type != null || from != null || to != null || accountId != null

    ModalBottomSheet(onDismiss, sheetState = rememberSheetState()) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(str(if (rule.id == 0L) R.string.new_rule else R.string.edit_rule), style = MaterialTheme.typography.titleLarge)
            Text(str(R.string.rule_when), style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(payee, { payee = it }, Modifier.fillMaxWidth(), label = { Text(str(R.string.rule_payee_contains)) }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TransactionType.entries.forEach { t -> FilterChip(type == t, { type = if (type == t) null else t }, { Text(typeName(t)) }) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AmountField(min, { min = it }, str(R.string.rule_min), Modifier.weight(1f), isError = minBad)
                AmountField(max, { max = it }, str(R.string.rule_max), Modifier.weight(1f), isError = maxBad)
            }
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                accounts.forEach { a -> FilterChip(accountId == a.id, { accountId = if (accountId == a.id) null else a.id }, { Text(a.name) }) }
            }
            Text(str(R.string.rule_then), style = MaterialTheme.typography.titleSmall)
            CategoryPicker(categories, categoryId, { categoryId = it })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                if (rule.id != 0L) TextButton(onDelete) { Text(str(R.string.delete), color = MaterialTheme.colorScheme.error) }
                Button(
                    { onSave(rule.copy(payee = payee.trim(), type = type, minAmount = from, maxAmount = to, accountId = accountId, categoryId = categoryId)) },
                    enabled = hasCondition && !minBad && !maxBad && categories.any { it.id == categoryId },
                ) { Text(str(R.string.save)) }
            }
        }
    }
}
