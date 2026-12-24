package com.paisaplus.compose.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.paisaplus.compose.messages.MessageInboxViewModel
import com.paisaplus.compose.messages.UnreadMessageEntity
import com.paisaplus.compose.messages.hideDigits
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val whenFmt = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a")

/** Settings › SMS & AI › Unread messages: payment-like alerts the parser couldn't read, and why. Nothing is sent anywhere; Copy hides digits. */
@Composable
fun UnreadMessagesScreen(onBack: () -> Unit, inbox: MessageInboxViewModel = hiltViewModel()) {
    val messages by inbox.unread.collectAsStateWithLifecycle()
    Scaffold(topBar = { BackTopBar(str(R.string.unread_messages), onBack) }) { pad ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, pad.calculateTopPadding(), 16.dp, pad.calculateBottomPadding() + 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text(str(R.string.unread_messages_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (messages.isEmpty()) item { EmptyState(Icons.Rounded.DoneAll, str(R.string.no_unread_messages)) }
            items(messages, key = { it.id }) { m -> UnreadCard(m) { inbox.dismissUnread(m.id) } }
        }
    }
}

@Composable
private fun UnreadCard(m: UnreadMessageEntity, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    TintCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp, 16.dp, 16.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(m.sender, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Text(Instant.ofEpochMilli(m.receivedAt).atZone(ZoneId.systemDefault()).format(whenFmt), style = MaterialTheme.typography.labelMedium, color = muted)
            Text(m.body, style = MaterialTheme.typography.bodyMedium)
            Text(m.reason, style = MaterialTheme.typography.bodySmall, color = muted)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onDismiss) { Text(str(R.string.message_dismiss)) }
                TextButton({
                    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("message", hideDigits(m.body)))
                }) { Text(str(R.string.copy_without_digits)) }
            }
        }
    }
}
