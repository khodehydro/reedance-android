package com.hydro.reedance.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.hydro.reedance.domain.LegalBlock
import com.hydro.reedance.domain.LegalDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * «سیاست حریم خصوصی و شرایط استفاده»: the whole document in a sheet, in the app's language (Persian right to left,
 * English left to right). Opened from Setup's sign-in step and from Settings (above the FAQ).
 */
@Composable internal fun LegalSheet(onDismiss: () -> Unit) {
    val persian = LocalFa.current
    val context = LocalContext.current
    val blocks by produceState<List<LegalBlock>?>(null, persian) {
        value = withContext(Dispatchers.IO) {
            try { LegalDocument.parse(context.assets.open(LegalDocument.asset(persian)).bufferedReader().use { it.readText() }) }
            catch(_: java.io.IOException) { emptyList() }
        }
    }
    val colors = MaterialTheme.colorScheme
    ReedanceBottomSheet(onDismiss) {
        CompositionLocalProvider(LocalLayoutDirection provides if(persian) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            val list = blocks
            if(list == null) Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(.92f),
                contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 4.dp, bottom = 32.dp)) {
                itemsIndexed(list, key = { index, _ -> index }) { _, block ->
                    when(block) {
                        is LegalBlock.Title -> Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            IconBadge(UiIcons.ShieldCheckFilled, UiTint.Blue)
                            Text(block.text, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
                        }
                        is LegalBlock.Meta -> Text(block.text, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant)
                        is LegalBlock.Section -> Text(block.text, Modifier.padding(top = 20.dp, bottom = 6.dp),
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = UiTint.Blue)
                        is LegalBlock.SubSection -> Text(block.text, Modifier.padding(top = 10.dp, bottom = 4.dp),
                            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        is LegalBlock.Item -> Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.padding(top = 9.dp).size(6.dp).clip(CircleShape).background(UiTint.Blue.copy(alpha = .7f)))
                            Text(block.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
                        }
                        is LegalBlock.Paragraph -> Text(block.text, Modifier.padding(vertical = 3.dp), style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurface)
                    }
                }
            }
        }
    }
}
