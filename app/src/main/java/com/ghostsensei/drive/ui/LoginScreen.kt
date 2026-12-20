package com.ghostsensei.drive.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.R
import com.ghostsensei.drive.data.ApiCredentials
import androidx.compose.material.icons.filled.Language
import androidx.compose.foundation.clickable
import androidx.compose.material3.RadioButton
import com.ghostsensei.drive.data.UiLocale
import com.ghostsensei.drive.td.AuthController
import com.ghostsensei.drive.td.AuthUi
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.td.CodeChannel
import com.ghostsensei.drive.td.LoginAuth
import kotlinx.coroutines.delay
import org.drinkless.tdlib.TdApi

@Composable
fun LoginScreen() {
    val api by Graph.prefs.api.collectAsState()
    val td by Graph.td.collectAsState()
    val fatal by Graph.fatal.collectAsState()
    var editKeys by rememberSaveable { mutableStateOf(false) }
    // v2.9.24: opened from the backup card when the built-in api_id fails at login
    var ownApi by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // v2.9.49 (Shakti: "add account galti se khul jaaye to back jaane ka option nahi hai"): while an
        // add-account login is pending, every login step offers a way BACK to the account the person came
        // from - the half-made add is cancelled, nothing is logged in or out, the previous account is
        // exactly as it was. Not shown on a first-ever login or the change-number flow (no pending add).
        val ctx = LocalContext.current
        val addFrom = remember { com.ghostsensei.drive.data.Accounts.pendingAddFrom(ctx) }
        val activeAcc = remember { com.ghostsensei.drive.data.Accounts.activeId(ctx) }
        if (addFrom != null && activeAcc != addFrom) {
            androidx.activity.compose.BackHandler { Graph.cancelAddAccount() }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                TextButton(onClick = { Graph.cancelAddAccount() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp))
                    Text(tr("Back to my account", "Mere account pe wapas", "\u092e\u0947\u0930\u0947 \u0905\u0915\u093e\u0909\u0902\u091f \u092a\u0930 \u0935\u093e\u092a\u0938"))
                }
            }
        }
        // v2.9.8: language button (globe) on the login screen, before anything else
        val uiLocale by Graph.prefs.uiLocale.collectAsState()
        val langChosen by Graph.prefs.langChosen.collectAsState()
        var showLangDialog by rememberSaveable { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { showLangDialog = true }) {
                Icon(Icons.Filled.Language, null, Modifier.size(18.dp)); Spacer(Modifier.size(6.dp)); Text(uiLocale.nativeName)
            }
        }
        if (showLangDialog) LanguageDialog(uiLocale, onDismiss = { showLangDialog = false }) { l ->
            showLangDialog = false
            Graph.prefs.chooseLanguage(l)
        }
        Image(painterResource(R.drawable.ic_ghost_big), null, modifier = Modifier.size(96.dp))
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            stringResource(R.string.login_tagline),
            style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // v2.9.8: "unlimited*" in the tagline → the small note.
        Text(
            stringResource(R.string.login_limits_note),
            style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        CreditFooter()
        Spacer(Modifier.height(20.dp))
        // v2.9.7: Terms & Conditions + Privacy Policy must be accepted before any login step is shown.
        // The "Continue with Telegram" button stays disabled until the box is ticked; the choice is saved in
        // encrypted prefs and reset on logout.
        // v2.9.8: first launch → pick the app language before terms and login (English is the default).
        if (!langChosen) {
            LanguagePickerCard(uiLocale) { l -> Graph.prefs.chooseLanguage(l) }
            return@Column
        }
        val termsOk by Graph.prefs.termsAccepted.collectAsState()
        if (!termsOk) {
            TermsAgreementCard(TermsText.continueTelegram(), onAccept = { Graph.prefs.acceptTerms() })
            Spacer(Modifier.height(12.dp))
            return@Column
        }
        if (fatal != null) {
            StepCard("Problem") { Text(fatal ?: "") }
            return@Column
        }
        val client = td
        val hasBuiltIn = remember { Graph.prefs.hasBuiltInApi }
        // v2.7: built-in API credentials → no api_id/api_hash fields at all (phone → OTP → 2FA password).
        // Own keys ("Use your own API ID") live in Settings > Advanced. Without built-in keys the v2.6 step stays.
        if (LoginAuth.showApiFields(api, hasBuiltIn, editKeys) || ownApi) {
            ApiStep(initial = api) { creds ->
                val fallback = ownApi   // v2.9.24: the built-in api_id failed and the person typed their own
                editKeys = false
                ownApi = false
                if (api == null && !fallback) {
                    Graph.prefs.saveApi(creds)
                    Graph.startTd(creds)
                } else Graph.changeCredentials(creds)
            }
            return@Column
        }
        if (client == null) {
            CircularProgressIndicator(); return@Column
        }
        LoginSteps(client.login, showChangeKeys = !hasBuiltIn, onChangeKeys = { editKeys = true }, onUseOwnApi = { ownApi = true })
    }
}

/**
 * The phone → code → 2FA steps for one [AuthController]. Split out of [LoginScreen] (2.9.11 QA) so the steps can be
 * rendered and tapped in tests with a fake TDLib; emits its children into the caller's Column.
 */
@Composable
internal fun LoginSteps(
    login: AuthController,
    showChangeKeys: Boolean,
    onChangeKeys: () -> Unit,
    onUseOwnApi: (() -> Unit)? = null,
) {
    val auth by login.auth.collectAsState()
    val error by login.error.collectAsState()
    // v2.9.24: built-in api_id refused by Telegram → backup card with the own-API guide (login itself is unchanged)
    if (onUseOwnApi != null && LoginAuth.apiBroken(error)) {
        ApiFallbackCard(onUseOwnApi)
        Spacer(Modifier.height(12.dp))
    }
    // v2.9.8: one auth query at a time; every button below is disabled while one is on its way to Telegram.
    val pending by login.pending.collectAsState()
    val busy = pending != null
    val changingNumber by login.changingNumber.collectAsState()
    when (val a = auth) {
        AuthUi.Starting, AuthUi.Closed, AuthUi.Ready -> {
            CircularProgressIndicator()
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.login_connecting))
        }
        AuthUi.LoggingOut -> {
            CircularProgressIndicator()
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.login_logging_out))
        }
        AuthUi.WaitPhone -> PhoneStep(busy = busy) { phone -> login.submitPhone(phone) }
        // "Number badlo": new number typed on top of the current step; TDLib takes setAuthenticationPhoneNumber here.
        else -> if (changingNumber && AuthController.canChangeNumber(a)) {
            PhoneStep(
                initial = (a as? AuthUi.WaitCode)?.phone?.filter { it.isDigit() }?.let { if (it.isNotEmpty()) "+$it" else null } ?: "+91",
                busy = busy, onCancel = { login.cancelChangeNumber() },
            ) { phone -> login.submitPhone(phone) }
        } else when (a) {
            is AuthUi.WaitCode -> OtpStep(
                a, busy = busy,
                onResend = { secondsLeft -> login.resend(secondsLeft) },
                onBack = { login.startChangeNumber() },
            ) { code -> login.submitCode(code) }
            is AuthUi.WaitPassword -> PasswordStep(
                a, busy = busy,
                onSubmit = { pw -> login.submitPassword(pw) },
                onForgot = { onSent -> login.requestPasswordRecovery(onSent) },
                onRecover = { code, newPw -> login.recoverPassword(code, newPw) },
                onBack = { login.startChangeNumber() },
                clearError = { login.clearError() },
            )
            AuthUi.WaitEmail -> CodeStep(
                title = "Email",
                help = tr(
                    "Telegram wants an email address for this login. Enter your email; a code will come there.",
                    "Telegram is login ke liye email maang raha hai. Apna email daalo, us pe code aayega.",
                    "Telegram इस लॉगिन के लिए ईमेल माँग रहा है। अपना ईमेल डालें, उस पर कोड आएगा।",
                ),
                label = "Email", keyboard = KeyboardType.Email, busy = busy, onBack = { login.startChangeNumber() },
            ) { email -> login.submitEmail(email) }
            is AuthUi.WaitEmailCode -> CodeStep(
                title = tr("Email code", "Email code", "ईमेल कोड"),
                help = tr("A code was sent to ${a.pattern}. Enter it.", "${a.pattern} pe code aaya hai, woh daalo.", "${a.pattern} पर कोड आया है, वह डालें।"),
                label = "Code", busy = busy, onBack = { login.startChangeNumber() },
            ) { code -> login.submitEmailCode(code) }
            AuthUi.WaitRegistration -> StepCard(stringResource(R.string.login_no_account_title)) {
                Text(tr(
                    "This number has no Telegram account. Create one in the Telegram app first, then log in here.",
                    "Pehle Telegram app mein account banao, phir yahan login karo.",
                    "पहले Telegram ऐप में अकाउंट बनाएँ, फिर यहाँ लॉगिन करें।",
                ))
                TextButton(onClick = { login.startChangeNumber() }, enabled = !busy) { Text(tr("Back", "Wapas", "वापस")) }
            }
            is AuthUi.WaitOtherDevice -> StepCard(tr("Confirm on your other device", "Doosre device pe confirm karo", "दूसरे डिवाइस पर पुष्टि करें")) {
                Text(tr(
                    "Open Telegram on a device where you are already logged in: Settings > Devices > Link Desktop Device, and scan / open this link:",
                    "Jis phone mein Telegram pehle se login hai, wahan Settings > Devices > Link Desktop Device kholo aur ye link scan/kholo:",
                    "जिस फ़ोन में Telegram पहले से लॉगिन है, वहाँ Settings > Devices > Link Desktop Device खोलें और यह लिंक स्कैन/खोलें:",
                ))
                if (a.link.isNotBlank()) SelectionContainer { Text(a.link, style = MaterialTheme.typography.bodySmall) }
                TextButton(onClick = { login.logOut() }, enabled = !busy) { Text(tr("Back", "Wapas", "वापस")) }
            }
            else -> Unit
        }
    }
    if (error != null) {
        Spacer(Modifier.height(12.dp))
        Text(error ?: "", color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
    }
    Spacer(Modifier.height(16.dp))
    if (auth != AuthUi.Ready && showChangeKeys) TextButton(onClick = onChangeKeys) { Text(stringResource(R.string.login_change_keys)) }
}

@Composable
private fun StepCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun ApiFallbackCard(onUseOwnApi: () -> Unit) {
    StepCard(com.ghostsensei.drive.ai.tr("Default API ID isn't working", "Default API ID kaam nahi kar rahi", "डिफ़ॉल्ट API ID काम नहीं कर रही")) {
        Text(
            com.ghostsensei.drive.ai.tr(
                "Telegram isn't letting Ghost Drive's built-in API ID work right now. You can use your own API ID, it takes 2 minutes:\n1. Open my.telegram.org and log in with your Telegram number\n2. Go to \"API development tools\" and create an app with any name\n3. Copy api_id and api_hash from there and enter them in the next step",
                "Telegram ne Ghost Drive ki built-in API ID abhi nahi chalne di. Aap apni API ID daal sakte ho, 2 minute ka kaam hai:\n1. my.telegram.org kholo, apne Telegram number se login karo\n2. \"API development tools\" pe jao, koi bhi app ka naam daal ke create karo\n3. api_id aur api_hash wahan se copy karke agle step mein daalo",
                "Telegram ने Ghost Drive की built-in API ID अभी नहीं चलने दी। आप अपनी API ID डाल सकते हैं, 2 मिनट का काम है:\n1. my.telegram.org खोलें, अपने Telegram नंबर से लॉगिन करें\n2. \"API development tools\" पर जाएं, कोई भी ऐप नाम डालकर बनाएं\n3. api_id और api_hash वहीं से कॉपी करके अगले स्टेप में डालें",
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        Button(onClick = onUseOwnApi, modifier = Modifier.fillMaxWidth()) {
            Text(com.ghostsensei.drive.ai.tr("Use my own API ID", "Apni API ID daalo", "अपनी API ID डालें"))
        }
    }
}

@Composable
private fun ApiStep(initial: ApiCredentials?, onDone: (ApiCredentials) -> Unit) {
    val ctx = LocalContext.current
    var id by rememberSaveable { mutableStateOf(initial?.apiId?.toString() ?: "") }
    var hash by rememberSaveable { mutableStateOf(initial?.apiHash ?: "") }
    StepCard(stringResource(R.string.login_step1_title)) {
        Text(
            stringResource(R.string.login_step1_help),
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedButton(onClick = {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://my.telegram.org/apps"))) }
        }) {
            Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp)); Spacer(Modifier.size(8.dp)); Text(stringResource(R.string.login_open_my_tg))
        }
        OutlinedTextField(
            id, { id = it.filter { c -> c.isDigit() } }, label = { Text("api_id") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(hash, { hash = it.trim() }, label = { Text("api_hash") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        val valid = id.toIntOrNull() != null && hash.length >= 16
        Text(
            stringResource(R.string.login_keys_note),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = { onDone(ApiCredentials(id.toInt(), hash)) }, enabled = valid, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.login_continue)) }
    }
}

@Composable
private fun PhoneStep(initial: String = "+91", busy: Boolean = false, onCancel: (() -> Unit)? = null, onSubmit: (String) -> Unit) {
    var phone by rememberSaveable(initial) { mutableStateOf(initial) }
    StepCard(stringResource(R.string.login_step2_title)) {
        Text(stringResource(R.string.login_step2_help))
        OutlinedTextField(
            phone, { phone = it.filter { c -> c.isDigit() || c == '+' } }, label = { Text("Phone (+91…)") }, singleLine = true,
            enabled = !busy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth(),
        )
        // v2.9.8: disabled (with a spinner) while the number is on its way, so a second tap can't send it twice.
        BusyButton(stringResource(R.string.login_send_code), busy = busy, enabled = phone.count { it.isDigit() } >= 8, modifier = Modifier.fillMaxWidth()) { onSubmit(phone) }
        if (onCancel != null) TextButton(onClick = onCancel, enabled = !busy) { Text(tr("Back", "Wapas", "वापस")) }
    }
}

/** v2.9.8: a button that shows a small spinner and can't be tapped while [busy]. */
@Composable
private fun BusyButton(text: String, busy: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(onClick = { if (!busy) onClick() }, enabled = enabled && !busy, modifier = modifier) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.size(8.dp))
        }
        Text(text)
    }
}

@Composable
private fun CodeStep(
    title: String, help: String, label: String, keyboard: KeyboardType = KeyboardType.Number, busy: Boolean = false,
    onBack: () -> Unit, onSubmit: (String) -> Unit,
) {
    var v by rememberSaveable(title) { mutableStateOf("") }
    StepCard(title) {
        Text(help)
        OutlinedTextField(
            v, { v = it.trim() }, label = { Text(label) }, singleLine = true, enabled = !busy,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard), modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, enabled = !busy) { Text(stringResource(R.string.login_change_number)) }
            Spacer(Modifier.weight(1f))
            BusyButton(stringResource(R.string.login_verify), busy = busy, enabled = v.isNotBlank()) { onSubmit(v) }
        }
    }
}

/** OTP step: "code kahan gaya" (app / SMS / call / email, number masked), code box, resend with timer. */
@Composable
private fun OtpStep(a: AuthUi.WaitCode, busy: Boolean, onResend: (secondsLeft: Int) -> Unit, onBack: () -> Unit, onSubmit: (String) -> Unit) {
    val ctx = LocalContext.current
    var v by rememberSaveable(a.channel, a.phone, a.epoch) { mutableStateOf("") }
    // Resend timer: Telegram's own timeout, else 60 s. Restarts only when TDLib sends a new WaitCode (new code sent).
    var left by remember(a.epoch) { mutableIntStateOf(if (a.timeoutSec > 0) a.timeoutSec else 60) }
    LaunchedEffect(a.epoch) { while (left > 0) { delay(1000); left-- } }
    val masked = LoginAuth.maskPhone(a.phone)
    val max = LoginAuth.codeMax(a)
    StepCard(stringResource(R.string.login_step3_title)) {
        Text(LoginAuth.whereSent(a.channel, masked))
        if (a.channel == CodeChannel.FRAGMENT && a.fragmentUrl.isNotBlank()) {
            OutlinedButton(onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(a.fragmentUrl))) } }) { Text("fragment.com") }
        }
        OutlinedTextField(
            v,
            { s ->
                val n = s.filter { it.isDigit() }.take(max)
                val wasComplete = LoginAuth.codeComplete(v, a)
                v = n
                // v2.9.8: the code goes by itself once it has Telegram's exact length (typed, not on recomposition).
                if (a.lengthKnown && !wasComplete && LoginAuth.codeComplete(n, a) && !busy) onSubmit(n)
            },
            label = { Text("Code (${a.length})") }, singleLine = true, enabled = !busy,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, enabled = !busy) { Text(stringResource(R.string.login_change_number)) }
            Spacer(Modifier.weight(1f))
            BusyButton(stringResource(R.string.login_verify), busy = busy, enabled = LoginAuth.codeComplete(v, a)) { onSubmit(v) }
        }
        LoginAuth.nextLine(a.nextChannel)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (left > 0) {
            Text(
                tr("Resend in ", "Dobara bhejo ", "दोबारा भेजें ") + LoginAuth.timerText(left),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (LoginAuth.canResend(a, left, busy = false)) {
            TextButton(onClick = { onResend(left) }, enabled = !busy) { Text(LoginAuth.resendLabel(a.nextChannel)) }
        } else {
            // Telegram offers no other way to resend: a fresh code comes by sending the number again.
            Text(
                tr("No code? Tap \"Change number\" and send the number again.",
                    "Code nahi aaya? \"Number badlo\" dabao aur number phir se bhejo.",
                    "कोड नहीं आया? \"नंबर बदलें\" दबाएँ और नंबर फिर से भेजें।"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 2-Step Verification: password (hint, eye), "Forgot password?" → recovery code from the recovery email. */
@Composable
private fun PasswordStep(
    a: AuthUi.WaitPassword,
    busy: Boolean = false,
    onSubmit: (String) -> Unit,
    onForgot: (onSent: () -> Unit) -> Unit,
    onRecover: (code: String, newPassword: String) -> Unit,
    onBack: () -> Unit,
    clearError: () -> Unit,
) {
    var pw by rememberSaveable { mutableStateOf("") }
    var show by rememberSaveable { mutableStateOf(false) }
    var recovering by rememberSaveable { mutableStateOf(false) }
    var recCode by rememberSaveable { mutableStateOf("") }
    var newPw by rememberSaveable { mutableStateOf("") }
    if (!recovering) StepCard(stringResource(R.string.login_2fa_title)) {
        Text(tr(
            "You have set a Two-Step Verification password in Telegram. Enter it to finish logging in.",
            "Tumne Telegram mein Two-Step Verification password lagaya hai. Login poora karne ke liye woh daalo.",
            "आपने Telegram में Two-Step Verification पासवर्ड लगाया है। लॉगिन पूरा करने के लिए वह डालें।",
        ))
        if (a.hint.isNotBlank()) Text("Hint: " + a.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
            pw, { pw = it }, label = { Text("Password") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            trailingIcon = { IconButton(onClick = { show = !show }) { Icon(if (show) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, "Show") } },
        )
        BusyButton(stringResource(R.string.login_btn), busy = busy, enabled = pw.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { onSubmit(pw) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, enabled = !busy) { Text(stringResource(R.string.login_change_number)) }
            Spacer(Modifier.weight(1f))
            if (a.hasRecovery) TextButton(onClick = { onForgot { recovering = true } }, enabled = !busy) { Text(tr("Forgot password?", "Password bhool gaye?", "पासवर्ड भूल गए?")) }
        }
        if (!a.hasRecovery) Text(
            tr("No recovery email is set, so the password can't be reset from here.",
                "Recovery email nahi laga, isliye password yahan se reset nahi hoga.",
                "रिकवरी ईमेल नहीं लगा, इसलिए पासवर्ड यहाँ से रीसेट नहीं होगा।"),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else StepCard(tr("Recovery code", "Recovery code", "रिकवरी कोड")) {
        Text(tr(
            "Telegram sent a code to ${a.recoveryPattern.ifBlank { "your recovery email" }}. Enter it. A new password is optional (empty = 2-Step Verification off).",
            "Telegram ne ${a.recoveryPattern.ifBlank { "recovery email" }} pe code bheja hai, woh daalo. Naya password daalna optional hai (khaali = 2-Step band).",
            "Telegram ने ${a.recoveryPattern.ifBlank { "रिकवरी ईमेल" }} पर कोड भेजा है, वह डालें। नया पासवर्ड वैकल्पिक है (खाली = 2-Step बंद)।",
        ))
        OutlinedTextField(
            recCode, { s -> recCode = s.trim() }, label = { Text("Code") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            newPw, { newPw = it }, label = { Text(tr("New password (optional)", "Naya password (optional)", "नया पासवर्ड (वैकल्पिक)")) }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { recovering = false; clearError() }, enabled = !busy) { Text(tr("Back", "Wapas", "वापस")) }
            Spacer(Modifier.weight(1f))
            BusyButton(stringResource(R.string.login_verify), busy = busy, enabled = recCode.isNotBlank()) { onRecover(recCode, newPw) }
        }
    }
}

/** v2.9.8: the app languages, native name + English name. v2.9.17: Indian group first, then an "International" header. */
@Composable
private fun LanguageList(selected: UiLocale, onPick: (UiLocale) -> Unit) {
    Column {
        UiLocale.indian.forEach { l -> LanguageListRow(l, selected, onPick) }
        Text(
            "🌍 " + stringResource(R.string.set_lang_international),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp),
        )
        UiLocale.world.forEach { l -> LanguageListRow(l, selected, onPick) }
    }
}

@Composable
private fun LanguageListRow(l: UiLocale, selected: UiLocale, onPick: (UiLocale) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onPick(l) }.padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = l == selected, onClick = { onPick(l) })
        Text(l.nativeName, fontWeight = if (l == selected) FontWeight.SemiBold else FontWeight.Normal)
        if (l.englishName != l.nativeName) {
            Spacer(Modifier.size(8.dp))
            Text(l.englishName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** v2.9.8: first screen of a new install — choose the language, then Continue (saved; Settings › Language still works). */
@Composable
private fun LanguagePickerCard(current: UiLocale, onDone: (UiLocale) -> Unit) {
    // v2.9.17: a phone set to one of the international languages (Spanish, Arabic, Japanese…) starts with it selected
    var pick by rememberSaveable { mutableStateOf(systemWorldLocale()?.name ?: current.name) }
    val sel = UiLocale.entries.firstOrNull { it.name == pick } ?: UiLocale.ENGLISH
    StepCard("Choose your language · भाषा चुनें") {
        LanguageList(sel) { pick = it.name }
        Button(onClick = { onDone(sel) }, modifier = Modifier.fillMaxWidth()) { Text("Continue · ${sel.nativeName}") }
    }
}

/** v2.9.17: the phone's own language when it is one of the International ones, else null. */
private fun systemWorldLocale(): UiLocale? = runCatching {
    UiLocale.fromTag(android.content.res.Resources.getSystem().configuration.locales[0].toLanguageTag())?.takeIf { it.international }
}.getOrNull()

@Composable
private fun LanguageDialog(current: UiLocale, onDismiss: () -> Unit, onPick: (UiLocale) -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Language · भाषा") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { LanguageList(current, onPick) } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}
