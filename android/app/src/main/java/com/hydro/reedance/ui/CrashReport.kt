package com.hydro.reedance.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hydro.reedance.CrashLog

/**
 * After the app closed by itself (CrashLog): one dialog on the next launch with the report, to send (any app: Telegram,
 * e-mail) or copy. Dismissing it, sending or copying forgets the report, so it is offered once.
 */
@Composable internal fun CrashReportPrompt() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var report by remember { mutableStateOf(CrashLog.pending(context)) }
    val text = report ?: return
    val fa = LocalFa.current
    fun done() { CrashLog.clear(context); report = null }
    AlertDialog(onDismissRequest = ::done,
        title = { Text(tr("دفعهٔ قبل برنامه یهو بسته شد", "Reedance closed unexpectedly last time")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("گزارشش آماده‌ست. بفرستش برامون تا درستش کنیم؛ فقط اطلاعات فنیه، نه حساب و نه محتوای تو.",
                    "The report is ready. Send it to us so we can fix it: technical details only, nothing from your account."),
                    style = MaterialTheme.typography.bodyMedium)
                // The trace itself is English code: always left to right, its digits untouched, scrollable both ways.
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, LocalFa provides false) {
                    Box(Modifier.fillMaxWidth().heightIn(max = 220.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(12.dp))
                        .verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(10.dp)) {
                        Text(text, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 10.sp))
                    }
                }
            }
        },
        confirmButton = {
            PressTextButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Reedance crash report")
                    .putExtra(Intent.EXTRA_TEXT, text)
                runCatching { context.startActivity(Intent.createChooser(send, null)) }
                done()
            }) { Text(tr("فرستادن گزارش", "Send report")) }
        },
        dismissButton = {
            Row {
                PressTextButton(onClick = {
                    clipboard.setText(AnnotatedString(text))
                    com.hydro.reedance.data.Notices.show(if(fa) "گزارش کپی شد." else "Report copied.", com.hydro.reedance.data.NoticeKind.SUCCESS, UiIcons.Copy)
                    done()
                }) { Text(tr("کپی", "Copy")) }
                PressTextButton(onClick = ::done) { Text(tr("بستن", "Close")) }
            }
        })
}
