package com.ghostsensei.drive.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.R
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.core.TermsInfo
import com.ghostsensei.drive.ui.theme.Brand

/** v2.9.7: the Terms & Conditions shown before login (English is the binding version). */
object TermsText {
    fun title(): String = tr("Terms & Conditions", "Terms & Conditions", "नियम और शर्तें")
    fun versionLine(): String = tr(
        "Version ${TermsInfo.VERSION} · Effective ${TermsInfo.DATE}",
        "Version ${TermsInfo.VERSION} · Lagu: ${TermsInfo.DATE}",
        "संस्करण ${TermsInfo.VERSION} · लागू: ${TermsInfo.DATE}",
    )
    fun intro(): String = tr(
        "Please read and accept these terms before you log in.",
        "Login se pehle ye terms padho aur accept karo.",
        "लॉगिन करने से पहले ये शर्तें पढ़ें और स्वीकार करें।",
    )

    /** (heading, body) pairs. Keep in sync with assets/legal/app_terms.md and the site's /terms page. */
    fun sections(): List<Pair<String, String>> = listOf(
        tr("1. What Ghost Drive is", "1. Ghost Drive kya hai", "1. Ghost Drive क्या है") to tr(
            "Ghost Drive is a client app. It connects to your own Telegram account using Telegram's official API and library. The developer runs no servers that store your files and hosts none of your data.",
            "Ghost Drive ek client app hai. Ye Telegram ki official API aur library se aapke apne Telegram account se judta hai. Developer ka koi server aapki files nahi rakhta, aur aapka koi data developer ke paas host nahi hota.",
            "Ghost Drive एक क्लाइंट ऐप है। यह Telegram की आधिकारिक API और लाइब्रेरी से आपके अपने Telegram अकाउंट से जुड़ता है। डेवलपर का कोई सर्वर आपकी फ़ाइलें नहीं रखता और आपका कोई डेटा होस्ट नहीं करता।",
        ),
        tr("2. Your files stay in your Telegram", "2. Files aapke Telegram mein hi rehti hain", "2. फ़ाइलें आपके Telegram में ही रहती हैं") to tr(
            "All your files and data are stored only in your own Telegram account (your Saved Messages and your own chats). Ghost Drive deletes a file from your Telegram only when you choose \"Delete permanently\" (or \"Empty Bin\") and confirm; that can't be undone. \"Move to Bin\" and the 30-day auto-clean only take it out of Ghost Drive, and the file stays in your Telegram.",
            "Aapki saari files aur data sirf aapke apne Telegram account mein save hote hain (Saved Messages aur aapki apni chats). Ghost Drive Telegram se file sirf tab delete karta hai jab aap \"Delete permanently\" (ya \"Empty Bin\") chunkar confirm karo; ye wapas nahi hota. \"Move to Bin\" aur 30 din wali safai sirf Ghost Drive se hatati hai.",
            "आपकी सभी फ़ाइलें और डेटा सिर्फ़ आपके अपने Telegram अकाउंट में सेव होते हैं (Saved Messages और आपकी अपनी चैट)। Ghost Drive Telegram से फ़ाइल सिर्फ़ तब डिलीट करता है जब आप \"Delete permanently\" (या \"Empty Bin\") चुनकर पुष्टि करें; यह वापस नहीं होता। \"Move to Bin\" और 30 दिन की सफ़ाई सिर्फ़ Ghost Drive से हटाती है।",
        ),
        tr("3. Your content, your responsibility", "3. Aapka content, aapki zimmedari", "3. आपका कंटेंट, आपकी ज़िम्मेदारी") to tr(
            "You alone are responsible for everything you upload, save, share or stream with Ghost Drive.",
            "Ghost Drive se jo bhi aap upload, save, share ya stream karte ho, uski poori zimmedari sirf aapki hai.",
            "Ghost Drive से आप जो भी अपलोड, सेव, शेयर या स्ट्रीम करते हैं, उसकी पूरी ज़िम्मेदारी सिर्फ़ आपकी है।",
        ),
        tr("4. No illegal or copyrighted content", "4. Illegal ya copyrighted content nahi", "4. अवैध या कॉपीराइट वाला कंटेंट नहीं") to tr(
            "Do not upload, store or share illegal content, or copyrighted content (films, shows, music, software, etc.) that you have no right to use.",
            "Illegal content, ya aisa copyrighted content (films, shows, music, software wagairah) jiska aapke paas haq nahi hai, upload, store ya share mat karo.",
            "अवैध कंटेंट, या ऐसा कॉपीराइट वाला कंटेंट (फ़िल्में, शो, संगीत, सॉफ़्टवेयर आदि) जिसका आपको अधिकार नहीं है, अपलोड, स्टोर या शेयर न करें।",
        ),
        tr("5. Limitation of liability", "5. Developer zimmedar nahi", "5. डेवलपर ज़िम्मेदार नहीं") to tr(
            "The developer is not liable for any copyright violation, misuse of the app, or the actions of any third party, including anyone you share a link with.",
            "Kisi bhi copyright violation, app ke galat istemaal, ya kisi third party (jaise jisse aap link share karte ho) ke kaam ke liye developer zimmedar nahi hai.",
            "किसी भी कॉपीराइट उल्लंघन, ऐप के गलत इस्तेमाल, या किसी तीसरे पक्ष (जैसे जिसके साथ आप लिंक शेयर करते हैं) के काम के लिए डेवलपर ज़िम्मेदार नहीं है।",
        ),
        tr("6. Provided \"as is\"", "6. App \"jaisa hai waisa\"", "6. ऐप \"जैसा है वैसा\"") to tr(
            "The app is provided \"as is\", without any warranty. Keep your own backup of anything important.",
            "App \"jaisa hai waisa\" diya gaya hai, bina kisi warranty ke. Zaroori files ka apna backup rakho.",
            "ऐप \"जैसा है वैसा\" दिया गया है, बिना किसी वारंटी के। ज़रूरी फ़ाइलों का अपना बैकअप रखें।",
        ),
        tr("7. Telegram's terms apply", "7. Telegram ke terms bhi lagu", "7. Telegram की शर्तें भी लागू") to tr(
            "Telegram's own Terms of Service apply to your account and your files. Ghost Drive is an independent app and is not made or endorsed by Telegram.",
            "Aapke account aur files par Telegram ke apne Terms of Service lagu hote hain. Ghost Drive ek alag (independent) app hai, Telegram ka banaya ya approve kiya hua nahi.",
            "आपके अकाउंट और फ़ाइलों पर Telegram की अपनी सेवा की शर्तें लागू होती हैं। Ghost Drive एक स्वतंत्र ऐप है, Telegram द्वारा बनाया या समर्थित नहीं।",
        ),
        tr("8. Changes to these terms", "8. Terms mein badlav", "8. शर्तों में बदलाव") to tr(
            "The developer may update these terms. When they change, the app will ask you to agree again.",
            "Developer in terms ko update kar sakta hai. Badalne par app aapse dobara agree karwayega.",
            "डेवलपर इन शर्तों को अपडेट कर सकता है। बदलाव होने पर ऐप आपसे दोबारा सहमति लेगा।",
        ),
        tr("9. Ghost AI", "9. Ghost AI", "9. Ghost AI") to tr(
            "You alone are responsible for what you search, ask, upload or analyse with Ghost AI. AI replies can be wrong — check important things yourself. A video is sent to the AI service only when you tap to allow it for that video.",
            "Ghost AI se jo bhi aap search, poochhte, upload ya analyse karte ho, uski poori zimmedari sirf aapki hai. AI ke jawab galat ho sakte hain — zaroori baatein khud check karo. Koi video AI service ko tabhi jaata hai jab aap us video ke liye allow dabate ho.",
            "Ghost AI से आप जो भी सर्च करते, पूछते, अपलोड या विश्लेषण करते हैं, उसकी पूरी ज़िम्मेदारी सिर्फ़ आपकी है। AI के जवाब गलत हो सकते हैं — ज़रूरी बातें खुद जाँचें। कोई वीडियो AI सेवा को तभी भेजा जाता है जब आप उस वीडियो के लिए अनुमति देते हैं।",
        ),
    )

    fun englishNote(): String = tr(
        "",
        "Kisi bhi farak ki halat mein English version maana jayega.",
        "किसी भी अंतर की स्थिति में अंग्रेज़ी संस्करण मान्य होगा।",
    )
    fun checkbox(): String = tr(
        "I agree to the Terms & Conditions and Privacy Policy",
        "I agree to the Terms & Conditions and Privacy Policy (main sahmat hoon)",
        "मैं नियम और शर्तों (Terms & Conditions) और गोपनीयता नीति (Privacy Policy) से सहमत हूँ",
    )
    fun privacyLabel(): String = tr("Privacy Policy", "Privacy Policy", "गोपनीयता नीति")
    fun fullTermsLabel(): String = tr("Full Terms", "Poore Terms", "पूरी शर्तें")
    fun continueTelegram(): String = tr("Continue with Telegram", "Continue with Telegram", "Telegram के साथ आगे बढ़ें (Continue)")
    fun agreeContinue(): String = tr("Agree & continue", "Agree karke aage badho", "सहमत होकर आगे बढ़ें")
    fun tickFirst(): String = tr(
        "Tick the box above to continue.",
        "Aage badhne ke liye upar wala box tick karo.",
        "आगे बढ़ने के लिए ऊपर वाला बॉक्स टिक करें।",
    )
}

private fun openUrl(ctx: android.content.Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/**
 * v2.9.7: the agreement card. The [buttonText] button stays DISABLED until the checkbox is ticked;
 * [onAccept] is called only from that enabled button.
 */
@Composable
fun TermsAgreementCard(buttonText: String, onAccept: () -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var checked by rememberSaveable { mutableStateOf(false) }
    Card(modifier.fillMaxWidth().testTag("terms_card"), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(TermsText.title(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(TermsText.versionLine(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(TermsText.intro(), style = MaterialTheme.typography.bodyMedium)
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for ((head, body) in TermsText.sections()) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(head, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    TermsText.englishNote().takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    TermsText.privacyLabel(), color = Brand.Violet, fontWeight = FontWeight.SemiBold,
                    textDecoration = TextDecoration.Underline, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.clickable { openUrl(ctx, TermsInfo.PRIVACY_URL) }.padding(vertical = 6.dp),
                )
                Text(
                    TermsText.fullTermsLabel(), color = Brand.Violet, fontWeight = FontWeight.SemiBold,
                    textDecoration = TextDecoration.Underline, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.clickable { openUrl(ctx, TermsInfo.TERMS_URL) }.padding(vertical = 6.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().testTag("terms_checkbox_row")
                    .toggleable(value = checked, role = Role.Checkbox, onValueChange = { checked = it }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.testTag("terms_checkbox"))
                Spacer(Modifier.width(8.dp))
                Text(TermsText.checkbox(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            }
            Button(
                onClick = { if (TermsInfo.canContinue(checked)) onAccept() },
                enabled = TermsInfo.canContinue(checked),
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("terms_continue"),
            ) { Text(buttonText, fontWeight = FontWeight.SemiBold) }
            if (!checked) Text(
                TermsText.tickFirst(), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * v2.9.7: phones that were already logged in before 2.9.7 (or after a terms version change) see this once.
 * Agreeing opens the Drive; "Log out" signs out of Telegram on this phone only (nothing in Telegram is deleted).
 */
@Composable
fun TermsGateScreen(onAccept: () -> Unit, onLogout: () -> Unit) {
    var askLogout by rememberSaveable { mutableStateOf(false) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(8.dp))
            Image(painterResource(R.drawable.ic_ghost_big), null, modifier = Modifier.size(72.dp))
            Text("Ghost Drive", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(16.dp))
            TermsAgreementCard(TermsText.agreeContinue(), onAccept)
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { askLogout = true }) {
                Text(tr("Don't agree? Log out", "Agree nahi? Log out karo", "सहमत नहीं? लॉग आउट करें"))
            }
            CreditFooter()
        }
    }
    if (askLogout) AlertDialog(
        onDismissRequest = { askLogout = false },
        title = { Text(tr("Log out?", "Log out karein?", "लॉग आउट करें?")) },
        text = {
            Text(tr(
                "You need to agree to the terms to use Ghost Drive. Logging out only signs this phone out; nothing in your Telegram is deleted.",
                "Ghost Drive use karne ke liye terms se agree karna zaroori hai. Log out sirf is phone se sign out karega; aapke Telegram mein kuch delete nahi hoga.",
                "Ghost Drive इस्तेमाल करने के लिए शर्तों से सहमत होना ज़रूरी है। लॉग आउट सिर्फ़ इस फ़ोन से साइन आउट करेगा; आपके Telegram में कुछ डिलीट नहीं होगा।",
            ))
        },
        confirmButton = { TextButton(onClick = { askLogout = false; onLogout() }) { Text(tr("Log out", "Log out", "लॉग आउट")) } },
        dismissButton = { TextButton(onClick = { askLogout = false }) { Text(tr("Cancel", "Cancel", "रद्द करें")) } },
    )
}
