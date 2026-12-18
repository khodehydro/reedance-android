package com.hydro.reedance.ui

import com.hydro.reedance.domain.BidiText
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydro.reedance.comments.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** "Comments · 12": the count of a thread for the section switch; `null` while loading. */
@Composable internal fun rememberCommentCount(thread: CommentThread): Int? {
    val context = LocalContext.current
    val flow = remember(thread) { CommentServices.repository(context).observe(thread) }
    val comments by flow.collectAsStateWithLifecycle(initialValue = null)
    return comments?.size
}

@Composable internal fun commentCountLabel(count: Int?): String? =
    count?.takeIf { it > 0 }?.let { JalaliText.digits(if(it > 999) "999+" else it.toString(), LocalFa.current) }

/** The two sections of a song or film page. */
@Composable internal fun LessonSectionSwitch(section: Int, commentCount: Int?, onSection: (Int) -> Unit, firstLabel: String,
    modifier: Modifier = Modifier) {
    SegmentedControl(listOf(
        SegmentOption(firstLabel, UiIcons.Play, UiIcons.PlayFilled, color = UiTint.Blue),
        SegmentOption(tr("نظرها و بحث", "Discussion"), UiIcons.Comment, UiIcons.CommentFilled, badge = commentCountLabel(commentCount), color = TabTint.Comments),
    ), section, onSection, modifier)
}

private val AvatarPalette = listOf(0xFF5B8DEF, 0xFFE0719B, 0xFF4CB28B, 0xFFF0A04B, 0xFF8E7CF0, 0xFF3FB4C9, 0xFFE46F5B)

@Composable internal fun CommentAvatar(name: String, size: Int, modifier: Modifier = Modifier) {
    val tint = Color(AvatarPalette[(name.hashCode() and 0x7fffffff) % AvatarPalette.size])
    Box(modifier.size(size.dp).clip(CircleShape).background(tint.copy(alpha = .18f)), contentAlignment = Alignment.Center) {
        Text(commentInitials(name), style = if(size >= 34) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelMedium,
            color = tint, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/**
 * Comments and discussion of one song or film: sort, threads with one level of replies, likes,
 * report, delete own, and a composer pinned above the keyboard. What is shown follows [CommentsConfig].
 */
/**
 * [lineQuote]: a lyric line the user chose to answer ("reply to this line"); it is shown above the composer and
 * posted as a quote (`> line`) before the comment. [onLineQuote] clears it (cancel / sent). [onOpenQuote], when
 * set, makes a quote in a comment tappable (the song page jumps to that line).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun CommentsPane(thread: CommentThread, modifier: Modifier = Modifier, lineQuote: String? = null,
    onLineQuote: (String?) -> Unit = {}, onOpenQuote: ((String) -> Unit)? = null, focusComposer: Boolean = false) {
    // The discussion in its chip's orange (LessonSectionSwitch), like every tab's page (ColorTabs.kt).
    TabTinted(TabTint.Comments) { CommentsPaneContent(thread, modifier, lineQuote, onLineQuote, onOpenQuote, focusComposer) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun CommentsPaneContent(thread: CommentThread, modifier: Modifier, lineQuote: String?,
    onLineQuote: (String?) -> Unit, onOpenQuote: ((String) -> Unit)?, focusComposer: Boolean) {
    val context = LocalContext.current
    val fa = LocalFa.current
    val repository = remember(context) { CommentServices.repository(context) }
    val profile = remember(context) { CommentServices.profile(context) }
    val config = remember(context) { CommentServices.config(context) }
    val myName by profile.name.collectAsStateWithLifecycle()
    val flow = remember(thread) { repository.observe(thread) }
    val comments by flow.collectAsStateWithLifecycle(initialValue = null)
    var sortIndex by rememberSaveable(thread.key) { mutableIntStateOf(0) }
    val sort = if(sortIndex == 0) CommentSort.NEWEST else CommentSort.TOP
    val groups = remember(comments, sort) { arrangeComments(comments.orEmpty(), sort) }
    var expanded by rememberSaveable(thread.key) { mutableStateOf(listOf<String>()) }
    var revealed by remember(thread.key) { mutableStateOf(setOf<String>()) }
    var draft by rememberSaveable(thread.key) { mutableStateOf("") }
    var replyToId by rememberSaveable(thread.key) { mutableStateOf<String?>(null) }
    val replyTo = comments?.firstOrNull { it.id == replyToId }
    var actionsFor by remember { mutableStateOf<Comment?>(null) }
    var reportFor by remember { mutableStateOf<Comment?>(null) }
    var deleteFor by remember { mutableStateOf<Comment?>(null) }
    var askName by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val input = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val clipboard = LocalClipboardManager.current
    // Relative dates ("5 min ago") refresh once a minute.
    val now by produceState(System.currentTimeMillis(), config.showDates, config.dateStyle) {
        while(config.showDates && config.dateStyle == CommentDateStyle.RELATIVE) { delay(60_000); value = System.currentTimeMillis() }
    }
    val failed = tr("انجام نشد؛ دوباره تلاش کن.", "That didn't work. Please try again.")
    fun toast(text: String, kind: com.hydro.reedance.data.NoticeKind = com.hydro.reedance.data.NoticeKind.INFO, icon: Int? = null) = com.hydro.reedance.data.Notices.show(text, kind, icon)
    fun guarded(block: suspend () -> Unit) = scope.launch {
        try { block() } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) { toast(failed, com.hydro.reedance.data.NoticeKind.ERROR) }
    }
    val tooShortOrLong = tr("نظر باید بین ${JalaliText.digits(config.minLength, true)} تا ${JalaliText.digits(config.maxLength, true)} نویسه باشه.",
        "A comment must be ${config.minLength}–${config.maxLength} characters.")
    fun send() {
        val text = normalizeCommentText(draft, config) ?: return toast(tooShortOrLong)
        val author = profile.author() ?: run { askName = true; return }
        if(sending) return
        sending = true
        val target = replyTo
        val quoted = quoteCommentText(lineQuote, text)
        guarded {
            try {
                val posted = repository.post(thread, author, quoted, target)
                draft = ""; replyToId = null; onLineQuote(null); keyboard?.hide()
                if(posted.parentId != null) {
                    if(posted.parentId !in expanded) expanded = expanded + posted.parentId
                } else {
                    sortIndex = 0
                    list.animateScrollToItem(0)
                }
            } finally { sending = false }
        }
    }
    fun startReply(comment: Comment) {
        replyToId = comment.id
        scope.launch { delay(50); runCatching { input.requestFocus() }; keyboard?.show() }
    }
    fun toggleLike(comment: Comment) = guarded { repository.setLiked(thread, comment.id, !comment.likedByMe) }
    // Arriving with a lyric line to answer: open the keyboard so the user only types the comment.
    // [focusComposer]: opened from "Write a comment" (the download page).
    LaunchedEffect(lineQuote, focusComposer) {
        // After the section pager has slid over (~300 ms).
        if(lineQuote != null || focusComposer) { delay(350); runCatching { input.requestFocus() }; keyboard?.show() }
    }

    Column(modifier.fillMaxWidth()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if(repository.isLocal && config.showLocalNotice) item(key = "local-notice") { CommentsLocalNotice() }
            item(key = "comments-heading") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("نظرها", "Comments"), style = MaterialTheme.typography.titleLarge)
                        comments?.let {
                            Text(if(it.isEmpty()) tr("هنوز نظری نیست", "No comments yet")
                                else tr("${JalaliText.digits(it.size, true)} نظر و پاسخ", "${it.size} comments and replies"),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if(groups.size > 1) SegmentedControl(listOf(SegmentOption(tr("جدیدترین", "Newest")), SegmentOption(tr("محبوب‌ترین", "Top"))),
                        sortIndex, { sortIndex = it }, Modifier.width(196.dp), height = 34.dp)
                }
            }
            when {
                comments == null -> item(key = "comments-loading") {
                    Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                groups.isEmpty() -> item(key = "comments-empty") { CommentsEmptyState { scope.launch { runCatching { input.requestFocus() }; keyboard?.show() } } }
                else -> items(groups, key = { it.root.id }, contentType = { "comment-group" }) { group ->
                    val open = group.root.id in expanded
                    val hidden = (group.replies.size - config.visibleReplies).coerceAtLeast(0)
                    val replies = if(open || hidden == 0) group.replies else group.replies.take(config.visibleReplies)
                    Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = MaterialTheme.colorScheme.surface) {
                        Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 6.dp)) {
                            val row: @Composable (Comment, Boolean) -> Unit = { comment, reply ->
                                CommentRow(comment, reply, config, now, comment.id in revealed, onOpenQuote,
                                    onReveal = { revealed = revealed + comment.id },
                                    onReply = { startReply(comment) }, onLike = { toggleLike(comment) },
                                    onMore = { actionsFor = comment })
                            }
                            row(group.root, false)
                            if(replies.isNotEmpty()) Column(Modifier.padding(start = if(config.showAvatars) 44.dp else 16.dp, top = 2.dp)) {
                                replies.forEach { reply -> key(reply.id) { row(reply, true) } }
                            }
                            if(hidden > 0) Text(
                                if(open) tr("پنهان کردن پاسخ‌ها", "Hide replies")
                                else tr("مشاهدهٔ ${JalaliText.digits(hidden, true)} پاسخ دیگه", if(hidden == 1) "View 1 more reply" else "View $hidden more replies"),
                                Modifier.padding(start = if(config.showAvatars) 44.dp else 16.dp).clip(InsetControlShape)
                                    .clickable(role = Role.Button) { expanded = if(open) expanded - group.root.id else expanded + group.root.id }
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
        CommentComposer(draft, { if(it.length <= config.maxLength + 50) draft = it }, replyTo, lineQuote, myName, config, sending, input,
            onCancelReply = { replyToId = null }, onCancelQuote = { onLineQuote(null) }, onName = { askName = true }, onSend = ::send)
    }

    actionsFor?.let { comment ->
        CommentActionsSheet(comment, config, onDismiss = { actionsFor = null },
            onReply = { actionsFor = null; startReply(comment) },
            onCopy = { actionsFor = null; clipboard.setText(AnnotatedString(splitCommentQuote(comment.text).body.ifBlank { comment.text })); toast(if(fa) "متن نظر کپی شد." else "Comment copied.", com.hydro.reedance.data.NoticeKind.SUCCESS, UiIcons.Copy) },
            onReport = { actionsFor = null; reportFor = comment },
            onDelete = { actionsFor = null; deleteFor = comment })
    }
    reportFor?.let { comment ->
        CommentReportSheet(onDismiss = { reportFor = null }) { reason ->
            reportFor = null
            guarded {
                repository.report(thread, comment.id, reason)
                toast(if(fa) "ممنون؛ گزارش ثبت شد و بررسی می‌شه." else "Thanks. The report was sent for review.", com.hydro.reedance.data.NoticeKind.SUCCESS)
            }
        }
    }
    deleteFor?.let { comment ->
        AlertDialog(onDismissRequest = { deleteFor = null },
            title = { Text(tr("حذف نظر؟", "Delete comment?")) },
            text = { Text(if(comment.parentId == null) tr("این نظر و پاسخ‌هاش حذف می‌شن.", "This comment and its replies will be deleted.")
                else tr("این پاسخ حذف می‌شه.", "This reply will be deleted.")) },
            confirmButton = { PressTextButton({
                deleteFor = null
                if(replyToId == comment.id || replyTo?.parentId == comment.id) replyToId = null
                guarded { repository.delete(thread, comment.id) }
            }) { Text(tr("حذف", "Delete"), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { PressTextButton({ deleteFor = null }) { Text(tr("انصراف", "Cancel")) } })
    }
    if(askName) CommentNameDialog(myName.orEmpty(), config, onDismiss = { askName = false }) { name ->
        profile.setName(name)
        askName = false
        if(normalizeCommentText(draft, config) != null) send()
    }
}

@Composable private fun CommentsLocalNotice() {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(InsetControlShape).background(colors.secondaryContainer.copy(alpha = .6f))
        .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AppIcon(UiIcons.CommentFilled, null, Modifier.size(18.dp), colors.onSecondaryContainer)
        Text(tr("نسخهٔ آزمایشی: نظرها فعلاً فقط روی همین دستگاه ذخیره می‌شن و دیگران اون‌ها رو نمی‌بینن.",
            "Test version: comments are saved on this device only for now; others can't see them yet."),
            style = MaterialTheme.typography.bodySmall, color = colors.onSecondaryContainer)
    }
}

@Composable private fun CommentsEmptyState(onWrite: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(vertical = 36.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(colors.surfaceContainerHigh), contentAlignment = Alignment.Center) {
            AppIcon(UiIcons.Comment, null, Modifier.size(28.dp), colors.onSurfaceVariant)
        }
        Text(tr("هنوز نظری ثبت نشده", "No comments yet"), style = MaterialTheme.typography.titleMedium)
        Text(tr("اولین نفری باش که نظرش رو می‌نویسه یا سؤالش رو می‌پرسه.", "Be the first to share a thought or ask a question."),
            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        PressTextButton(onWrite) { Text(tr("نوشتن نظر", "Write a comment")) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun CommentRow(comment: Comment, reply: Boolean, config: CommentsConfig, now: Long, revealed: Boolean,
    onOpenQuote: ((String) -> Unit)?, onReveal: () -> Unit, onReply: () -> Unit, onLike: () -> Unit, onMore: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val fa = LocalFa.current
    val hiddenByReport = comment.reportedByMe && !revealed
    Row(Modifier.fillMaxWidth().combinedClickable(onClickLabel = null, onLongClickLabel = tr("گزینه‌های نظر", "Comment options"),
        onLongClick = onMore, onClick = {}, indication = null, interactionSource = null).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if(config.showAvatars) CommentAvatar(comment.authorName, if(reply) 30 else 36, Modifier.padding(top = 2.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(comment.authorName, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if(comment.mine) Text(tr("شما", "You"), Modifier.clip(RoundedCornerShape(50)).background(colors.primary.copy(alpha = .12f))
                    .padding(horizontal = 6.dp, vertical = 1.dp), style = MaterialTheme.typography.labelSmall, color = colors.primary)
                if(config.showDates) {
                    val description = commentDateDescription(comment.createdAtMs, fa)
                    Text(commentDateLabel(comment.createdAtMs, now, fa, config.dateStyle), Modifier.semantics { contentDescription = description },
                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, maxLines = 1)
                }
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(32.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = tr("گزینه‌های نظر", "Comment options"), onClick = onMore),
                    contentAlignment = Alignment.Center) {
                    AppIcon(UiIcons.MoreDots, tr("گزینه‌های نظر", "Comment options"), Modifier.size(16.dp), colors.onSurfaceVariant)
                }
            }
            if(reply && comment.replyToName != null) Text(tr("در پاسخ به ${BidiText.isolate(comment.replyToName)}", "Replying to ${BidiText.isolate(comment.replyToName)}"),
                style = MaterialTheme.typography.labelMedium, color = colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if(hiddenByReport) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(tr("این نظر رو گزارش کردی.", "You reported this comment."), Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                Text(tr("نمایش", "Show"), Modifier.clip(InsetControlShape).clickable(role = Role.Button, onClick = onReveal)
                    .padding(horizontal = 8.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge, color = colors.primary)
            } else {
                val (quote, body) = remember(comment.text) { splitCommentQuote(comment.text) }
                if(quote != null) CommentLineQuote(quote, Modifier.padding(end = 8.dp, top = 2.dp, bottom = 2.dp),
                    onOpen = onOpenQuote?.let { open -> { open(quote) } })
                if(body.isNotBlank()) PersianText(body, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyLarge)
            }
            Row(Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if(config.allowReplies) Text(tr("پاسخ", "Reply"), Modifier.clip(InsetControlShape)
                    .clickable(role = Role.Button, onClickLabel = tr("پاسخ به ${comment.authorName}", "Reply to ${comment.authorName}"), onClick = onReply)
                    .padding(horizontal = 6.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurfaceVariant, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                if(config.allowLikes || config.showLikeCounts) CommentLike(comment, config, onLike)
            }
        }
    }
}

@Composable private fun CommentLike(comment: Comment, config: CommentsConfig, onLike: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val reduced = LocalReducedMotion.current
    val pop = remember { Animatable(1f) }
    LaunchedEffect(comment.likedByMe) {
        if(comment.likedByMe && !reduced) { pop.snapTo(.7f); pop.animateTo(1f, spring(dampingRatio = .4f, stiffness = 700f)) }
    }
    val liked = tr("پسندیدی", "Liked")
    val notLiked = tr("نپسندیدی", "Not liked")
    val count = tr("${JalaliText.digits(comment.likeCount, true)} پسند", if(comment.likeCount == 1) "1 like" else "${comment.likeCount} likes")
    val heart = Color(0xFFE5484D)
    Row(Modifier.clip(RoundedCornerShape(50)).then(if(config.allowLikes) Modifier.clickable(role = Role.Switch,
        onClickLabel = if(comment.likedByMe) tr("برداشتن پسند", "Unlike") else tr("پسندیدن", "Like"), onClick = onLike) else Modifier)
        .semantics { contentDescription = count; stateDescription = if(comment.likedByMe) liked else notLiked }
        .padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        AppIcon(if(comment.likedByMe) UiIcons.HeartFilled else UiIcons.Heart, null, Modifier.size(18.dp).scale(pop.value),
            if(comment.likedByMe) heart else colors.onSurfaceVariant)
        if(config.showLikeCounts && comment.likeCount > 0) Text(JalaliText.digits(comment.likeCount, LocalFa.current),
            style = MaterialTheme.typography.labelLarge, color = if(comment.likedByMe) heart else colors.onSurfaceVariant)
    }
}

/**
 * A quoted lyric line: a blue bar at the leading edge and the line in the song's language (laid out by its own
 * direction, so an English line stays left-to-right in the Persian UI). Tappable when [onOpen] is set.
 */
@Composable internal fun CommentLineQuote(quote: String, modifier: Modifier = Modifier, maxLines: Int = 3, onOpen: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val label = tr("نقل از خط آهنگ", "Quoted lyric line")
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(10.dp)).background(colors.surfaceContainerHigh)
        .then(if(onOpen != null) Modifier.clickable(role = Role.Button, onClickLabel = tr("رفتن به این خط", "Go to this line"), onClick = onOpen) else Modifier)
        .semantics { contentDescription = "$label: $quote" }) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(colors.primary))
        Text(quote, Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 7.dp),
            style = MaterialTheme.typography.bodyMedium.copy(textDirection = contentDirection(quote)), color = colors.onSurfaceVariant,
            maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

@Composable private fun CommentComposer(draft: String, onDraft: (String) -> Unit, replyTo: Comment?, lineQuote: String?, myName: String?,
    config: CommentsConfig, sending: Boolean, input: FocusRequester, onCancelReply: () -> Unit, onCancelQuote: () -> Unit,
    onName: () -> Unit, onSend: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val canSend = !sending && normalizeCommentText(draft, config) != null
    val length = draft.codePointCount(0, draft.length)
    Surface(Modifier.fillMaxWidth(), color = colors.background, contentColor = colors.onSurface) {
        Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))) {
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = .5f))
            if(replyTo != null) Row(Modifier.fillMaxWidth().background(colors.surfaceContainerLow).padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(tr("در پاسخ به ${BidiText.isolate(replyTo.authorName)}", "Replying to ${BidiText.isolate(replyTo.authorName)}"), Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                PressTextButton(onCancelReply) { Text(tr("لغو", "Cancel")) }
            }
            // "Reply to this line": the line is added as a quote, the user writes only the comment.
            if(lineQuote != null) Row(Modifier.fillMaxWidth().background(colors.surfaceContainerLow).padding(start = 16.dp, end = 4.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(tr("پاسخ به این خط", "Replying to this line"), style = MaterialTheme.typography.labelLarge, color = colors.primary)
                    CommentLineQuote(cleanCommentQuote(lineQuote) ?: lineQuote, maxLines = 2)
                }
                PressTextButton(onCancelQuote) { Text(tr("لغو", "Cancel")) }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val nameLabel = tr("نام نمایشی: ${myName ?: "انتخاب نشده"}", "Display name: ${myName ?: "not set"}")
                Box(Modifier.padding(bottom = 3.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = tr("تغییر نام", "Change name"), onClick = onName)
                    .semantics { contentDescription = nameLabel }) {
                    if(myName != null) CommentAvatar(myName, 34)
                    else Box(Modifier.size(34.dp).background(colors.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                        Text("?", style = MaterialTheme.typography.titleSmall, color = colors.onSurfaceVariant)
                    }
                }
                val placeholder = if(replyTo != null) tr("پاسخ به ${BidiText.isolate(replyTo.authorName)}…", "Reply to ${BidiText.isolate(replyTo.authorName)}…")
                    else if(lineQuote != null) tr("دربارهٔ این خط بنویس…", "Write about this line…")
                    else tr("نظرت رو بنویس یا سؤالت رو بپرس…", "Add a comment or ask a question…")
                Box(Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp)).background(colors.surfaceContainerHigh)
                    .padding(horizontal = 14.dp, vertical = 9.dp), contentAlignment = Alignment.CenterStart) {
                    if(draft.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    BasicTextField(draft, onDraft, Modifier.fillMaxWidth().focusRequester(input).semantics { contentDescription = placeholder },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface, textDirection = contentDirection(draft)),
                        cursorBrush = SolidColor(colors.primary), maxLines = 5,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                }
                val sendLabel = tr("ارسال", "Send")
                Box(Modifier.padding(bottom = 1.dp).size(38.dp).clip(CircleShape).background(if(canSend) colors.primary else colors.surfaceContainerHigh)
                    .clickable(enabled = canSend, role = Role.Button, onClickLabel = sendLabel, onClick = onSend)
                    .semantics { contentDescription = sendLabel }, contentAlignment = Alignment.Center) {
                    if(sending) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.onPrimary)
                    else AppIcon(UiIcons.SendFilled, null, Modifier.size(17.dp), if(canSend) colors.onPrimary else colors.onSurfaceVariant)
                }
            }
            if(length > config.maxLength - 60) Text("${JalaliText.digits(length, LocalFa.current)}/${JalaliText.digits(config.maxLength, LocalFa.current)}",
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 6.dp), style = MaterialTheme.typography.labelSmall,
                color = if(length > config.maxLength) colors.error else colors.onSurfaceVariant)
        }
    }
}

/** iOS-style action sheet: the comment on top, grouped actions, and a separate Cancel. */
@Composable private fun CommentActionsSheet(comment: Comment, config: CommentsConfig, onDismiss: () -> Unit, onReply: () -> Unit,
    onCopy: () -> Unit, onReport: () -> Unit, onDelete: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    ReedanceBottomSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(comment.authorName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(splitCommentQuote(comment.text).body.ifBlank { comment.text }, style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = colors.surface) {
                Column {
                    val actions = buildList<Triple<Int, String, () -> Unit>> {
                        if(config.allowReplies) add(Triple(UiIcons.Comment, tr("پاسخ", "Reply"), onReply))
                        add(Triple(UiIcons.Copy, tr("کپی متن", "Copy text"), onCopy))
                        if(!comment.mine && config.allowReports && !comment.reportedByMe) add(Triple(UiIcons.Flag, tr("گزارش نظر", "Report comment"), onReport))
                    }
                    actions.forEachIndexed { index, (icon, label, action) ->
                        if(index > 0) HorizontalDivider(Modifier.padding(start = 52.dp), color = colors.outlineVariant.copy(alpha = .5f))
                        SheetActionRow(icon, label, colors.onSurface, action)
                    }
                    if(comment.mine && config.allowDelete) {
                        HorizontalDivider(Modifier.padding(start = 52.dp), color = colors.outlineVariant.copy(alpha = .5f))
                        SheetActionRow(UiIcons.Trash, tr("حذف نظر", "Delete comment"), colors.error, onDelete)
                    }
                }
            }
            Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = colors.surface) {
                Text(tr("انصراف", "Cancel"), Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onDismiss).padding(16.dp),
                    style = MaterialTheme.typography.titleMedium, color = colors.primary, fontWeight = FontWeight.Bold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

@Composable private fun SheetActionRow(icon: Int, label: String, ink: Color, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        AppIcon(icon, null, Modifier.size(20.dp), ink)
        Text(label, style = MaterialTheme.typography.bodyLarge, color = ink)
    }
}

@Composable private fun CommentReportSheet(onDismiss: () -> Unit, onReport: (CommentReportReason) -> Unit) {
    val colors = MaterialTheme.colorScheme
    ReedanceBottomSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr("گزارش نظر", "Report comment"), Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.titleLarge)
            Text(tr("چرا این نظر رو گزارش می‌کنی؟ گزارش‌ها ناشناسن.", "Why are you reporting this comment? Reports are anonymous."),
                Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = colors.surface) {
                Column {
                    CommentReportReason.entries.forEachIndexed { index, reason ->
                        if(index > 0) HorizontalDivider(Modifier.padding(start = 52.dp), color = colors.outlineVariant.copy(alpha = .5f))
                        SheetActionRow(UiIcons.Flag, tr(reason.fa, reason.en), colors.onSurface) { onReport(reason) }
                    }
                }
            }
            Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = colors.surface) {
                Text(tr("انصراف", "Cancel"), Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onDismiss).padding(16.dp),
                    style = MaterialTheme.typography.titleMedium, color = colors.primary, fontWeight = FontWeight.Bold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

/** Choosing the display name (the comment composer and the account tab): 2…maxNameLength characters. */
@Composable internal fun CommentNameDialog(current: String, config: CommentsConfig, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }
    val valid = normalizeCommentName(name, config)
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(tr("نام نمایشی", "Display name")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("این نام کنار نظرهات نشون داده می‌شه.", "This name is shown next to your comments."),
                    style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(name, { if(it.length <= config.maxNameLength + 10) name = it }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text(tr("مثلاً سارا", "e.g. Sara")) }, shape = InsetControlShape,
                    supportingText = { Text("${JalaliText.digits(name.trim().length, LocalFa.current)}/${JalaliText.digits(config.maxNameLength, LocalFa.current)}") })
            }
        },
        confirmButton = { PressTextButton({ valid?.let(onSave) }, enabled = valid != null) { Text(tr("ذخیره", "Save")) } },
        dismissButton = { PressTextButton(onDismiss) { Text(tr("انصراف", "Cancel")) } })
}
