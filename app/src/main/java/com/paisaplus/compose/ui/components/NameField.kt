package com.paisaplus.compose.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.window.PopupProperties

/**
 * Names matching [query], best first, at most [max]; [names] come most-used first and keep that order within a rank.
 * Spaces, dots and case are ignored ("reliance smart" finds "Reliancesmart"). Ranks: starts with the text, every typed
 * word starts a word of the name ("lu gr" → "Lulu Group"), contains the text, contains every typed word, then the
 * typed letters in order ("amzn" → "Amazon Pay"). An empty query gives the most used names.
 */
fun rankNames(query: String, names: List<String>, max: Int = 6): List<String> {
    fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
    fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
    val q = norm(query)
    if (q.isEmpty()) return names.distinct().take(max)
    val qw = words(query)
    fun inOrder(n: String): Boolean { var i = 0; for (ch in n) if (i < q.length && ch == q[i]) i++; return i == q.length }
    return names.distinct().mapNotNull { name ->
        val n = norm(name)
        val nw = words(name)
        when {
            name.trim().equals(query.trim(), ignoreCase = true) -> null // already typed exactly
            n.startsWith(q) -> 0
            qw.all { w -> nw.any { it.startsWith(w) } } -> 1
            n.contains(q) -> 2
            qw.all { n.contains(it) } -> 3
            q.length >= 3 && inOrder(n) -> 4
            else -> null
        }?.let { name to it }
    }.sortedBy { it.second }.take(max).map { it.first }
}

/**
 * A name field that suggests names you've already used (payees, people in Debts, recurring and loan names) as you
 * type, ranked by [rankNames]. Picking one calls [onPick]. The list doesn't take focus, so typing carries on while it's open.
 */
@Composable
fun NameField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    names: List<String>,
    modifier: Modifier = Modifier,
    onPick: (String) -> Unit = onChange,
) {
    var focused by remember { mutableStateOf(false) }
    // Closed after a pick or a tap outside, until the text changes again.
    var closedFor by remember { mutableStateOf<String?>(null) }
    val matches = remember(value, names) { rankNames(value, names) }
    Box(modifier.fillMaxWidth()) {
        OutlinedTextField(value, onChange, Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }, label = { Text(label) }, singleLine = true)
        DropdownMenu(
            expanded = focused && matches.isNotEmpty() && closedFor != value,
            onDismissRequest = { closedFor = value },
            properties = PopupProperties(focusable = false),
        ) {
            matches.forEach { m -> DropdownMenuItem(text = { Text(m) }, onClick = { closedFor = m; onPick(m) }) }
        }
    }
}
