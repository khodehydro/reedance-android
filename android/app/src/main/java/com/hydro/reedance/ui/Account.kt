package com.hydro.reedance.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hydro.reedance.AppLog
import com.hydro.reedance.BuildConfig
import com.hydro.reedance.R
import com.hydro.reedance.account.*
import com.hydro.reedance.comments.JalaliText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Keeps what the account brings in step with the signed-in user (MainShell): the Premium days earned with invites are
 * read from the account server from startup on. Signing in itself happens only in Setup ([AccountSignIn]): the app is
 * not entered without an account, so nothing else asks for it (downloads no longer do).
 */
@Composable internal fun AccountSync() {
    val context = LocalContext.current
    val accountRepository = remember(context) { AccountServices.repository(context) }
    val session by accountRepository.session.collectAsStateWithLifecycle()
    LaunchedEffect(session) {
        val current = session
        if(current == null) com.hydro.reedance.domain.PremiumEntitlement.updateFromVerifiedInviteReward(null)
        else try { accountRepository.refreshInvites(current) } catch(cancelled: CancellationException) { throw cancelled } catch(_: Exception) {}
    }
}

/** The account stage's steps, in order (the header's progress follows their ordinal). */
private enum class AccountStep { PHONE, CODE, DONE }

/**
 * Setup, required to enter the app: on the brand blue the splash's logo (the same picture, size and place as the system
 * splash, so the hand-over is seamless) rises into the header, then the sheet with the mobile number (an Iranian SIM)
 * and an optional invite code slides up; next the SMS code, then a short welcome before [onSignedIn]. [intro] plays
 * the rise (first launch); without it (signed out, reduced motion) everything is in place at once.
 */
@Composable internal fun AccountSignIn(onSignedIn: () -> Unit, intro: Boolean) {
    val context = LocalContext.current
    val repository = remember(context) { AccountServices.repository(context) }
    val scope = rememberCoroutineScope()
    var digits by rememberSaveable { mutableStateOf("") }
    var invite by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var challenge by remember { mutableStateOf<OtpChallenge?>(null) }
    var step by remember { mutableStateOf(AccountStep.PHONE) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var welcome by remember { mutableStateOf<AccountSession?>(null) }
    // The terms and privacy policy: ticked once (kept on the device with its version), read in LegalSheet.
    var agreed by rememberSaveable { mutableStateOf(com.hydro.reedance.domain.LegalConsent.accepted(context)) }
    var legal by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val fa = LocalFa.current
    val phone = normalizeIranMobile(digits)
    val inviteCode = normalizeInviteCode(invite)
    val genericFailure = tr("انجام نشد؛ اتصال اینترنت رو بررسی کن و دوباره تلاش کن.", "That didn't work. Check your connection and try again.")

    fun message(e: AccountException): String = when(e.error) {
        AccountError.INVALID_PHONE -> if(fa) "این شمارهٔ موبایل ایرانی نیست." else "That isn't an Iranian mobile number."
        AccountError.INVALID_INVITE -> if(fa) "کد دعوت درست نیست؛ فقط حرف انگلیسی و عدد، ۴ تا ۱۶ نویسه." else "The invite code isn't valid: 4–16 letters and digits."
        AccountError.TOO_MANY_REQUESTS -> {
            val seconds = (((e.retryAtMs ?: System.currentTimeMillis()) - System.currentTimeMillis()) / 1000).coerceAtLeast(1)
            if(fa) "کمی صبر کن؛ ${JalaliText.digits(seconds.toInt(), true)} ثانیهٔ دیگه کد تازه بگیر." else "Please wait $seconds s before asking for a new code."
        }
        AccountError.WRONG_CODE -> e.attemptsLeft?.let { if(fa) "کد درست نیست؛ ${JalaliText.digits(it, true)} تلاش دیگه داری." else "Wrong code. $it tries left." }
            ?: if(fa) "کد درست نیست." else "Wrong code."
        AccountError.CODE_EXPIRED -> if(fa) "اعتبار کد تمام شده؛ کد تازه بگیر." else "The code has expired. Get a new one."
        AccountError.TOO_MANY_ATTEMPTS -> if(fa) "تلاش‌ها تمام شد؛ کد تازه بگیر." else "Too many tries. Get a new code."
        AccountError.NETWORK -> genericFailure
    }

    fun requestCode() {
        val number = phone ?: return
        if(!agreed) return
        com.hydro.reedance.domain.LegalConsent.accept(context)
        if(inviteCode == null) { error = message(AccountException(AccountError.INVALID_INVITE)); return }
        val current = challenge
        // Back from "Edit number" with the same number: the code already sent is still good.
        if(current != null && current.phone == number && System.currentTimeMillis() < current.expiresAtMs) {
            error = null; code = ""; step = AccountStep.CODE; return
        }
        if(loading) return
        loading = true; error = null
        scope.launch {
            try {
                challenge = repository.requestCode(number)
                code = ""
                step = AccountStep.CODE
            } catch(cancelled: CancellationException) { throw cancelled }
            catch(e: AccountException) { error = message(e) }
            catch(ignored: Exception) { error = genericFailure }
            finally { loading = false }
        }
    }

    fun verify(entered: String) {
        val current = challenge ?: return
        if(loading || entered.length < current.codeLength) return
        loading = true; error = null
        scope.launch {
            try {
                welcome = repository.verify(current, entered, inviteCode?.takeIf { it.isNotEmpty() })
                keyboard?.hide()
                step = AccountStep.DONE
                delay(1_400)
                onSignedIn()
            } catch(cancelled: CancellationException) { throw cancelled }
            catch(e: AccountException) {
                error = message(e); code = ""
                if(e.error == AccountError.CODE_EXPIRED || e.error == AccountError.TOO_MANY_ATTEMPTS) challenge = challenge?.copy(resendAtMs = 0L)
            }
            catch(ignored: Exception) { error = genericFailure }
            finally { loading = false }
        }
    }

    fun resend() {
        val number = challenge?.phone ?: return
        if(loading) return
        loading = true; error = null
        scope.launch {
            try { challenge = repository.requestCode(number); code = "" }
            catch(cancelled: CancellationException) { throw cancelled }
            catch(e: AccountException) { error = message(e) }
            catch(ignored: Exception) { error = genericFailure }
            finally { loading = false }
        }
    }

    fun back() {
        when(step) {
            AccountStep.CODE -> { step = AccountStep.PHONE; error = null; code = "" }
            AccountStep.PHONE -> Unit
            AccountStep.DONE -> Unit
        }
    }
    // Back on the number step is the system's (leaves the app): there is no way past the account.
    BackHandler(enabled = step == AccountStep.CODE) { back() }

    val reduced = LocalReducedMotion.current
    // The splash is plain blue (no logo), so the mascot is the first picture. 0: nothing yet; 1: the mascot appears at
    // the screen's centre; 2: it rises until it sits on the sheet; 3: the texts and the sheet appear.
    var stage by rememberSaveable { mutableIntStateOf(if(intro && !reduced) 0 else 3) }
    LaunchedEffect(Unit) {
        if(stage < 3) { delay(60); stage = 1; delay(560); stage = 2; delay(820); stage = 3 }
    }
    val appear by animateFloatAsState(if(stage >= 1) 1f else 0f, tween(if(reduced) 0 else 420, easing = LinearOutSlowInEasing), label = "Setup mascot")
    val rise by animateFloatAsState(if(stage >= 2) 1f else 0f, tween(if(reduced) 0 else 900, easing = FastOutSlowInEasing), label = "Setup logo rise")
    val reveal by animateFloatAsState(if(stage >= 3) 1f else 0f, tween(if(reduced) 0 else 520, easing = LinearOutSlowInEasing), label = "Setup reveal")
    var screenCenterY by remember { mutableFloatStateOf(Float.NaN) }
    val brand = colorResource(R.color.reedance_splash_background)
    Box(Modifier.fillMaxSize().background(brand).onGloballyPositioned { screenCenterY = it.positionInRoot().y + it.size.height / 2f }) {
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
        SetupHeader(step, canGoBack = step == AccountStep.CODE, onBack = { back() }, rise = rise, reveal = reveal,
            appear = appear, screenCenterY = screenCenterY)
        Surface(Modifier.weight(1f).fillMaxWidth().graphicsLayer {
            translationY = (1f - reveal) * size.height
            alpha = if(reveal == 0f) 0f else 1f
        }, shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), color = Color.White) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))) {
            // The step is composed once the sheet is coming up, so the keyboard opens with it, not under the logo.
            if(stage >= 3) AnimatedContent(step, Modifier.weight(1f), label = "account-step", transitionSpec = {
                if(reduced) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                else {
                    // Forward slides in from the reading end (left in Persian), like an iOS push.
                    val forward = targetState.ordinal > initialState.ordinal
                    val sign = (if(forward) 1 else -1) * (if(fa) -1 else 1)
                    (slideInHorizontally(tween(300)) { it * sign / 3 } + fadeIn(tween(220))) togetherWith
                        (slideOutHorizontally(tween(300)) { -it * sign / 3 } + fadeOut(tween(160)))
                }
            }) { current ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    when(current) {
                        AccountStep.PHONE -> PhoneStep(digits, { digits = phoneFieldDigits(it); error = null }, phone, invite,
                            { invite = it.take(24); error = null }, inviteCode, error, loading,
                            repository.isTest, agreed = agreed, onAgreed = { agreed = it }, onReadTerms = { legal = true },
                            onContinue = { requestCode() })
                        AccountStep.CODE -> challenge?.let { sent ->
                            CodeStep(sent, code, { entered ->
                                code = asciiDigits(entered).filter { it.isDigit() }.take(sent.codeLength); error = null
                                if(code.length == sent.codeLength) verify(code)
                            }, error, loading, onEditNumber = { back() }, onResend = { resend() }, onFillTest = { test -> code = test; verify(test) })
                        }
                        AccountStep.DONE -> DoneStep(welcome)
                    }
                }
            }
        }
        }
    }
    }
    if(legal) LegalSheet { legal = false }
}

/** `logo3_setup` (khodehydro/Drop): the white mascot, cut flat at the bottom so it peeks over the sheet. */
private val SetupMascotWidth = 116.dp
private const val SetupMascotAspect = 480f / 465f
/** Its size at the screen's centre, before it rises and settles at [SetupMascotWidth]. */
private const val SetupMascotCenterScale = 1.35f

/**
 * The blue band over the sheet: back (code → number) and "Step 1 of 3", the step's title, three steps (number, code,
 * ready) as segments that fill as the user moves on, and the setup mascot sitting on the sheet's edge. The mascot is
 * laid out there but first appears, larger, at the screen's centre ([appear]) and then rises into place ([rise]); the
 * texts fade in with the sheet ([reveal]).
 */
@Composable private fun SetupHeader(step: AccountStep, canGoBack: Boolean, onBack: () -> Unit, rise: Float, reveal: Float,
    appear: Float, screenCenterY: Float) {
    val reduced = LocalReducedMotion.current
    var logoCenterY by remember { mutableFloatStateOf(Float.NaN) }
    Column(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).graphicsLayer { alpha = reveal }, verticalAlignment = Alignment.CenterVertically) {
            if(canGoBack) PressIconButton(onBack) { AppIcon(UiIcons.Back, tr("بازگشت", "Back"), tint = Color.White) }
            else Spacer(Modifier.size(48.dp))
            Spacer(Modifier.weight(1f))
            Text(tr("مرحلهٔ ${JalaliText.digits(step.ordinal + 1, true)} از ۳", "Step ${step.ordinal + 1} of 3"),
                Modifier.padding(end = 12.dp), style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = .85f))
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).graphicsLayer {
            alpha = reveal
            translationY = (1f - reveal) * 12.dp.toPx()
        }, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(when(step) {
                AccountStep.PHONE -> tr("به ری‌دنس خوش آمدی", "Welcome to Reedance")
                AccountStep.CODE -> tr("تأیید شماره", "Confirm your number")
                AccountStep.DONE -> tr("همه‌چیز آماده‌ست", "All set")
            }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = Color.White, textAlign = TextAlign.Center)
            Row(Modifier.widthIn(max = 280.dp).fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AccountStep.entries.forEach { segment ->
                    val fill by animateFloatAsState(if(segment.ordinal <= step.ordinal) 1f else 0f,
                        tween(if(reduced) 0 else 420), label = "Setup step $segment")
                    Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(Color.White.copy(alpha = .22f))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(fill).clip(CircleShape).background(Color.White))
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        // Laid out at its final place, its flat bottom on the sheet; drawn from the screen's centre until it has risen.
        Box(Modifier.width(SetupMascotWidth).aspectRatio(SetupMascotAspect)
            .onGloballyPositioned { logoCenterY = it.positionInRoot().y + it.size.height / 2f }.graphicsLayer {
                val measured = !logoCenterY.isNaN() && !screenCenterY.isNaN()
                alpha = if(measured) appear else 0f
                if(measured) translationY = (screenCenterY - logoCenterY) * (1f - rise)
                // Pops in at the centre (a little under its centre size), then shrinks to its place as it rises.
                val centre = SetupMascotCenterScale * (.82f + .18f * appear)
                val scale = centre + (1f - centre) * rise
                scaleX = scale; scaleY = scale
            }, contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.reedance_setup_mascot), null, Modifier.fillMaxSize())
        }
    }
}

@Composable private fun StepHeader(title: String, subtitle: String, icon: @Composable () -> Unit) {
    Spacer(Modifier.height(12.dp))
    icon()
    Spacer(Modifier.height(20.dp))
    Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
    Spacer(Modifier.height(8.dp))
    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    Spacer(Modifier.height(28.dp))
}

/**
 * `912 345 6789` while typing (`۹۱۲ ۳۴۵ ۶۷۸۹` in the Persian interface: Setup shows the number in Persian digits); the
 * field keeps only the 10 national ASCII digits, so validation and the account server never see Persian ones. Same
 * length either way, so the cursor mapping is the same.
 */
private class PhoneGrouping(private val persian: Boolean) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val grouped = groupPhoneDigits(raw).let { if(persian) JalaliText.digits(it, true) else it }
        return TransformedText(AnnotatedString(grouped), object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int = when {
                offset <= 3 -> offset
                offset <= 6 -> offset + 1
                else -> offset + 2
            }.coerceAtMost(groupPhoneDigits(raw).length)
            override fun transformedToOriginal(offset: Int): Int = when {
                offset <= 3 -> offset
                offset <= 7 -> offset - 1
                else -> offset - 2
            }.coerceIn(0, raw.length)
        })
    }
}

@Composable private fun PhoneStep(digits: String, onDigits: (String) -> Unit, phone: String?, invite: String,
    onInvite: (String) -> Unit, inviteCode: String?, error: String?, loading: Boolean,
    test: Boolean, agreed: Boolean, onAgreed: (Boolean) -> Unit, onReadTerms: () -> Unit, onContinue: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    // After the sheet has slid up.
    LaunchedEffect(Unit) { delay(600); runCatching { focus.requestFocus() }; keyboard?.show() }
    Spacer(Modifier.height(20.dp))
    Text(tr("با شمارهٔ موبایل وارد شو", "Sign in with your mobile number"), Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black)
    Spacer(Modifier.height(6.dp))
    Text(tr("کد تأیید به این شماره پیامک می‌شه.", "We'll text a code to this number."),
        Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    Spacer(Modifier.height(22.dp))
    SetupFieldLabel(tr("شمارهٔ موبایل", "Mobile number"), tr("الزامی", "Required"), required = true)
    val invalid = digits.length == 10 && phone == null || digits.isNotEmpty() && !digits.startsWith("9")
    val label = tr("شمارهٔ موبایل", "Mobile number")
    val fa = LocalFa.current
    val phoneGrouping = remember(fa) { PhoneGrouping(persian = fa) }
    // The field's own text is already in Persian digits (not only the drawn one), so what is typed shows ۰…۹ on every
    // phone and keyboard; [phoneFieldDigits] turns it back into the 10 ASCII digits the app keeps.
    val shownDigits = if(fa) JalaliText.digits(digits, true) else digits
    // Without the number itself: whether the field holds Persian digits, to check it from logcat (tag Reedance).
    LaunchedEffect(digits.length, fa) {
        if(digits.isNotEmpty()) AppLog.d("setup", "phone field: ${digits.length} digits, fa=$fa, shown in Persian=${shownDigits.none { it in '0'..'9' }}")
    }
    Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = colors.surfaceContainer,
        border = if(invalid) BorderStroke(1.5.dp, colors.error) else null) {
        // Phone numbers read left to right in both languages.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("🇮🇷", fontSize = 22.sp)
                Spacer(Modifier.width(8.dp))
                Text(if(fa) "+۹۸" else "+98", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(12.dp))
                VerticalDivider(Modifier.height(28.dp), color = colors.outlineVariant)
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if(digits.isEmpty()) Text(if(fa) "۹۱۲ ۳۴۵ ۶۷۸۹" else "912 345 6789", style = MaterialTheme.typography.titleLarge, color = colors.onSurfaceVariant.copy(alpha = .45f))
                    BasicTextField(shownDigits, onDigits, Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = label },
                        singleLine = true, enabled = !loading,
                        textStyle = MaterialTheme.typography.titleLarge.copy(color = colors.onSurface, textDirection = TextDirection.Ltr, letterSpacing = 1.sp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if(phone != null) onContinue() }),
                        visualTransformation = phoneGrouping, cursorBrush = SolidColor(colors.primary))
                }
                if(phone != null) AppIcon(UiIcons.CheckFilled, null, Modifier.size(20.dp), FreeGreen)
            }
        }
    }
    // A line under the field only when it says something (wrong number, or the operator); the placeholder is the example.
    when {
        invalid -> tr("این شمارهٔ موبایل ایرانی نیست؛ با ۹ شروع می‌شه و ۱۰ رقمه.", "That isn't an Iranian mobile number: 10 digits starting with 9.")
        phone != null -> iranOperator(phone)?.let { (persian, english) -> tr("سیم‌کارت $persian", "$english SIM") } ?: tr("شمارهٔ معتبر", "Valid number")
        else -> null
    }?.let { hint ->
        Text(hint, Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp), style = MaterialTheme.typography.bodySmall,
            color = if(invalid) colors.error else FreeGreen)
    }

    Spacer(Modifier.height(20.dp))
    // The invite code: optional, always in view (a friend's code; the friend gets Premium days for it).
    SetupFieldLabel(tr("کد دعوت", "Invite code"), tr("اختیاری", "Optional"), required = false)
    val inviteInvalid = inviteCode == null
    Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = colors.surfaceContainer,
        border = if(inviteInvalid) BorderStroke(1.5.dp, colors.error) else null) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconBadge(UiIcons.Gift, UiTint.Orange, 32.dp)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if(invite.isEmpty()) Text("RDXXXXXX", style = MaterialTheme.typography.titleMedium, color = colors.onSurfaceVariant.copy(alpha = .45f),
                        letterSpacing = 2.sp)
                    BasicTextField(invite, onInvite, Modifier.fillMaxWidth().semantics { contentDescription = "Invite code" }, singleLine = true,
                        enabled = !loading,
                        textStyle = MaterialTheme.typography.titleMedium.copy(color = colors.onSurface, textDirection = TextDirection.Ltr, letterSpacing = 2.sp),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii,
                            imeAction = ImeAction.Done, autoCorrectEnabled = false),
                        keyboardActions = KeyboardActions(onDone = { if(phone != null && inviteCode != null) onContinue() }),
                        cursorBrush = SolidColor(colors.primary))
                }
            }
            if(!inviteInvalid && invite.isNotBlank()) AppIcon(UiIcons.CheckFilled, null, Modifier.size(20.dp), FreeGreen)
        }
    }
    if(inviteInvalid) Text(tr("فقط حرف انگلیسی و عدد، ۴ تا ۱۶ نویسه.", "Letters and digits only, 4–16 characters."),
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp), style = MaterialTheme.typography.bodySmall, color = colors.error)
    error?.let { Text(it, Modifier.fillMaxWidth().padding(top = 14.dp), style = MaterialTheme.typography.bodyMedium, color = colors.error, textAlign = TextAlign.Center) }
    Spacer(Modifier.height(24.dp))
    LegalAgreement(agreed, onAgreed, onReadTerms)
    Spacer(Modifier.height(16.dp))
    AccountButton(tr("دریافت کد تأیید", "Send code"), enabled = phone != null && inviteCode != null && agreed, loading = loading, onClick = onContinue)
    if(test) {
        Spacer(Modifier.height(16.dp))
        TestNotice(tr("نسخهٔ آزمایشی: تا آماده شدن سرور پیامکی فرستاده نمی‌شه و کد تأیید در صفحهٔ بعد نشون داده می‌شه.",
            "Test version: no SMS is sent until the server is ready; the code is shown on the next page."))
        // Which build this is, to check that a phone runs the latest code.
        Text("${BuildConfig.VERSION_NAME} · ${BuildConfig.GIT_COMMIT}", Modifier.fillMaxWidth().padding(top = 8.dp),
            style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
    }
    Spacer(Modifier.height(24.dp))
}

/**
 * Setup's consent: a tick box («قوانین رو خوندم و می‌پذیرم») that the code button waits for, and the link that opens
 * the whole privacy policy and terms (LegalSheet), including the note on alcohol, cigarettes and the like in songs.
 */
@Composable private fun LegalAgreement(agreed: Boolean, onAgreed: (Boolean) -> Unit, onReadTerms: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val label = tr("سیاست حریم خصوصی و شرایط استفاده رو خوندم و می‌پذیرم", "I have read and accept the privacy policy and terms of use")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Checkbox, onClickLabel = label) { onAgreed(!agreed) }
            .padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(24.dp).clip(RoundedCornerShape(7.dp))
                .background(if(agreed) UiTint.Blue else Color.Transparent)
                .border(BorderStroke(1.6.dp, if(agreed) UiTint.Blue else colors.outline), RoundedCornerShape(7.dp)),
                contentAlignment = Alignment.Center) {
                if(agreed) AppIcon(UiIcons.Check, null, Modifier.size(14.dp), tint = Color.White)
            }
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
        }
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onReadTerms).padding(start = 50.dp, end = 14.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppIcon(UiIcons.ShieldCheck, null, Modifier.size(16.dp), tint = UiTint.Blue)
            Text(tr("خوندن متن کامل", "Read the full text"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = UiTint.Blue)
        }
    }
}

@Composable private fun CodeStep(challenge: OtpChallenge, code: String, onCode: (String) -> Unit, error: String?, loading: Boolean,
    onEditNumber: () -> Unit, onResend: () -> Unit, onFillTest: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val fa = LocalFa.current
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(challenge.id) { delay(350); runCatching { focus.requestFocus() }; keyboard?.show() }
    val now by produceState(System.currentTimeMillis(), challenge.id) {
        while(true) { value = System.currentTimeMillis(); delay(1_000) }
    }
    fun clock(ms: Long): String {
        val seconds = (ms / 1000).coerceAtLeast(0)
        return JalaliText.digits("${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}", fa)
    }
    StepHeader(tr("کد تأیید رو وارد کن", "Enter the code"),
        tr("کد ${JalaliText.digits(challenge.codeLength, true)} رقمی به ${displayPhone(challenge.phone, true)} پیامک شد.",
            "We texted a ${challenge.codeLength}-digit code to ${displayPhone(challenge.phone, false)}.")) {
        Surface(Modifier.size(84.dp), shape = CircleShape, color = colors.primary.copy(alpha = .12f), contentColor = colors.primary) {
            Box(contentAlignment = Alignment.Center) { AppIcon(UiIcons.CommentFilled, null, Modifier.size(36.dp)) }
        }
    }
    Text(tr("ویرایش شماره", "Edit number"), Modifier.clip(InsetControlShape).clickable(role = Role.Button, onClick = onEditNumber)
        .padding(horizontal = 10.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge, color = colors.primary)
    Spacer(Modifier.height(18.dp))
    // One hidden field drives the boxes, so paste and SMS autofill fill all of them at once.
    val label = tr("کد تأیید", "Verification code")
    BasicTextField(code, onCode, Modifier.focusRequester(focus).semantics { contentDescription = label }, enabled = !loading, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
        decorationBox = { inner ->
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Box(contentAlignment = Alignment.Center) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(challenge.codeLength) { index ->
                        val active = index == code.length && !loading
                        val ink = when { error != null -> colors.error; active -> colors.primary; else -> colors.outlineVariant }
                        Box(Modifier.size(width = 52.dp, height = 62.dp).background(colors.surfaceContainer, RoundedCornerShape(14.dp))
                            .border(if(active || error != null) 2.dp else 1.dp, ink, RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center) {
                            Text(code.getOrNull(index)?.let { JalaliText.digits(it.toString(), fa) } ?: "",
                                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                // The real text field, invisible: it keeps focus, IME and paste.
                Box(Modifier.size(1.dp).alpha(0f)) { inner() }
            } }
        })
    Spacer(Modifier.height(14.dp))
    when {
        loading -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp)
        error != null -> Text(error, style = MaterialTheme.typography.bodyMedium, color = colors.error, textAlign = TextAlign.Center)
        now < challenge.expiresAtMs -> Text(tr("اعتبار کد: ${clock(challenge.expiresAtMs - now)}", "Code valid for ${clock(challenge.expiresAtMs - now)}"),
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        else -> Text(tr("اعتبار کد تمام شده؛ کد تازه بگیر.", "The code has expired. Get a new one."), style = MaterialTheme.typography.bodySmall, color = colors.error)
    }
    Spacer(Modifier.height(18.dp))
    if(now < challenge.resendAtMs) Text(tr("ارسال دوباره کد تا ${clock(challenge.resendAtMs - now)}", "Resend code in ${clock(challenge.resendAtMs - now)}"),
        style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
    else Text(tr("ارسال دوباره کد", "Resend code"), Modifier.clip(InsetControlShape).clickable(role = Role.Button, enabled = !loading, onClick = onResend)
        .padding(horizontal = 10.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge, color = colors.primary, fontWeight = FontWeight.Bold)
    challenge.testCode?.let { test ->
        Spacer(Modifier.height(22.dp))
        Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = PremiumGold.copy(alpha = .12f)) {
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(tr("کد آزمایشی", "Test code"), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(JalaliText.digits(test, fa), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black, letterSpacing = 6.sp)
                    }
                    Text(tr("تا آماده شدن سرور، پیامک فرستاده نمی‌شه.", "No SMS is sent until the server is ready."),
                        style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
                PressTextButton({ onFillTest(test) }, enabled = !loading) { Text(tr("وارد کن", "Fill in"), fontWeight = FontWeight.Bold) }
            }
        }
    }
    Spacer(Modifier.height(24.dp))
}

@Composable private fun DoneStep(session: AccountSession?) {
    val colors = MaterialTheme.colorScheme
    Spacer(Modifier.height(72.dp))
    Surface(Modifier.size(96.dp), shape = CircleShape, color = FreeGreen.copy(alpha = .14f), contentColor = FreeGreen) {
        Box(contentAlignment = Alignment.Center) { AppIcon(UiIcons.CheckFilled, null, Modifier.size(44.dp)) }
    }
    Spacer(Modifier.height(22.dp))
    Text(if(session?.newAccount == true) tr("حسابت ساخته شد!", "Your account is ready!") else tr("خوش برگشتی!", "Welcome back!"),
        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
    Spacer(Modifier.height(8.dp))
    session?.let {
        Text(displayPhone(it.phone, LocalFa.current), style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
    }
}

/** A field's name over it, with a "required" (blue) or "optional" (grey) pill. */
@Composable private fun SetupFieldLabel(title: String, badge: String, required: Boolean) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Text(badge, Modifier.clip(CircleShape).background(if(required) colors.primary.copy(alpha = .12f) else colors.surfaceContainerHigh)
            .padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall,
            color = if(required) colors.primary else colors.onSurfaceVariant)
    }
}

/** The full-width iOS action with a spinner while waiting. */
@Composable private fun AccountButton(text: String, enabled: Boolean, loading: Boolean, onClick: () -> Unit) {
    PressButton(onClick, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = enabled && !loading, shape = InsetControlShape) {
        if(loading) CircularProgressIndicator(Modifier.size(20.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
        else Text(text, fontWeight = FontWeight.Bold)
    }
}

@Composable private fun TestNotice(text: String) {
    Surface(Modifier.fillMaxWidth(), shape = GroupedCardShape, color = PremiumGold.copy(alpha = .12f)) {
        Text(text, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Settings: who is signed in and sign out, or the way in. */
@Composable internal fun AccountSettingsSection() {
    val context = LocalContext.current
    val repository = remember(context) { AccountServices.repository(context) }
    val session by repository.session.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    val fa = LocalFa.current
    SettingsSection(tr("حساب کاربری", "Account")) {
        val signedIn = session
        if(signedIn != null) {
            SettingsAction(UiIcons.User, displayPhone(signedIn.phone, fa),
                if(repository.isTest) tr("آزمایشی", "Test") else null) {}
            SettingsDivider()
            SettingsAction(UiIcons.LockOpen, tr("خروج از حساب", "Sign out")) { confirm = true }
        }
    }
    if(confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text(tr("خروج از حساب؟", "Sign out?")) },
        text = { Text(tr("آهنگ‌های دریافت‌شده می‌مونن؛ برای ادامهٔ استفاده از ری‌دنس باید دوباره با شمارهٔ موبایل وارد بشی.", "Your songs stay; to keep using Reedance you'll sign in again with your mobile number.")) },
        confirmButton = { PressTextButton({
            confirm = false
            repository.signOut()
            com.hydro.reedance.data.Notices.show(if(fa) "از حساب خارج شدی." else "Signed out.", com.hydro.reedance.data.NoticeKind.SUCCESS)
        }) { Text(tr("خروج", "Sign out"), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { PressTextButton({ confirm = false }) { Text(tr("انصراف", "Cancel")) } })
}
