package com.ghostsensei.drive.ui.bots

import com.ghostsensei.drive.bots.BotUpdated
import com.ghostsensei.drive.bots.BotSmartSearch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.foundation.selection.toggleable
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.tr
import com.ghostsensei.drive.bots.BotCategory
import com.ghostsensei.drive.bots.BotEntry
import com.ghostsensei.drive.bots.BotFilter
import com.ghostsensei.drive.bots.BotFolderCap
import com.ghostsensei.drive.bots.BotFolderPlan
import com.ghostsensei.drive.bots.BotFolders
import com.ghostsensei.drive.bots.BotPhotoLoader
import com.ghostsensei.drive.bots.BotText
import com.ghostsensei.drive.bots.BotsRepository
import com.ghostsensei.drive.bots.BotsStore
import com.ghostsensei.drive.bots.FreeTag
import com.ghostsensei.drive.data.UiLocale
import com.ghostsensei.drive.ui.rememberRestorableLazyListState
import kotlinx.coroutines.launch

internal fun botLang(): String = when (val l = runCatching { Graph.prefs.uiLocale.value }.getOrDefault(UiLocale.ENGLISH)) {
    UiLocale.ENGLISH -> "en"
    UiLocale.HINGLISH -> "hinglish"
    UiLocale.HINDI -> "hi"
    else -> l.tag
}

fun openBotInTelegram(context: Context, username: String) {
    fun go(link: String): Boolean = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).apply { if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }); true
    } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }
    if (!go("tg://resolve?domain=$username")) go("https://t.me/$username")
}

fun copyBotUsername(context: Context, username: String) {
    val text = "@" + username.trim().removePrefix("@")
    runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("Telegram username", text))
    }
    runCatching { android.widget.Toast.makeText(context, tr("Username copied", "Username copy ho gaya", "यूज़रनेम कॉपी हो गया"), android.widget.Toast.LENGTH_SHORT).show() }
}

private const val FOLD_AT = 4

@Composable
fun BotsScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val store = remember { BotsStore.get(context) }
    val st by BotsRepository.state.collectAsState()
    val starred by store.starred.collectAsState()
    val adult by store.adultAnswer.collectAsState()
    val scope = rememberCoroutineScope()
    val lang = remember { botLang() }
    var chip by rememberSaveable { mutableStateOf(BotFilter.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var detail by remember { mutableStateOf<String?>(null) }
    var folders by remember { mutableStateOf(false) }
    var pulled by remember { mutableStateOf(false) }
    val expanded = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    val listState = rememberRestorableLazyListState("bots_list_$chip")

    // Silent refresh on open never triggers the PullToRefreshBox spinner (`pulled` stays false)
    LaunchedEffect(Unit) { BotsRepository.refresh(context) }

    val cats = remember(st.dir, adult) { BotFilter.visible(st.dir, adult == true) }
    if (chip != BotFilter.ALL && cats.none { it.id == chip }) chip = BotFilter.ALL
    val plainShown = remember(cats, chip, query) { BotFilter.search(BotFilter.forChip(cats, chip), query, lang) }
    val natural = remember(query) { BotSmartSearch.isNaturalQuery(query) }
    var smart by remember { mutableStateOf<List<BotCategory>?>(null) }
    var smartOnline by remember { mutableStateOf(false) }
    LaunchedEffect(query, cats, chip) {
        smart = null; smartOnline = false
        val q = query.trim()
        if (q.isEmpty() || (!natural && plainShown.isNotEmpty())) return@LaunchedEffect
        val pool = BotFilter.forChip(cats, chip)
        val local = withContext(Dispatchers.Default) { BotSmartSearch.local(pool, q) }
        smart = BotSmartSearch.asCategories(local)
        if (!natural || !com.ghostsensei.drive.ai.OnlineAi.ready) return@LaunchedEffect
        kotlinx.coroutines.delay(450)
        val key = BotSmartSearch.cacheKey(q, pool)
        val names = BotSmartSearch.cached(key) ?: withContext(Dispatchers.IO) {
            runCatching {
                val (list, flat) = BotSmartSearch.compactList(pool)
                val reply = kotlinx.coroutines.withTimeout(12_000) {
                    com.ghostsensei.drive.ai.OnlineAi.stream("", listOf(com.ghostsensei.drive.ai.OnlineAi.Turn(true, BotSmartSearch.prompt(q, list))), maxTokens = 400) { }
                }
                BotSmartSearch.parseAnswer(reply, flat).map { it.bot.username }.also { BotSmartSearch.remember(key, it) }
            }.getOrNull()
        }
        if (!names.isNullOrEmpty()) {
            smart = BotSmartSearch.asCategories(BotSmartSearch.merge(BotSmartSearch.fromUsernames(pool, names), local))
            smartOnline = true
        }
    }
    val shown = smart ?: plainShown

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Back", "Back", "वापस")) } },
                title = { Text(tr("Bots", "Bots", "बॉट्स"), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    IconButton(onClick = { searching = !searching; if (!searching) query = "" }) { Icon(Icons.Filled.Search, tr("Search", "Search", "खोजें")) }
                    IconButton(onClick = { folders = true }, enabled = cats.isNotEmpty()) {
                        Icon(Icons.Filled.CreateNewFolder, tr("Create Telegram folders", "Telegram folder banao", "Telegram फ़ोल्डर बनाएँ"))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (searching) {
                OutlinedTextField(query, { query = it.take(40) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    placeholder = { Text(tr("Search bots, or ask: \"bots to edit photos\"", "Bot dhundo ya pucho: \"photo edit ke liye bot\"", "बॉट खोजें या पूछें: \"फ़ोटो एडिट के लिए बॉट\"")) }, singleLine = true, shape = RoundedCornerShape(14.dp))
            }
            val updatedLabel = remember(st.dir?.updated) { BotUpdated.label(st.dir?.updated) }
            if (updatedLabel != null || (searching && smart != null)) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (updatedLabel != null) Text(tr("Updated: $updatedLabel", "Update hua: $updatedLabel", "अपडेट हुआ: $updatedLabel"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                if (searching && smart != null) Text(if (smartOnline) tr("✨ Ghost AI search", "✨ Ghost AI search", "✨ Ghost AI खोज") else tr("✨ Smart search", "✨ Smart search", "✨ स्मार्ट खोज"),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = BotFilter.ALL) {
                    FilterChip(chip == BotFilter.ALL, { chip = BotFilter.ALL }, label = { Text(tr("All", "Sab", "सभी") + " · " + cats.sumOf { it.bots.size }) })
                }
                items(cats, key = { it.id }) { c ->
                    FilterChip(chip == c.id, { chip = c.id }, label = { Text(BotText.categoryName(c, lang) + " · " + c.bots.size) })
                }
            }
            when {
                st.dir == null && st.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                st.dir == null -> Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(tr("Couldn't load the bot list. Check your internet.", "Bot list load nahi hui. Internet check karo.", "बॉट लिस्ट लोड नहीं हुई। इंटरनेट जाँचें।"))
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { scope.launch { BotsRepository.refresh(context, force = true) } }) { Text(tr("Try again", "Dobara try karo", "फिर कोशिश करें")) }
                }
                shown.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(tr("No bots found", "Koi bot nahi mila", "कोई बॉट नहीं मिला")) }
                else -> androidx.compose.material3.pulltorefresh.PullToRefreshBox(
                    // Spinner only shows on manual pull-to-refresh (`pulled == true`) and ALWAYS resets inside `finally { pulled = false }`
                    isRefreshing = pulled,
                    onRefresh = {
                        if (!pulled) {
                            pulled = true
                            scope.launch {
                                try {
                                    BotsRepository.refresh(context, force = true)
                                } finally {
                                    pulled = false
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                ) { LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
                    val starredBots = if (chip == BotFilter.ALL && query.isBlank()) BotsStarredLogic.pick(cats, starred) else emptyList()
                    if (starredBots.isNotEmpty()) {
                        item(key = "h_starred") {
                            Row(Modifier.padding(start = 4.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Star, null, tint = Color(0xFFFFC857), modifier = Modifier.size(16.dp))
                                Text(" " + tr("Starred", "Starred", "स्टार किए"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                Text("  " + starredBots.size, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        items(starredBots, key = { "starred/" + it.first.username }) { (sb, isAdult) ->
                            BotCard(sb, lang, true, adult = isAdult, onStar = { store.toggleStar(sb.username) }, onClick = { detail = sb.username })
                        }
                    }
                    shown.forEach { c ->
                        if (chip == BotFilter.ALL) item(key = "h_" + c.id) {
                            Row(Modifier.padding(start = 4.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(BotText.categoryName(c, lang), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                Text("  " + c.bots.size, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (c.adult) Text("  18+", color = Color(0xFFE5484D), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                        val openAll = chip != BotFilter.ALL || query.isNotBlank() || c.id in expanded
                        val visibleBots = if (openAll) c.bots else c.bots.take(FOLD_AT)
                        items(visibleBots, key = { c.id + "/" + it.username }) { b ->
                            BotCard(b, lang, b.username.lowercase() in starred, adult = b.adult || c.adult,
                                onStar = { store.toggleStar(b.username) }, onClick = { detail = b.username })
                        }
                        if (!openAll && c.bots.size > FOLD_AT) item(key = "more_" + c.id) {
                            TextButton(onClick = { expanded += c.id }, modifier = Modifier.padding(start = 4.dp)) {
                                Text(tr("Show all · ${c.bots.size}", "Sab dikhao · ${c.bots.size}", "सभी दिखाएँ · ${c.bots.size}"))
                            }
                        }
                    }
                } }
            }
        }
    }

    if (store.shouldAskAdult(st.dir)) AdultGateDialog(onAnswer = { store.setAdult(it) })

    detail?.let { u ->
        BotFilter.find(cats, u)?.let { (c, b) ->
            BotDetailSheet(b, c, lang, b.username.lowercase() in starred, onStar = { store.toggleStar(b.username) },
                onOpen = { openBotInTelegram(context, b.username) }, onDismiss = { detail = null })
        } ?: run { detail = null }
    }
    if (folders) FolderSheet(cats, lang, onDismiss = { folders = false })
}

@Composable
private fun BotAvatar(b: BotEntry, size: Int = 44) {
    val colors = listOf(Color(0xFF7C5CFF), Color(0xFF2F8CFF), Color(0xFF3FD0FF), Color(0xFFE0A526), Color(0xFF22C55E), Color(0xFFEC4899))
    val context = LocalContext.current
    val photo by produceState(BotPhotoLoader.cached(b.username), b.username) {
        if (value == null) value = BotPhotoLoader.load(context, b.username)
    }
    Box(Modifier.size(size.dp).clip(CircleShape).background(colors[(b.username.hashCode() and 0x7fffffff) % colors.size]), contentAlignment = Alignment.Center) {
        Text(b.name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "@", color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size / 2.4).sp)
        photo?.let { Image(it, contentDescription = null, modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop) }
    }
}

@Composable
private fun FreeChip(t: FreeTag) {
    val (txt, col) = when (t) {
        FreeTag.FREE -> tr("Free", "Free", "फ़्री") to Color(0xFF22C55E)
        FreeTag.FREEMIUM -> tr("Freemium", "Freemium", "फ़्रीमियम") to Color(0xFFE0A526)
        FreeTag.PAID -> tr("Paid", "Paid", "पेड") to Color(0xFFE5484D)
    }
    Text(txt, color = col, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(col.copy(alpha = 0.14f)).padding(horizontal = 6.dp, vertical = 2.dp))
}

@Composable
private fun BotCard(b: BotEntry, lang: String, starred: Boolean, adult: Boolean, onStar: () -> Unit, onClick: () -> Unit) {
    Surface(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f), shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            BotAvatar(b)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(b.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (b.badge) { Spacer(Modifier.width(4.dp)); Icon(Icons.Filled.Verified, tr("Verified", "Verified", "सत्यापित"), Modifier.size(15.dp), tint = Color(0xFF2F8CFF)) }
                    Spacer(Modifier.width(6.dp)); FreeChip(b.free)
                    if (adult) { Spacer(Modifier.width(4.dp)); Text("18+", color = Color(0xFFE5484D), fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                }
                Text("@" + b.username, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Text(BotText.description(b, lang), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onStar) {
                Icon(if (starred) Icons.Filled.Star else Icons.Filled.StarBorder, tr("Star", "Star", "स्टार"),
                    tint = if (starred) Color(0xFFFFC857) else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun BotDetailSheet(b: BotEntry, c: BotCategory, lang: String, starred: Boolean, onStar: () -> Unit, onOpen: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BotAvatar(b, 56)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(b.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        if (b.badge) { Spacer(Modifier.width(4.dp)); Icon(Icons.Filled.Verified, null, Modifier.size(18.dp), tint = Color(0xFF2F8CFF)) }
                    }
                    Text("@" + b.username + " · " + BotText.categoryName(c, lang), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp)); FreeChip(b.free)
                }
                IconButton(onClick = onStar) {
                    Icon(if (starred) Icons.Filled.Star else Icons.Filled.StarBorder, tr("Star", "Star", "स्टार"), tint = if (starred) Color(0xFFFFC857) else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(14.dp))
            Text(BotText.description(b, lang), style = MaterialTheme.typography.bodyMedium)
            val notes = BotText.notes(b, lang)
            if (notes.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFFE0A526).copy(alpha = 0.12f)).padding(12.dp)) {
                    Text("ℹ️", fontSize = 14.sp); Spacer(Modifier.width(8.dp))
                    Text(notes, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (b.adult || c.adult) {
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFFE5484D).copy(alpha = 0.12f)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Warning, null, tint = Color(0xFFE5484D), modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(tr("18+ · Use at your own risk", "18+ · Apne risk par use karein", "18+ · अपने जोखिम पर इस्तेमाल करें"), color = Color(0xFFE5484D), fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(tr("A third-party bot, not made by Ghost Drive. Ghost Drive never messages it for you.",
                "Ye bahar ka bot hai, Ghost Drive ka nahi. Ghost Drive aapki taraf se ise kuch nahi bhejta.",
                "यह बाहरी बॉट है, Ghost Drive का नहीं। Ghost Drive आपकी ओर से इसे कुछ नहीं भेजता।").let { if (b.official) tr("An official Telegram bot.", "Telegram ka official bot.", "Telegram का आधिकारिक बॉट।") else it },
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Button(onClick = onOpen, modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp)) {
                Text(tr("Open in Telegram", "Telegram mein kholo", "Telegram में खोलें"))
            }
            val ctx = LocalContext.current
            OutlinedButton(onClick = { copyBotUsername(ctx, b.username) }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(44.dp).testTag("bot_copy_username"),
                shape = RoundedCornerShape(14.dp)) {
                Text(tr("Copy username", "Username copy karo", "यूज़रनेम कॉपी करें"))
            }
            Spacer(Modifier.height(6.dp))
            Text(tr("Not opening in Telegram? Copy the username and search it in Telegram, or try another account.",
                "Telegram me nahi khul raha? Username copy karke Telegram search me dalo, ya dusre account se kholo.",
                "Telegram में नहीं खुल रहा? यूज़रनेम कॉपी करके Telegram सर्च में डालें, या दूसरे अकाउंट से खोलें।"),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun AdultGateDialog(onAnswer: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(tr("Are you 18 or older?", "Kya aap 18+ ho?", "क्या आप 18+ हैं?")) },
        text = { Text(tr("Some bot categories are 18+. They stay hidden unless you are 18 or older. Use them at your own risk.",
            "Kuch bot categories 18+ hain. Aap 18+ nahi ho to wo chhupi rahengi. Apne risk par use karein.",
            "कुछ बॉट कैटेगरी 18+ हैं। आप 18+ नहीं हैं तो वे छिपी रहेंगी। अपने जोखिम पर इस्तेमाल करें।")) },
        confirmButton = { TextButton(onClick = { onAnswer(true) }) { Text(tr("Yes, I'm 18+", "Haan, 18+ hun", "हाँ, 18+ हूँ")) } },
        dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text(tr("No", "Nahi", "नहीं")) } },
    )
}

@Composable
fun BotsAdultSettingRow(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember { BotsStore.get(context) }
    val adult by store.adultAnswer.collectAsState()
    Row(modifier.fillMaxWidth()
        .toggleable(value = adult == true, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = { store.setAdult(it) })
        .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        com.ghostsensei.drive.ui.settings.SettingsIcon(Icons.Filled.VerifiedUser); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(tr("Show 18+ bots", "18+ bots dikhao", "18+ बॉट दिखाएँ"), fontWeight = FontWeight.Medium)
            Text(tr("Only if you are 18 or older. Use at your own risk.", "Sirf 18+ ke liye. Apne risk par use karein.", "केवल 18+ के लिए। अपने जोखिम पर।"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = adult == true, onCheckedChange = null)
    }
}

@Composable
fun BotsStarredSection(onOpenBots: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember { BotsStore.get(context) }
    val starred by store.starred.collectAsState()
    val st by BotsRepository.state.collectAsState()
    val adult by store.adultAnswer.collectAsState()
    val lang = remember { botLang() }
    LaunchedEffect(starred.isNotEmpty()) { if (starred.isNotEmpty()) BotsRepository.refresh(context) }
    val bots = remember(st.dir, starred, adult) { BotFilter.starred(BotFilter.visible(st.dir, adult == true), starred) }
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        if (bots.isEmpty()) {
            Text(tr("No starred bots yet. Star bots in Bots.", "Abhi koi starred bot nahi. Bots mein star karo.", "अभी कोई स्टार बॉट नहीं। Bots में स्टार करें।"),
                Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = onOpenBots, modifier = Modifier.padding(horizontal = 16.dp)) { Text(tr("Open Bots", "Bots kholo", "Bots खोलें")) }
        } else bots.forEach { b ->
            BotCard(b, lang, true, adult = b.adult, onStar = { store.toggleStar(b.username) }, onClick = { openBotInTelegram(context, b.username) })
        }
    }
}

@Composable
fun starredBotsCount(): Int {
    val context = LocalContext.current
    val store = remember { BotsStore.get(context) }
    val starred by store.starred.collectAsState()
    return starred.size
}

private sealed interface FolderStep {
    data object Loading : FolderStep
    data class NoLogin(val msg: String) : FolderStep
    data class Pick(val limits: BotFolderPlan.Limits, val existing: List<BotFolderPlan.ExistingFolder>) : FolderStep
    data class Running(val what: String) : FolderStep
    data class Done(val r: BotFolders.Result) : FolderStep
}

@Composable
private fun FolderSheet(cats: List<BotCategory>, lang: String, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<FolderStep>(FolderStep.Loading) }
    var mode by rememberSaveable { mutableStateOf(BotFolderPlan.Mode.PER_CATEGORY) }
    var merge by rememberSaveable { mutableStateOf(true) }
    var picked by remember { mutableStateOf(cats.map { it.id }.toSet()) }
    var confirm by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val td = Graph.td.value
        step = if (td == null) FolderStep.NoLogin(tr("Log in to Telegram first.", "Pehle Telegram login karo.", "पहले Telegram में लॉग इन करें।"))
        else runCatching { FolderStep.Pick(BotFolders.limits(td), BotFolders.existing(td)) }
            .getOrElse { FolderStep.NoLogin(BotFolders.friendly(it)) }
    }

    ModalBottomSheet(onDismissRequest = { if (step !is FolderStep.Running) onDismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding()) {
            Text(tr("Telegram folders for bots", "Bots ke Telegram folder", "बॉट्स के Telegram फ़ोल्डर"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(tr("Puts the bots in folders in your Telegram. Nothing is sent to any bot.", "Bots aapke Telegram ke folders mein aa jayenge. Kisi bot ko kuch nahi bheja jata.",
                "बॉट्स आपके Telegram फ़ोल्डरों में आ जाएँगे। किसी बॉट को कुछ नहीं भेजा जाता।"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            when (val s = step) {
                FolderStep.Loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                is FolderStep.NoLogin -> Text(s.msg)
                is FolderStep.Running -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp); Spacer(Modifier.width(12.dp)); Text(s.what)
                }
                is FolderStep.Done -> FolderResultView(s.r, cats, lang, onDismiss)
                is FolderStep.Pick -> {
                    val chosen = cats.filter { it.id in picked }
                    val plan = BotFolderPlan.plan(chosen, mode, merge, s.existing, s.limits, cats)
                    val ownNames = BotFolderPlan.ownNames(cats)
                    val updates = plan.folders.count { it.existingId != null }
                    ModeRow(mode == BotFolderPlan.Mode.PER_CATEGORY, tr("One folder per category (recommended)", "Har category ka alag folder (best)", "हर कैटेगरी का अलग फ़ोल्डर")) { mode = BotFolderPlan.Mode.PER_CATEGORY }
                    ModeRow(mode == BotFolderPlan.Mode.SINGLE, tr("Everything in one \"Ghost Bots\" folder", "Sab ek \"Ghost Bots\" folder mein", "सब एक \"Ghost Bots\" फ़ोल्डर में")) { mode = BotFolderPlan.Mode.SINGLE }
                    Spacer(Modifier.height(8.dp))
                    Text(tr("You can add ${plan.freeSlots} more folders (Telegram allows ${s.limits.maxFolders}).",
                        "Aap ${plan.freeSlots} aur folder bana sakte ho (Telegram limit ${s.limits.maxFolders}).",
                        "आप ${plan.freeSlots} और फ़ोल्डर बना सकते हैं (Telegram सीमा ${s.limits.maxFolders})।"), fontWeight = FontWeight.SemiBold,
                        color = if (plan.freeSlots == 0) Color(0xFFE5484D) else MaterialTheme.colorScheme.primary)
                    Text(tr("This makes ${plan.newFolders} new" + (if (updates > 0) " and updates $updates" else "") + ".",
                        "Isse ${plan.newFolders} naye banenge" + (if (updates > 0) " aur $updates update honge" else "") + ".",
                        "इससे ${plan.newFolders} नए बनेंगे" + (if (updates > 0) " और $updates अपडेट होंगे" else "") + "।"), style = MaterialTheme.typography.bodySmall)
                    if (mode == BotFolderPlan.Mode.PER_CATEGORY) {
                        Row(Modifier.fillMaxWidth().toggleable(value = merge, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = { merge = it }).padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(tr("Put the ones that don't fit in \"Ghost More\"", "Jo fit na ho wo \"Ghost More\" mein", "जो न समाएँ वे \"Ghost More\" में"), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Switch(merge, null)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { picked = cats.map { it.id }.toSet() }) { Text(tr("Select all", "Sab chuno", "सब चुनें")) }
                        TextButton(onClick = { picked = emptySet() }) { Text(tr("Clear", "Hatao", "हटाएँ")) }
                    }
                    val folderOf = plan.folders.flatMap { f -> f.categoryIds.map { it to f } }.toMap()
                    cats.forEach { c ->
                        val f = folderOf[c.id]
                        Row(Modifier.fillMaxWidth().clickable { picked = if (c.id in picked) picked - c.id else picked + c.id }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(c.id in picked, { picked = if (it) picked + c.id else picked - c.id })
                            Column(Modifier.weight(1f)) {
                                Text(BotText.categoryName(c, lang) + " · " + c.bots.size)
                                val sub = when {
                                    c.id !in picked -> ""
                                    f == null -> tr("No room — won't be added", "Jagah nahi — nahi judega", "जगह नहीं — नहीं जुड़ेगा")
                                    else -> "→ " + f.name + (if (f.existingId != null) tr(" (update)", " (update)", " (अपडेट)") else "")
                                }
                                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.labelSmall, color = if (f == null) Color(0xFFE5484D) else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (s.existing.any { it.name in ownNames }) Text(tr("Your Ghost folders from last time will be updated, not doubled.", "Pichhli baar ke Ghost folder update honge, double nahi.", "पिछली बार के Ghost फ़ोल्डर अपडेट होंगे, दोहराए नहीं जाएँगे।"),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(14.dp))
                    Button(onClick = { confirm = true }, enabled = plan.folders.isNotEmpty(), modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp)) {
                        Text(tr("Create folders", "Folder banao", "फ़ोल्डर बनाएँ"))
                    }
                    if (confirm) AlertDialog(
                        onDismissRequest = { confirm = false },
                        title = { Text(tr("Create Telegram folders?", "Telegram folder banayein?", "Telegram फ़ोल्डर बनाएँ?")) },
                        text = { Text(plan.folders.joinToString("\n") { "• " + it.name + " (" + it.usernames.size + ")" + if (it.existingId != null) " ↻" else "" }) },
                        confirmButton = {
                            TextButton(onClick = {
                                confirm = false
                                val td = Graph.td.value ?: return@TextButton
                                BotFolderCap.cap = s.limits.chatsPerFolder
                                step = FolderStep.Running(tr("Starting…", "Shuru…", "शुरू…"))
                                scope.launch {
                                    val r = runCatching { BotFolders.apply(td, plan) { w -> step = FolderStep.Running(w) } }
                                        .getOrElse { BotFolders.Result(emptyList(), emptyList(), emptyList(), BotFolders.friendly(it)) }
                                    step = FolderStep.Done(r)
                                }
                            }) { Text(tr("Create", "Banao", "बनाएँ")) }
                        },
                        dismissButton = { TextButton(onClick = { confirm = false }) { Text(tr("Cancel", "Cancel", "रद्द करें")) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun ModeRow(selected: Boolean, label: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick); Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun FolderResultView(r: BotFolders.Result, cats: List<BotCategory>, lang: String, onDone: () -> Unit) {
    val ok = r.folders.count { it.ok }
    Text(tr("$ok of ${r.folders.size} folders done", "${r.folders.size} mein se $ok folder ho gaye", "${r.folders.size} में से $ok फ़ोल्डर हो गए"), fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(6.dp))
    r.folders.forEach { f ->
        Text((if (f.ok) "✅ " else "❌ ") + f.name + (if (f.ok) " — " + f.added + (if (f.created) tr(" bots", " bots", " बॉट") else tr(" bots (updated)", " bots (update)", " बॉट (अपडेट)")) else " — " + (f.error ?: "")),
            style = MaterialTheme.typography.bodySmall)
        if (f.dropped.isNotEmpty()) Text(tr("   Didn't fit (folder chat limit): ", "   Folder limit ki wajah se nahi aaye: ", "   फ़ोल्डर सीमा के कारण नहीं आए: ") + f.dropped.joinToString { "@$it" },
            style = MaterialTheme.typography.labelSmall, color = Color(0xFFE0A526))
    }
    r.limitNote?.let { Spacer(Modifier.height(6.dp)); Text(it, color = Color(0xFFE5484D), style = MaterialTheme.typography.bodySmall) }
    if (r.skippedCategories.isNotEmpty()) {
        Spacer(Modifier.height(6.dp))
        Text(tr("No room for: ", "Jagah nahi thi: ", "जगह नहीं थी: ") + r.skippedCategories.mapNotNull { id -> cats.firstOrNull { it.id == id }?.let { BotText.categoryName(it, lang) } }.joinToString(),
            style = MaterialTheme.typography.bodySmall, color = Color(0xFFE5484D))
    }
    if (r.botFailures.isNotEmpty()) {
        Spacer(Modifier.height(6.dp))
        Text(tr("Bots that couldn't be added:", "Ye bots nahi jud paaye:", "ये बॉट नहीं जुड़ पाए:"), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
        r.botFailures.forEach { Text("• @" + it.username + " — " + it.reason, style = MaterialTheme.typography.labelSmall) }
    }
    Spacer(Modifier.height(14.dp))
    Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text(tr("Done", "Ho gaya", "हो गया")) }
}

object BotsStarredLogic {
    fun pick(cats: List<BotCategory>, starred: Set<String>): List<Pair<BotEntry, Boolean>> {
        val seen = HashSet<String>()
        val out = ArrayList<Pair<BotEntry, Boolean>>()
        for (c in cats) for (bot in c.bots) {
            val u = bot.username.lowercase()
            if (u in starred && seen.add(u)) out.add(bot to (bot.adult || c.adult))
        }
        return out
    }
}
