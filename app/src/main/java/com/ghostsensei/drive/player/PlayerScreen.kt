package com.ghostsensei.drive.player

import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Brush
import com.ghostsensei.drive.ui.theme.Brand
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.res.stringResource
import androidx.media3.common.MimeTypes
import com.ghostsensei.drive.R
import kotlinx.coroutines.delay
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.TextureView
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.Forward5
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Replay30
import androidx.compose.material.icons.filled.Replay5
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.ai.tr
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.graphics.toArgb
import androidx.compose.material.icons.filled.PictureInPicture
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Search
import com.ghostsensei.drive.core.FileKind
import com.ghostsensei.drive.core.MetaCodec
import com.ghostsensei.drive.core.VideoBookmark
import com.ghostsensei.drive.core.formatBytes
import com.ghostsensei.drive.data.ItemEntity
import com.ghostsensei.drive.player.adjust.SmartAdjustOverlay
import com.ghostsensei.drive.player.adjust.SmartAdjustPanel
import com.ghostsensei.drive.player.adjust.rememberSmartAdjust
import com.ghostsensei.drive.ui.DriveViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

enum class AspectRatioMode(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    CROP("Crop"),
    STRETCH("Stretch"),
    RATIO_16_9("16:9"),
    RATIO_4_3("4:3"),
    ORIGINAL("Original"),
}

enum class SubBgStyle(val label: String) {
    OUTLINE("Outline"),
    SHADOW("Shadow"),
    BOX("Dark Box"),
    NONE("None"),
}

private enum class PlayerSheet {
    NONE, MORE, AUDIO, SUBTITLE, QUEUE, ASPECT, DISPLAY, BOOKMARK, INFO, TUTORIAL, SPEED, SLEEP, DRIVE_SUBS
}

/** v2.6: aspect mode names in the user's language (Fit / Fill / Zoom / Stretch / 16:9 / 4:3 / 100%). */
internal fun AspectRatioMode.title(): String = when (this) {
    AspectRatioMode.FIT -> tr("Fit", "Fit (poora)", "फ़िट")
    AspectRatioMode.FILL -> tr("Fill (crop)", "Fill (screen bhar do)", "भरें (क्रॉप)")
    AspectRatioMode.CROP -> tr("Zoom", "Zoom", "ज़ूम")
    AspectRatioMode.STRETCH -> tr("Stretch", "Stretch (kheench do)", "खींचें")
    AspectRatioMode.RATIO_16_9 -> "16:9"
    AspectRatioMode.RATIO_4_3 -> "4:3"
    AspectRatioMode.ORIGINAL -> tr("Original (85%)", "Original (85%)", "मूल (85%)")
}

internal fun SubBgStyle.title(): String = when (this) {
    SubBgStyle.OUTLINE -> tr("Outline", "Outline", "आउटलाइन")
    SubBgStyle.SHADOW -> tr("Shadow", "Shadow", "छाया")
    SubBgStyle.BOX -> tr("Dark box", "Kaala box", "काला बॉक्स")
    SubBgStyle.NONE -> tr("None", "Kuch nahi", "कुछ नहीं")
}

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    initialItem: ItemEntity,
    queue: List<ItemEntity>,
    vm: DriveViewModel?,
    onClose: () -> Unit,
    onShare: (ItemEntity) -> Unit,
    onOpenAi: () -> Unit,
    /**
     * v2.9.17 (Kanha: "Open with" from the gallery showed only half the player): non-null = a phone file / link handed
     * over by another app. The SAME full player runs (all controls, gestures, 2x–4x, effects); only Drive/Telegram-only
     * actions (favourite, playlist, Ghost AI, cut, download-from-Telegram) are hidden.
     */
    external: com.ghostsensei.drive.player.external.ExternalPlayback? = null,
    /** v2.9.31: false when the player comes back to its screen (Back); it then waits paused at its saved spot. */
    autoPlay: Boolean = true,
    /** v2.9.50 (Shakti, Nov 20): miniplayer — true = only a slim bottom strip (video + pause + close); tap = expand. */
    minimized: Boolean = false,
    onExpand: () -> Unit = {},
    /** v2.9.50: chevron / drag on the details strip asks the host to shrink the player into the miniplayer. */
    onMinimize: () -> Unit = {},
) {
    val isExternal = external != null
    val context = LocalContext.current
    val activity = context.findActivity()
    val scope = rememberCoroutineScope()
    val repo = Graph.repo

    var currentItem by remember { mutableStateOf(initialItem) }
    var playingQueue by remember(queue) { mutableStateOf(queue.ifEmpty { listOf(initialItem) }) }
    var autoPlayNext by remember { mutableStateOf(true) }
    val playerPrefs = remember { PlayerPrefs(context) }
    var backgroundPlay by remember { mutableStateOf(playerPrefs.backgroundPlay) }
    var autoPip by remember { mutableStateOf(playerPrefs.autoPip) }
    val inPip by rememberInPip(activity)

    // Playback state
    var isPlaying by remember { mutableStateOf(true) }
    var durationMs by remember { mutableLongStateOf((initialItem.duration * 1000L).coerceAtLeast(0L)) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var bufferedMs by remember { mutableLongStateOf(0L) }
    var isBuffering by remember { mutableStateOf(true) }
    var playerError by remember { mutableStateOf<String?>(null) }
    // v2.9.17: silent auto-retry at the same position before any error message
    val recovery = remember { PlayerRecovery() }
    // v2.9.5 slow-load help: since when the player is loading, MB on the phone, speed, full-download mode
    var bufferingSinceMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showLoadHelp by remember { mutableStateOf(false) }
    var loadHelpDismissedAt by remember { mutableLongStateOf(0L) }
    var streamDownloaded by remember { mutableLongStateOf(0L) }
    var streamSpeed by remember { mutableLongStateOf(0L) }
    // v2.9.40: true when the stream actually downloaded bytes in the last 1 s sample (front-facing live speed chip)
    var streamActive by remember { mutableStateOf(false) }
    var fullDownload by remember { mutableStateOf(false) }
    var fullDownloadDone by remember { mutableStateOf(false) }
    var lastKnownPosMs by remember { mutableLongStateOf(0L) }
    var videoWidth by remember { mutableIntStateOf(initialItem.width) }
    var videoHeight by remember { mutableIntStateOf(initialItem.height) }
    var videoFormat by remember { mutableStateOf<Format?>(null) }
    var audioFormat by remember { mutableStateOf<Format?>(null) }
    var currentTracks by remember { mutableStateOf(Tracks.EMPTY) }

    // Controls & gestures
    var controlsVisible by remember { mutableStateOf(true) }
    var controlsTimeoutSec by remember { mutableIntStateOf(playerPrefs.controlsTimeoutSec) }
    var touchLocked by remember { mutableStateOf(false) }
    // v2.7 Settings → Player defaults
    val settingsAspect = remember { runCatching { AspectRatioMode.valueOf(Graph.prefs.playerDefaultAspect) }.getOrDefault(AspectRatioMode.FIT) }
    val seekStepMs = remember { Graph.prefs.playerSeekStepSec * 1000L }
    val seekStepSec = remember { Graph.prefs.playerSeekStepSec }
    val boostCap = remember { Graph.prefs.playerBoostCap }
    val swipeGestures = remember { Graph.prefs.playerSwipeGestures }
    var aspectMode by remember { mutableStateOf(settingsAspect) }
    var zoomScale by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    // v2.7: the picture's on-screen size, so seek effects never draw over the black bars
    var videoFramePx by remember { mutableStateOf(androidx.compose.ui.geometry.Size.Zero) }
    var normalSpeed by remember { mutableFloatStateOf(Graph.prefs.playerDefaultSpeed) }
    var holding2x by remember { mutableStateOf(false) }
    // v2.9.16: 2x speed and its animation are free for everyone (no Premium check in the player)
    var hudText by remember { mutableStateOf<String?>(null) }
    var hudTimestamp by remember { mutableLongStateOf(0L) }
    var resumeBannerMs by remember { mutableLongStateOf(0L) }

    // Volume (0..200%, >100% via LoudnessEnhancer) & Brightness (0.01..1.0)
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxSysVol = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var volumePercent by remember {
        val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        mutableIntStateOf((cur * 100f / maxSysVol).roundToInt().coerceIn(0, 100))
    }
    // Start from what the screen shows right now (system brightness), never a dim default.
    // The player only overrides the window brightness after the user swipes, and resets it on exit.
    var brightness by remember {
        val wAttr = activity?.window?.attributes?.screenBrightness ?: -1f
        val sys = runCatching {
            android.provider.Settings.System.getInt(context.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f
        }.getOrDefault(0.6f)
        mutableFloatStateOf(if (wAttr in 0.05f..1f) wAttr else sys.coerceIn(0.15f, 1f))
    }
    // Orientation follows the phone's sensor while the player is open (turn the phone → full-screen landscape);
    // the rotate button / Orientation sheet pin it. Nothing rotates by itself.
    var userOrientation by remember { mutableStateOf(false) }
    fun autoOrient(@Suppress("UNUSED_PARAMETER") w: Int = 0, @Suppress("UNUSED_PARAMETER") h: Int = 0) {
        if (userOrientation) return
        // v2.9.8 (Kanha): FULL_USER follows the sensor only when the phone's auto-rotate is ON; with "Lock orientation"
        // the player stays as the phone is (Android applies the lock itself, live, no observer needed).
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
    }
    LaunchedEffect(Unit) { autoOrient() }
    // Ghost AI can set the volume of the open video ("volume 200% kar do")
    DisposableEffect(currentItem.messageId) {
        com.ghostsensei.drive.ai.PlayerBus.openItemId = currentItem.messageId
        onDispose { com.ghostsensei.drive.ai.PlayerBus.openItemId = 0L }
    }
    // Landscape = immersive (system bars hidden, swipe to peek); portrait shows them again.
    val landscapeNow = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    LaunchedEffect(landscapeNow) {
        activity?.window?.let { win ->
            val ctl = androidx.core.view.WindowCompat.getInsetsController(win, win.decorView)
            ctl.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (landscapeNow) ctl.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            else ctl.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
    }
    var loudnessEnhancer by remember { mutableStateOf<LoudnessEnhancer?>(null) }

    // Repeat & A-B repeat & Sleep Timer
    var repeatMode by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) } // OFF, ONE, ALL
    var pointAMs by remember { mutableStateOf<Long?>(null) }
    var pointBMs by remember { mutableStateOf<Long?>(null) }
    var sleepTimerEndMs by remember { mutableLongStateOf(0L) }
    var sleepAtTrackEnd by remember { mutableStateOf(false) }

    // Subtitles (A6)
    var embeddedSubText by remember { mutableStateOf("") }
    var externalCues by remember { mutableStateOf<List<SubtitleCue>>(emptyList()) }
    var externalSubName by remember { mutableStateOf<String?>(null) }
    var externalSubMessageId by remember { mutableStateOf<Long?>(null) }
    val subtitleRequests = remember { SubtitleRequestGate() }
    var phoneSubtitleRequest by remember { mutableStateOf<SubtitleRequestGate.Token?>(null) }
    fun beginSubtitleRequest() = subtitleRequests.begin(currentItem.messageId,
        com.ghostsensei.drive.data.Accounts.activeId(context), repo)
    fun acceptsSubtitleRequest(token: SubtitleRequestGate.Token) = subtitleRequests.accepts(token,
        currentItem.messageId, com.ghostsensei.drive.data.Accounts.activeId(context), Graph.repo)
    DisposableEffect(subtitleRequests) { onDispose { subtitleRequests.cancel() } }
    // v2.9.10: subtitle state lives in SubtitleController (look = global default, sync/speed/on-off = per video);
    // the embedded-track renderer reads subClock for live sync.
    val subClock = remember { com.ghostsensei.drive.player.subs.SubtitleClock() }
    val subs = com.ghostsensei.drive.player.subs.rememberSubtitleController(context, playerPrefs, subClock)
    var subEnabled by subs::enabled
    LaunchedEffect(currentItem.messageId) { subs.loadFor(currentItem.messageId) }
    // v2.6: background play, auto-PiP and the controls timeout are remembered across videos
    LaunchedEffect(backgroundPlay, autoPip, controlsTimeoutSec) {
        delay(300)
        playerPrefs.backgroundPlay = backgroundPlay
        playerPrefs.autoPip = autoPip
        playerPrefs.controlsTimeoutSec = controlsTimeoutSec
    }
    var allDriveSubs by remember(currentItem.messageId, repo) { mutableStateOf<List<ItemEntity>?>(null) }
    var subLoading by remember { mutableStateOf(false) }
    var subDelayMs by subs::offsetMs
    var driveSubCandidates by remember(currentItem.messageId, repo) { mutableStateOf<List<ItemEntity>>(emptyList()) }
    var subtitleTiming by remember(currentItem.messageId, repo) { mutableStateOf<Map<SubtitleTimingMatch.Key, SubtitleTimingMatch.Evidence>>(emptyMap()) }
    var subtitleTimingScanning by remember(currentItem.messageId, repo) { mutableStateOf(false) }
    var subtitleTimingError by remember(currentItem.messageId, repo) { mutableStateOf(false) }
    var subtitleTimingAttempt by remember(currentItem.messageId, repo) { mutableIntStateOf(0) }
    var subtitleTimingEpoch by remember { mutableLongStateOf(0L) }
    fun subtitleKey(item: ItemEntity) = SubtitleTimingMatch.Key(item.messageId, item.fileId, item.date, item.size, item.name)
    // Stable state container: the retained Player.Listener may publish for an older media id.
    var subtitlePlayerDuration by remember { mutableStateOf<Pair<String, Long>?>(null) }
    val subtitleExpectedMediaId = if (isExternal) "external" else currentItem.messageId.toString()
    val subtitleVideoMs = subtitlePlayerDuration?.takeIf { it.first == subtitleExpectedMediaId }?.second ?: 0L

    // Bookmarks & Cut state
    var bookmarks by remember(currentItem.messageId) {
        mutableStateOf(MetaCodec.decodeBookmarks(currentItem.bookmarksJson))
    }
    var activeSheet by remember { mutableStateOf(PlayerSheet.NONE) }
    var cutStartMs by remember { mutableLongStateOf(0L) }
    var cutEndMs by remember { mutableLongStateOf(10_000L) }
    var isCutting by remember { mutableStateOf(false) }
    var textureViewRef by remember { mutableStateOf<TextureView?>(null) }

    // Every new video starts in the default aspect (Settings, FIT unless changed) with no zoom (an accidental pinch is never carried over).
    LaunchedEffect(currentItem.messageId) {
        aspectMode = settingsAspect
        zoomScale = 1f
        panOffset = Offset.Zero
    }

    // v2.3 motion state: double-tap seek burst, brightness/volume pill, seekbar drag
    var seekBurst by remember { mutableStateOf<SeekBurst?>(null) }
    var seekBurstAt by remember { mutableLongStateOf(0L) }
    // v2.9.44: burst base position + the one pending seek a tap run collapses into
    var burstBasePosMs by remember { mutableLongStateOf(0L) }
    // v2.9.45 (Shakti: repeated skip pe position dikhe): while a burst is still being coalesced,
    // the time label + seekbar show WHERE it will land. -1 = no pending burst target.
    var pendingBurstTargetMs by remember { mutableLongStateOf(-1L) }
    var levelKind by remember { mutableIntStateOf(0) }      // 1 brightness, 2 volume
    var levelValue by remember { mutableFloatStateOf(0f) }
    var levelLabel by remember { mutableStateOf("") }
    var levelAt by remember { mutableLongStateOf(0L) }
    var dragFrac by remember { mutableStateOf<Float?>(null) }

    fun showHud(msg: String) {
        hudText = msg
        hudTimestamp = System.currentTimeMillis()
    }

    // Live play straight from Telegram (random access, see TdDataSource)
    val streamDiagnostics = remember { StreamDiagnostics() }
    var streamDiagnosticText by remember { mutableStateOf<String?>(null) }
    val gateway = remember { TdFileGateway(if (external == null) runCatching { repo.td() }.getOrNull() else null, Graph.scope, diagnostics = streamDiagnostics) }
    // v2.9.46: offscreen skip-target frame previews during a double-tap burst (see SkipPreviewFetcher)
    val skipPreview = remember(gateway) { SkipPreviewFetcher(scope, gateway) }
    var burstPreviewBitmap by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(skipPreview) { skipPreview.frames.collect { f ->
        // Never show a frame decoded for another video (the fetcher outlives a video switch).
        burstPreviewBitmap = f?.takeIf { SkipPreview.acceptFrame(it.fileId, currentItem.fileId) }?.bitmap?.asImageBitmap()
    } }
    val exoPlayer = remember {
        // v2.9: SplitDataSource plays split files (parts) as one stream and passes plain files to TdDataSource
        val dsFactory: androidx.media3.datasource.DataSource.Factory =
            if (external != null) androidx.media3.datasource.DefaultDataSource.Factory(context, GhostStreamCache.createHttpDataSourceFactory()) // v2.9.17 phone file / link
            else TdDataSource.createCachingDataSourceFactory(
                context,
                androidx.media3.datasource.DefaultDataSource.Factory(context, SplitDataSource.Factory(gateway)),
            )
        // v2.9.5: every extractor sniffs the bytes (a file named just "file" has no extension), and MP3/AAC/AMR without
        // an index become seekable by bitrate instead of "every skip goes back to 0"
        val extractors = androidx.media3.extractor.DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setConstantBitrateSeekingAlwaysEnabled(true)
        val mediaSourceFactory = DefaultMediaSourceFactory(dsFactory, extractors)
            .setLoadErrorHandlingPolicy(TdDataSource.loadErrorPolicy())
        ExoPlayer.Builder(context)
            .setRenderersFactory(com.ghostsensei.drive.player.subs.GhostRenderersFactory(context, subClock)) // v2.9.10 live embedded sub sync
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(TdDataSource.createLoadControl())
            .setHandleAudioBecomingNoisy(true)
            // v2.6: pause for calls / other apps' audio, resume after a short interruption (like MX)
            .setAudioAttributes(
                androidx.media3.common.AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true,
            )
            // keeps CPU + Wi-Fi awake while streaming with the screen off (background play / PiP)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
    }

    // v2.9.9 Smart Adjust: live, non-destructive colour adjustment (GPU effect on the playing video)
    val smartAdjust = rememberSmartAdjust(exoPlayer) { textureViewRef }
    var adjustPanelDp by remember { mutableStateOf(0.dp) }
    // v2.9.9 (Kanha 7:22 PM): subtitle settings in a small panel under the video, so the video + live subtitle stay visible
    var subPanelOpen by remember { mutableStateOf(false) }
    // Parse every eligible Drive subtitle, not filename-top4. Cancellation is never cached as failure.
    val wantsSubtitleTiming = subPanelOpen || activeSheet == PlayerSheet.DRIVE_SUBS
    LaunchedEffect(wantsSubtitleTiming, currentItem.messageId, repo, subtitleTimingAttempt) {
        val epoch = subtitleTimingEpoch + 1L
        subtitleTimingEpoch = epoch
        if (!wantsSubtitleTiming) {
            subtitleTimingScanning = false
            return@LaunchedEffect
        }
        val timingAccount = com.ghostsensei.drive.data.Accounts.activeId(context)
        fun timingOwnerIsCurrent() = subtitleTimingEpoch == epoch && Graph.repo === repo &&
            com.ghostsensei.drive.data.Accounts.activeId(context) == timingAccount
        subtitleTimingScanning = true
        subtitleTimingError = false
        try {
            val candidates = withContext(Dispatchers.IO) {
                repo.dao.allItemsNow().filter { SubtitleSync.isSubtitleName(it.name) }.distinctBy { it.messageId }
                    .sortedBy { it.name.lowercase(java.util.Locale.ROOT) }
            }
            if (!timingOwnerIsCurrent()) return@LaunchedEffect
            val keys = candidates.map { subtitleKey(it) }.toSet()
            subtitleTiming = subtitleTiming.filterKeys { it in keys }
            allDriveSubs = candidates
            driveSubCandidates = candidates
            SubtitleTimingScan.run(candidates, subtitleTiming,
                keyOf = { subtitleKey(it) }, nameOf = { it.name }, sizeOf = { it.size },
                download = {
                    if (!timingOwnerIsCurrent()) throw kotlinx.coroutines.CancellationException("Subtitle owner changed")
                    repo.downloadLocal(it, priority = 8) { _, _ -> }
                },
                onEvidence = { id, evidence -> if (timingOwnerIsCurrent()) subtitleTiming = subtitleTiming + (id to evidence) })
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (timingOwnerIsCurrent()) subtitleTimingError = true
        } finally {
            if (timingOwnerIsCurrent()) subtitleTimingScanning = false
        }
    }
    var subPanelDp by remember { mutableStateOf(0.dp) }
    // Cover/zoom transforms use the view's centre, so retain their existing placement.
    val subtitlePictureAtTop = subPanelOpen && !smartAdjust.panelOpen && !inPip &&
        aspectMode != AspectRatioMode.FILL && aspectMode != AspectRatioMode.CROP && zoomScale <= 1.01f
    LaunchedEffect(smartAdjust) { smartAdjust.onMessage = { showHud(it) } }

    // Streams the original only (v2.4: the low-quality copies feature was removed).
    val streamed = remember { LinkedHashSet<Pair<Long, Int>>() }

    /** Releases every Telegram file this player streamed for the current video (temp data is deleted). */
    fun releaseStreams() {
        streamed.forEach { (msg, fid) -> repo.releaseStreamedFile(msg, fid) }
        streamed.clear()
        SessionCachePins.releaseSession()   // v2.9.41: metadata pins live exactly as long as the player session
    }

    // v2.9: parts of the current item when it is a split file (empty for a normal file)
    var splitParts by remember { mutableStateOf<List<SplitDataSource.Part>>(emptyList()) }

    /** v2.9.5: Telegram file ids the current video streams from (one, or every part of a split file). */
    fun currentFileIds(): List<Int> {
        val parts = splitParts.takeIf { p -> p.isNotEmpty() && p.first().messageId == currentItem.messageId }
        return parts?.map { it.fileId } ?: listOf(currentItem.fileId)
    }

    /** Total size of the current video (all parts). */
    fun currentTotalBytes(): Long {
        val parts = splitParts.takeIf { p -> p.isNotEmpty() && p.first().messageId == currentItem.messageId }
        return parts?.sumOf { it.size } ?: currentItem.size
    }

    /**
     * v2.9.5: every skip goes through here. Media3 turns a seek in a container it can't seek in into a seek to 0,
     * so that is refused with a message; before the index is read the seek is kept (Media3 applies it later).
     */
    fun seekGuarded(target: Long): Boolean {
        val tl = exoPlayer.currentTimeline
        val prepared = !tl.isEmpty && runCatching {
            !tl.getWindow(exoPlayer.currentMediaItemIndex, androidx.media3.common.Timeline.Window()).isPlaceholder
        }.getOrDefault(false)
        when (SeekRules.action(prepared, exoPlayer.isCurrentMediaItemSeekable)) {
            SeekRules.Action.UNSEEKABLE -> {
                showHud(LoadHelp.unseekableText(playerLang()))
                return false
            }
            SeekRules.Action.SEEK -> {
                val t = target.coerceAtLeast(0L)
                resumeBannerMs = 0L   // v2.9.10: the user is moving around — the "Resumed from" chip goes
                exoPlayer.seekTo(t)
                exoPlayer.play()      // v2.9.33: a tapped point or a skip plays at once, as the video does while playing
                positionMs = t
                lastKnownPosMs = t
                return true
            }
        }
    }

    // v2.9.46: NO seek per tap - taps only move the pending target (see onDoubleTap); a throttled
    // offscreen preview shows the latest target's actual frame DURING the burst; ONE real seek lands
    // shortly after the LAST tap. The download/playback pipeline is untouched by the taps themselves.
    LaunchedEffect(seekBurstAt) {
        delay(SkipPreview.COMMIT_AFTER_IDLE_MS + 50L)
        if (SkipPreview.shouldCommit(pendingBurstTargetMs, seekBurstAt, System.currentTimeMillis())) {
            val t = pendingBurstTargetMs
            pendingBurstTargetMs = -1L
            skipPreview.clear()
            seekGuarded(t)
            // The preview's frame fetches moved TDLib's single window; resume the whole-file download at once.
            if (external == null) {
                scope.launch(Dispatchers.IO) {
                    currentFileIds().forEach { id ->
                        runCatching { if (gateway.isFullDownload(id) && !gateway.isDownloading(id) && !gateway.isComplete(id)) gateway.requestDownload(id, 0L, false, 0L) }
                    }
                }
            }
        }
    }

    /** Where to continue after a re-prepare (Retry, download finished): never back to 0 by accident. */
    fun resumePoint(): Long = maxOf(exoPlayer.currentPosition.coerceAtLeast(0L), lastKnownPosMs)

    fun loadOriginal(positionMs: Long) {
        smartAdjust.onItem(currentItem.messageId, currentItem.width, currentItem.height) // before prepare (no blink)
        if (external != null) {
            // v2.9.17: a file another app opened with Ghost Player (content:// / file:// / http stream)
            val b = MediaItem.Builder().setUri(external.uri).setMediaId("external")
                .setMediaMetadata(androidx.media3.common.MediaMetadata.Builder().setTitle(currentItem.name)
                    .setDisplayTitle(currentItem.name).setArtist("Ghost Player").build())
            when (external.streamKind) {
                "hls" -> b.setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8)
                "dash" -> b.setMimeType(androidx.media3.common.MimeTypes.APPLICATION_MPD)
            }
            exoPlayer.setMediaItem(b.build(), positionMs)
            exoPlayer.prepare()
            return
        }
        val offlineFile = Graph.prefs.localOfflineFile(currentItem.messageId)
        val fid = currentItem.fileId
        val parts = splitParts.takeIf { p -> p.isNotEmpty() && p.first().messageId == currentItem.messageId }
        // v2.9.51 (Shakti, Nov 20): smart metadata prefetch - sniff the first bytes once they arrive
        // (bounded 4s wait, cancellable with the player scope); only a PROVED mdat-first MP4 triggers
        // the 5MB tail fetch, immediately instead of after the extractor's own discovery. Every other
        // case (AT_START, UNKNOWN, non-MP4, offline, unknown ids) stays on today's reactive path.
        if (offlineFile == null && StreamPrefetch.isMp4Family(currentItem.mime)) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    val headFid = parts?.firstOrNull()?.fileId ?: fid
                    var waitedMs = 0L
                    while (!gateway.isComplete(headFid) && gateway.availableFrom(headFid, 0L) < 64L * 1024L && waitedMs < 4_000L) {
                        delay(200L)
                        waitedMs += 200L
                    }
                    val status = if (parts != null) SplitDataSource.detectSplitMoovSmart(gateway, parts)
                        else TdDataSource.detectMoovSmart(gateway, fid, gateway.size(fid))
                    val tailPart = parts?.lastOrNull()
                    val pf = StreamPrefetch.plan(
                        mime = currentItem.mime,
                        offline = false,
                        status = status,
                        tailFileId = tailPart?.fileId ?: fid,
                        tailFileSize = tailPart?.size ?: gateway.size(fid),
                    )
                    if (pf is StreamPrefetch.Prefetch.Tail) {
                        gateway.requestDownload(pf.fileId, pf.offset, false, pf.limit)
                    }
                }
            }
        }
        val item = MediaItem.Builder()
            .setUri(if (offlineFile != null) Uri.fromFile(offlineFile)
                else if (parts != null) SplitDataSource.buildUri(currentItem.messageId, parts, currentItem.duration)
                else TdDataSource.buildUri(currentItem.messageId, fid, currentItem.duration))
            .setMediaId(currentItem.messageId.toString())
            .setMimeType(PlayerMime.forPlayer(currentItem.mime))
            // title for the media notification / lock screen / PiP (background play)
            .setMediaMetadata(
                androidx.media3.common.MediaMetadata.Builder()
                    .setTitle(currentItem.name)
                    .setDisplayTitle(currentItem.name)
                    .setArtist("Ghost Player")
                    .build()
            )
            .build()
        exoPlayer.setMediaItem(item, positionMs)
        if (offlineFile == null) {
            streamed += currentItem.messageId to fid
            parts?.forEach { p -> streamed += p.messageId to p.fileId }
            // v2.9.43: reopening inside the 30 s after-back grace keeps everything already downloaded
            repo.retainStreamedFile(currentItem.messageId, fid)
            parts?.forEach { p -> repo.retainStreamedFile(p.messageId, p.fileId) }
            // v2.9.46 (Shakti: "video kholte hi poori file full speed se download ho"): the WHOLE file
            // starts downloading at once, in parallel with normal streaming playback (no pause, no wait).
            // TDLib keeps every part it already has; the download survives seeks (the data source moves it
            // to the playhead when a seek jumps far past its frontier). Nothing is deleted in Telegram.
            scope.launch(Dispatchers.IO) {
                currentFileIds().forEach { id -> runCatching { gateway.startFullDownload(id) } }
            }
            exoPlayer.prepare()
        } else {
            exoPlayer.prepare()
        }
    }

    /** v2.9.5 "Download karke chalao": whole file into TDLib's cache first (pauses), then plays from where it was. */
    fun startDownloadThenPlay() {
        lastKnownPosMs = resumePoint()
        showLoadHelp = false
        fullDownloadDone = false
        fullDownload = true
        exoPlayer.pause()
        val ids = currentFileIds()
        scope.launch(Dispatchers.IO) { ids.forEach { runCatching { gateway.startFullDownload(it) } } }
    }

    /** v2.9.5 "External player mein kholo": the same download, then Android's "open with" (VLC, MX…). */
    fun openInOtherPlayer() {
        lastKnownPosMs = resumePoint()
        showLoadHelp = false
        exoPlayer.pause()
        if (external != null) { external.onOpenWith?.invoke(); return }
        val ids = currentFileIds()
        scope.launch(Dispatchers.IO) { ids.forEach { runCatching { gateway.startFullDownload(it) } } }
        vm?.openInOtherApp(currentItem)
    }

    // v2.9.5: MB on the phone + download speed while loading; finishes "Download karke chalao"
    // v2.9.40: keep the 1 s sample running during normal playback too - the v2.9.39-fast window
    // extension downloads in the background then, and the user asked to see that live rate up front.
    LaunchedEffect(currentItem.messageId) {
        var prev = -1L
        var prevAt = 0L
        while (true) {
            val ids = currentFileIds()
            val now = System.currentTimeMillis()
            val got = withContext(Dispatchers.IO) { ids.sumOf { runCatching { gateway.downloadedNow(it) }.getOrDefault(0L) } }
            if (prev >= 0) streamSpeed = LoadHelp.smooth(streamSpeed, LoadHelp.speed(prev, got, now - prevAt))
            streamActive = prev >= 0 && got > prev
            prev = got
            prevAt = now
            streamDownloaded = got
            if (!fullDownload) {
                val againOk = loadHelpDismissedAt == 0L || now - loadHelpDismissedAt > 60_000L
                showLoadHelp = !isExternal && againOk && LoadHelp.showHelp(bufferingSinceMs, now, isBuffering, playerError != null)
            } else if (!fullDownloadDone) {
                val done = withContext(Dispatchers.IO) { ids.all { runCatching { gateway.isComplete(it) }.getOrDefault(false) } }
                if (done) {
                    fullDownloadDone = true
                    fullDownload = false
                    if (playerError != null || exoPlayer.playbackState == Player.STATE_IDLE) {
                        playerError = null
                        loadOriginal(lastKnownPosMs)
                    }
                    exoPlayer.play()
                }
            }
            delay(1_000L)
        }
    }


    // Load current item into ExoPlayer + auto-load same-name subtitle from same Drive folder
    var firstLoad by remember { mutableStateOf(true) }
    LaunchedEffect(currentItem.messageId) {
        val subtitleRequest = beginSubtitleRequest()
        phoneSubtitleRequest = null
        subLoading = false
        if (!isExternal) repo.markOpened(currentItem)
        recovery.reset()
        bookmarks = MetaCodec.decodeBookmarks(currentItem.bookmarksJson)
        externalCues = emptyList()
        externalSubName = null
        externalSubMessageId = null
        pointAMs = null
        pointBMs = null

        val startAt = if (Graph.prefs.playerResume && currentItem.resumeMs > 3_000L) currentItem.resumeMs else 0L
        resumeBannerMs = startAt
        lastKnownPosMs = startAt
        // v2.9.5: a new video starts in normal streaming mode with fresh load-help timers
        gateway.stopAllFullDownloads()
        fullDownload = false
        fullDownloadDone = false
        pendingBurstTargetMs = -1L
        skipPreview.clear()
        showLoadHelp = false
        loadHelpDismissedAt = 0L
        bufferingSinceMs = System.currentTimeMillis()
        // v2.9.31: the first load follows autoPlay (a player brought back by Back waits paused); the next items of a queue play on
        exoPlayer.playWhenReady = !firstLoad || autoPlay
        firstLoad = false
        if (normalSpeed != 1.0f) runCatching { exoPlayer.playbackParameters = PlaybackParameters(normalSpeed) }
        splitParts = if (isExternal || Graph.prefs.localOfflineFile(currentItem.messageId) != null) emptyList() else withContext(Dispatchers.IO) {
            runCatching {
                val rows = repo.splitParts(currentItem.messageId)
                if (rows.isEmpty()) emptyList() else {
                    val sizes = repo.partSizes(rows)
                    rows.mapIndexed { i, p -> SplitDataSource.Part(p.messageId, repo.partFileId(p), sizes[i]) }
                }
            }.getOrDefault(emptyList())
        }
        loadOriginal(startAt)

        // Check same folder for subtitle files (.srt, .ass, .ssa, .vtt) and auto-load same base name
        if (!isExternal) {
            val subtitles = try {
                withContext(Dispatchers.IO) {
                    repo.dao.itemsInNow(currentItem.folderId).filter { SubtitleSync.isSubtitleName(it.name) }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) { emptyList() }
            if (!acceptsSubtitleRequest(subtitleRequest)) return@LaunchedEffect
            driveSubCandidates = subtitles
            val baseName = currentItem.name.substringBeforeLast('.')
            val match = subtitles.firstOrNull { it.name.substringBeforeLast('.').equals(baseName, ignoreCase = true) }
            if (match != null) {
                val parsed = try {
                    withContext(Dispatchers.IO) {
                        val f = repo.downloadLocal(match, priority = 24) { _, _ -> }
                        SubtitleParser.parse(SubtitleText.decode(f.readBytes()), match.name)
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) { emptyList() }
                if (acceptsSubtitleRequest(subtitleRequest) && parsed.isNotEmpty()) {
                    externalCues = parsed
                    externalSubName = match.name
                    externalSubMessageId = match.messageId
                }
            }
        }
    }

    // Attach Player.Listener and LoudnessEnhancer
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // v2.9.29 (Kanha 1:24 PM): the spinner is for "playing, waiting for data" only. Paused or paused-and-adjusting
                // is never a loading state, so pausing during a load clears it and resuming brings it back only if still waiting.
                isBuffering = PlayerSpinner.showWhileWaiting(playWhenReady, exoPlayer.playbackState)
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                if (smartAdjust.consumesError(error)) return // GPU effect failed: Smart Adjust is off, playback continues
                // v2.9.17: the code + cause chain goes to logcat (no user content), never on screen
                android.util.Log.w("GhostPlayer", "${error.errorCodeName}: ${PlayerRecovery.describe(error)}")
                val now = System.currentTimeMillis()
                val pos = exoPlayer.currentPosition.takeIf { it > 0L } ?: lastKnownPosMs
                if (recovery.shouldRetry(error.errorCode, now)) {
                    // v2.9.17 (Kanha 0:42 stop): recover quietly at the SAME spot first — only the small spinner shows
                    recovery.onRetry(now)
                    val attempt = recovery.attempts
                    lastKnownPosMs = pos
                    isBuffering = true
                    scope.launch {
                        delay(PlayerRecovery.delayMs(attempt))
                        runCatching {
                            if (exoPlayer.playbackState == Player.STATE_IDLE) loadOriginal(lastKnownPosMs)
                            exoPlayer.play()
                        }
                    }
                    return
                }
                // v2.7: never a silent black screen — a readable line + Retry (v2.9.17: plain words, no error code)
                playerError = PlayerRecovery.errorText(error.errorCode, playerLang())
                isBuffering = false
            }

            override fun onPlaybackStateChanged(state: Int) {
                // A stall while playing shows only the small spinner.
                // v2.9.29: a seek while paused (Smart Adjust redraw) also reports BUFFERING; that is not a wait for data
                val nowBuffering = PlayerSpinner.showWhileWaiting(exoPlayer.playWhenReady, state)
                if (nowBuffering && !isBuffering) bufferingSinceMs = System.currentTimeMillis()
                if (!nowBuffering) showLoadHelp = false
                isBuffering = nowBuffering
                if (state == Player.STATE_READY) playerError = null
                if (state == Player.STATE_READY) recovery.onPlaying(System.currentTimeMillis())
                if (state == Player.STATE_READY && exoPlayer.duration > 0L && !exoPlayer.currentTimeline.isEmpty &&
                    !exoPlayer.currentTimeline.getWindow(exoPlayer.currentMediaItemIndex, androidx.media3.common.Timeline.Window()).isPlaceholder) {
                    exoPlayer.currentMediaItem?.mediaId?.let { subtitlePlayerDuration = it to exoPlayer.duration }
                }
                if (exoPlayer.duration > 0) durationMs = exoPlayer.duration
                if (state == Player.STATE_ENDED) {
                    if (!isExternal) repo.saveResumePosition(currentItem.messageId, 0L)
                    if (sleepAtTrackEnd) {
                        exoPlayer.pause()
                        sleepAtTrackEnd = false
                        return
                    }
                    if (repeatMode == Player.REPEAT_MODE_ONE) {
                        exoPlayer.seekTo(0)
                        exoPlayer.play()
                    } else if (autoPlayNext) {
                        val idx = playingQueue.indexOfFirst { it.messageId == currentItem.messageId }
                        if (idx >= 0 && idx + 1 < playingQueue.size) {
                            releaseStreams()
                            currentItem = playingQueue[idx + 1]
                        } else if (repeatMode == Player.REPEAT_MODE_ALL && playingQueue.isNotEmpty()) {
                            releaseStreams()
                            currentItem = playingQueue.first()
                        }
                    }
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    // display size: anamorphic pixels + any rotation the decoder did not apply
                    var dw = (videoSize.width * videoSize.pixelWidthHeightRatio).roundToInt().coerceAtLeast(1)
                    var dh = videoSize.height
                    if (videoSize.unappliedRotationDegrees % 180 != 0) { val t = dw; dw = dh; dh = t }
                    videoWidth = dw
                    videoHeight = dh
                    smartAdjust.onVideoSize(dw, dh)
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                currentTracks = tracks
                for (group in tracks.groups) {
                    if (group.isSelected) {
                        if (group.type == C.TRACK_TYPE_VIDEO && group.length > 0) videoFormat = group.getTrackFormat(0)
                        if (group.type == C.TRACK_TYPE_AUDIO && group.length > 0) audioFormat = group.getTrackFormat(0)
                    }
                }
            }

            override fun onCues(cueGroup: CueGroup) {
                embeddedSubText = cueGroup.cues.mapNotNull { it.text?.toString() }.joinToString("\n")
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                runCatching { loudnessEnhancer?.release() }
                if (audioSessionId != C.AUDIO_SESSION_ID_UNSET && audioSessionId > 0) {
                    loudnessEnhancer = runCatching {
                        LoudnessEnhancer(audioSessionId).apply {
                            val boostMb = PlayerGestures.boostMillibels(volumePercent)
                            setTargetGain(boostMb)
                            enabled = boostMb > 0
                        }
                    }.getOrNull()
                }
            }
        }
        exoPlayer.addListener(listener)
        // v2.9.5: the stream-cache cleanup leaves TDLib's files alone while a player is open
        repo.playersOpen.incrementAndGet()
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // v2.6: media session (lock screen, headset buttons, PiP play/pause, background-play notification)
        PlaybackHolder.session?.let { old -> runCatching { old.release() } }
        val session = PlayerSystem.createSession(context, exoPlayer)
        PlaybackHolder.session = session
        if (backgroundPlay && session != null) GhostPlaybackService.start(context)

        onDispose {
            // v2.9.31: leaving the player stops it first; nothing resumes it when the screen behind comes back
            skipPreview.close()
            runCatching { exoPlayer.pause() }
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.window?.let { win ->
                // give the screen back: system brightness + system bars
                win.attributes = win.attributes.also { it.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
                androidx.core.view.WindowCompat.getInsetsController(win, win.decorView)
                    .show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            }
            if (!isExternal) repo.saveResumePosition(currentItem.messageId, exoPlayer.currentPosition)
            runCatching { loudnessEnhancer?.release() }
            exoPlayer.removeListener(listener)
            GhostPlaybackService.stop(context)
            if (PlaybackHolder.session === session) PlaybackHolder.session = null
            session?.let { runCatching { it.release() } }
            exoPlayer.release()
            gateway.stopAllFullDownloads()
            repo.playersOpen.updateAndGet { (it - 1).coerceAtLeast(0) }
            // Clean up streamed temporary data unless permanently downloaded (A2), 
            releaseStreams()
            gateway.close()
        }
    }

    // Periodic progress, A-B repeat, sleep timer, and HUD auto-hide loop
    LaunchedEffect(exoPlayer) {
        var saveTick = 0
        while (true) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            if (exoPlayer.playbackState == Player.STATE_READY) lastKnownPosMs = positionMs
            bufferedMs = exoPlayer.bufferedPosition.coerceAtLeast(positionMs)
            if (exoPlayer.playbackState == Player.STATE_READY && exoPlayer.duration > 0L && !exoPlayer.currentTimeline.isEmpty &&
                !exoPlayer.currentTimeline.getWindow(exoPlayer.currentMediaItemIndex, androidx.media3.common.Timeline.Window()).isPlaceholder) {
                exoPlayer.currentMediaItem?.mediaId?.let { subtitlePlayerDuration = it to exoPlayer.duration }
            }
            if (exoPlayer.duration > 0) durationMs = exoPlayer.duration

            // A-B Repeat check
            AbRepeat(pointAMs, pointBMs).seekFor(positionMs)?.let { a ->
                exoPlayer.seekTo(a)
                positionMs = a
            }

            // Sleep timer check (keeps running in the background / PiP)
            if (SleepTimer(sleepTimerEndMs).expired(System.currentTimeMillis())) {
                sleepTimerEndMs = 0L
                exoPlayer.pause()
                showHud(tr("Sleep timer ended 😴", "Sleep timer khatam 😴", "स्लीप टाइमर खत्म 😴"))
            }

            // HUD timeout
            if (hudText != null && System.currentTimeMillis() - hudTimestamp > 850L) {
                hudText = null
            }
            if (seekBurst != null && System.currentTimeMillis() - seekBurstAt > 800L) seekBurst = null
            if (levelKind != 0 && System.currentTimeMillis() - levelAt > 650L) levelKind = 0

            if (isPlaying) recovery.onPlaying(System.currentTimeMillis())
            // Save resume position every ~5 seconds
            if (++saveTick % 20 == 0 && isPlaying) {
                if (!isExternal) repo.saveResumePosition(currentItem.messageId, positionMs)
            }
            // finer ticks while subtitles or an A-B loop need them
            delay(if (externalCues.isNotEmpty() || pointBMs != null) 150 else 250)
        }
    }

    // v2.6: background play starts/stops the media service (notification + keeps playing when the app is hidden)
    LaunchedEffect(backgroundPlay) {
        if (backgroundPlay) GhostPlaybackService.start(context) else GhostPlaybackService.stop(context)
    }
    // v2.9.17 "Ghost Pop-up" from the gallery: the same full player, started straight in the small window
    var popupDone by remember { mutableStateOf(false) }
    LaunchedEffect(videoWidth, videoHeight, external?.startInPopup) {
        if (external?.startInPopup == true && !popupDone && videoWidth > 0 && videoHeight > 0) {
            popupDone = true
            if (!PlayerSystem.enterPip(activity, videoWidth, videoHeight)) {
                showHud(tr("This phone does not allow PiP", "Is phone pe PiP allowed nahi hai", "इस फ़ोन पर PiP की अनुमति नहीं है"))
            }
        }
    }
    // v2.6: PiP (button + auto on Home), pause when hidden unless background play
    PlayerSystemEffects(
        activity = activity,
        player = exoPlayer,
        isPlaying = isPlaying,
        isVideo = currentItem.kind != FileKind.AUDIO.name && !currentItem.mime.startsWith("audio/"),
        videoW = videoWidth,
        videoH = videoHeight,
        autoPip = autoPip,
        backgroundPlay = backgroundPlay,
        inPip = inPip,
    )
    LaunchedEffect(inPip, minimized) {
        if (inPip) { activeSheet = PlayerSheet.NONE; controlsVisible = false; hudText = null; if (smartAdjust.panelOpen) smartAdjust.done(); subPanelOpen = false }
        else if (!minimized) controlsVisible = true
    }

    // Auto-hide on-screen controls after timeout
    LaunchedEffect(controlsVisible, isPlaying, controlsTimeoutSec, activeSheet, inPip, minimized) {
        if (!inPip && !minimized && controlsVisible && isPlaying && activeSheet == PlayerSheet.NONE) {
            delay(controlsTimeoutSec * 1000L)
            controlsVisible = false
        }
    }

    fun applyVolumePercent(newPct: Int) {
        val clamped = newPct.coerceIn(0, boostCap)
        volumePercent = clamped
        runCatching {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, PlayerGestures.systemVolumeFor(clamped, maxSysVol), 0)
        }
        val boostMb = PlayerGestures.boostMillibels(clamped)
        runCatching {
            if (loudnessEnhancer == null && exoPlayer.audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
                loudnessEnhancer = LoudnessEnhancer(exoPlayer.audioSessionId)
            }
            loudnessEnhancer?.apply {
                setTargetGain(boostMb) // up to +1500 mB (+15 dB) at 200 %
                enabled = boostMb > 0
            }
        }
        levelKind = 2; levelValue = clamped / 200f; levelLabel = if (clamped > 100) "$clamped% 🔥" else "$clamped%"
        levelAt = System.currentTimeMillis()
    }

    /** The system volume can change behind our back (hardware keys); re-read it before a swipe starts. */
    fun syncVolumeFromSystem() {
        if (volumePercent > 100) return
        runCatching {
            val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            volumePercent = (cur * 100f / maxSysVol).roundToInt().coerceIn(0, 100)
        }
    }

    fun applyBrightness(newVal: Float) {
        val b = newVal.coerceIn(0.01f, 1.0f)
        brightness = b
        activity?.window?.let { win ->
            val lp = win.attributes
            lp.screenBrightness = b
            win.attributes = lp
        }
        levelKind = 1; levelValue = b; levelLabel = "${(b * 100).roundToInt()}%"
        levelAt = System.currentTimeMillis()
    }

    LaunchedEffect(Unit) { com.ghostsensei.drive.ai.PlayerBus.volume.collect { applyVolumePercent(it) } }

    val pickExternalSub = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        val subtitleRequest = phoneSubtitleRequest
        phoneSubtitleRequest = null
        if (uri != null && subtitleRequest != null && acceptsSubtitleRequest(subtitleRequest)) {
            scope.launch(Dispatchers.IO) {
                val result = runCatching {
                    val name = runCatching { repo.describe(uri).name }.getOrDefault("subtitle.srt")
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                    name to SubtitleParser.parse(SubtitleText.decode(bytes), name)
                }.getOrNull()
                withContext(Dispatchers.Main) {
                    if (!acceptsSubtitleRequest(subtitleRequest)) return@withContext
                    val (name, parsed) = result ?: ("" to emptyList())
                    if (parsed.isNotEmpty()) {
                        externalCues = parsed
                        externalSubName = name
                        externalSubMessageId = null
                        subEnabled = true
                        showHud(tr("Subtitle loaded: $name", "Subtitle lag gaya: $name", "सबटाइटल लगा: $name"))
                    } else {
                        showHud(tr("Could not read this subtitle file", "Ye subtitle file padh nahi paya", "यह सबटाइटल फ़ाइल पढ़ नहीं पाया"))
                    }
                }
            }
        }
    }

    /** v2.6: any .srt/.vtt/.ass from the drive — downloads it (small), decodes any encoding, never crashes. */
    fun loadDriveSubtitle(subItem: ItemEntity) {
        val subtitleRequest = beginSubtitleRequest()
        subLoading = true
        scope.launch(Dispatchers.IO) {
            val parsed = runCatching {
                val f = repo.downloadLocal(subItem, priority = 24) { _, _ -> }
                SubtitleParser.parse(SubtitleText.decode(f.readBytes()), subItem.name)
            }.getOrDefault(emptyList())
            withContext(Dispatchers.Main) {
                if (!acceptsSubtitleRequest(subtitleRequest)) return@withContext
                subLoading = false
                if (parsed.isNotEmpty()) {
                    externalCues = parsed
                    externalSubName = subItem.name
                    externalSubMessageId = subItem.messageId
                    subEnabled = true
                    activeSheet = PlayerSheet.NONE
                    showHud(tr("Subtitle loaded: ${subItem.name}", "Subtitle lag gaya: ${subItem.name}", "सबटाइटल लगा: ${subItem.name}"))
                } else {
                    showHud(tr("Could not load this subtitle", "Ye subtitle load nahi hua", "यह सबटाइटल लोड नहीं हुआ"))
                }
            }
        }
    }

    val isAudioOnly = remember(currentItem.kind) { currentItem.kind == FileKind.AUDIO.name }

    // Nov22 phone feedback: Back must never create a floating in-app player.
    // Home/app-leave PiP and the explicit PiP actions remain independent.
    fun handlePlayerBack() {
        when (PlayerNavigation.back(landscapeNow, minimized, isAudioOnly)) {
            PlayerNavigation.Back.PORTRAIT -> {
                userOrientation = true
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
            PlayerNavigation.Back.CLOSE -> onClose()
        }
    }
    BackHandler(enabled = !inPip) { handlePlayerBack() }
    BackHandler(enabled = !inPip && smartAdjust.panelOpen) { smartAdjust.done() } // Back closes Smart Adjust first
    BackHandler(enabled = !inPip && subPanelOpen) { if (subs.page != com.ghostsensei.drive.player.subs.SubPage.MAIN) subs.page = com.ghostsensei.drive.player.subs.SubPage.MAIN else subPanelOpen = false } // Back closes the subtitle panel first
    // v2.9.53 (Shakti, Nov 21 09:08 "animation properly motion ke sath smooth hona chahie"): the
    // floating card slides up + fades in (and out) instead of popping into existence.
    var miniOffset by remember { mutableStateOf(Offset.Zero) }
    var miniMeasured by remember { mutableStateOf(IntSize.Zero) }
    if (!inPip) androidx.compose.animation.AnimatedVisibility(
        visible = minimized,
        enter = slideInVertically(tween(180, easing = FastOutSlowInEasing)) { it / 2 } + fadeIn(tween(160)),
        exit = slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { it / 2 } + fadeOut(tween(200)),
    ) {
        // v2.9.52 (Shakti, Nov 20): YouTube-style FLOATING miniplayer - a small card at the bottom-END,
        // not a full-width black strip. Tap the card = expand back; inline play/pause + close on the video.
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().navigationBarsPadding()) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            val boundsW = with(density) { maxWidth.toPx() }
            val boundsH = with(density) { maxHeight.toPx() }
            val marginPx = with(density) { 12.dp.toPx() }
            val bottomPx = with(density) { 164.dp.toPx() }
            val shownMiniOffset = MiniCardMotion.clamp(miniOffset.x, miniOffset.y,
                boundsW, boundsH, miniMeasured.width.toFloat(), miniMeasured.height.toFloat(), marginPx, bottomPx)
            Surface(
                color = Color.Black,
                shape = RoundedCornerShape(12.dp),
                shadowElevation = 8.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset { IntOffset(shownMiniOffset.first.roundToInt(), shownMiniOffset.second.roundToInt()) }
                    // v2.9.52 review finding: the card must float ABOVE the app's bottom navigation
                    // (80dp) and the New FAB (56dp + 16dp margin) + 12dp spacing - never over them.
                    .padding(end = 12.dp, bottom = 164.dp)
                    .width(172.dp).testTag("in_app_mini_card")
                    .clip(RoundedCornerShape(12.dp))
                    .onSizeChanged { miniMeasured = it }
                    .pointerInput(boundsW, boundsH, miniMeasured) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            val boundedOrigin = MiniCardMotion.clamp(miniOffset.x, miniOffset.y,
                                boundsW, boundsH, miniMeasured.width.toFloat(), miniMeasured.height.toFloat(), marginPx, bottomPx)
                            val origin = Offset(boundedOrigin.first, boundedOrigin.second)
                            var total = Offset.Zero
                            var dragging = false
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val c = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!c.pressed) break
                                total += c.position - c.previousPosition
                                if (!dragging && total.getDistance() > viewConfiguration.touchSlop) dragging = true
                                if (dragging) {
                                    c.consume()
                                    val next = MiniCardMotion.clamp(origin.x + total.x, origin.y + total.y,
                                        boundsW, boundsH, miniMeasured.width.toFloat(), miniMeasured.height.toFloat(), marginPx, bottomPx)
                                    miniOffset = Offset(next.first, next.second)
                                }
                            }
                        }
                    }
                    .clickable { onExpand() },
            ) {
                Column {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                        AndroidView(
                            factory = { ctx ->
                                TextureView(ctx).also { tv ->
                                    textureViewRef = tv
                                    if (!isAudioOnly) exoPlayer.setVideoTextureView(tv)
                                }
                            },
                            update = { tv -> if (minimized && !inPip && textureViewRef !== tv && !isAudioOnly) { textureViewRef = tv; exoPlayer.setVideoTextureView(tv) } },
                            onReset = null,
                            onRelease = { tv -> if (textureViewRef === tv) { exoPlayer.clearVideoTextureView(tv); textureViewRef = null } },
                            modifier = Modifier.fillMaxSize(),
                        )
                        IconButton(
                            onClick = { if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play() },
                            modifier = Modifier.align(Alignment.Center),
                        ) {
                            Icon(
                                if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                tr("Play or pause", "Chalao ya roko", "चलाएँ या रोकें"),
                                tint = Color.White,
                                modifier = Modifier.size(36.dp).background(Color(0x66000000), CircleShape).padding(4.dp),
                            )
                        }
                        IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).size(30.dp)) {
                            Icon(Icons.Filled.Close, tr("Close", "Band karo", "बंद करें"), tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                    Text(currentItem.name, color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                }
            }
        }
    }
    if (minimized && !inPip) return
    // v2.9.50: the wrapper MUST be a Box, not a Column — an outer ColumnScope makes the root box's AnimatedVisibility
    // calls resolve to the ColumnScope extension instead of the top-level one and they fail to compile.
    Box(Modifier.fillMaxSize().background(Color.Black).testTag(if (inPip) "pip_video_body" else "expanded_video_body")) {
        Box(Modifier.fillMaxSize().testTag("original_video_box")) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(touchLocked) {
                detectTapGestures(
                    onTap = {
                        controlsVisible = !controlsVisible
                    },
                    onDoubleTap = { offset ->
                        if (touchLocked) return@detectTapGestures
                        val side = PlayerGestures.doubleTapSide(offset.x, size.width.toFloat())
                        if (side != 0) {
                            val now = System.currentTimeMillis()
                            // v2.9.51 (Shakti, Nov 20): seek per tap again - the v2.9.46 "one seek after
                            // the last tap" made him wait with his finger down; ExoPlayer supersedes pending seeks.
                            val plan = BurstSeek.plan(seekBurst, seekBurstAt, side, now, exoPlayer.currentPosition, burstBasePosMs, seekStepSec, durationMs)
                            pendingBurstTargetMs = -1L
                            skipPreview.clear()
                            // Publish the requested target only after the real seek guard accepts it.
                            // An accepted request still does not prove a decoded frame has landed.
                            val issued = BurstSeek.issue(plan, ::seekGuarded)
                            seekBurst = issued?.burst
                            seekBurstAt = issued?.burst?.tapId ?: 0L
                            burstBasePosMs = issued?.basePosMs ?: 0L
                        } else {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        }
                    },
                    onLongPress = {
                        if (touchLocked) return@detectTapGestures
                        // v2.9.16: 2x hold is free for everyone
                        holding2x = true
                        exoPlayer.playbackParameters = PlaybackParameters(2.0f)
                    },
                    onPress = {
                        tryAwaitRelease()
                        if (holding2x) {
                            holding2x = false
                            exoPlayer.playbackParameters = PlaybackParameters(normalSpeed)
                        }
                    }
                )
            }
            .pointerInput(touchLocked, smartAdjust.panelOpen, subPanelOpen) {
                if (touchLocked || smartAdjust.panelOpen || subPanelOpen) return@pointerInput // v2.9.9: no swipes through the Smart Adjust panel
                // v2.6: one detector for every finger gesture, so swipes and pinch never steal from each other.
                // 1 finger: horizontal = seek (preview while dragging, the stream jumps once on release),
                //           left half vertical = brightness, right half vertical = volume 0–200 %.
                // 2 fingers: pinch zoom + pan.
                awaitEachGesture {
                    // Preserve button taps. Child-owned drags retain ownership below.
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    val edge = PlayerGestures.isSystemEdge(down.position.y, h)
                    val slop = viewConfiguration.touchSlop
                    var mode = 0 // 0 none, 1 seek, 2 brightness, 3 volume, 4 pinch
                    val startPos = exoPlayer.currentPosition
                    var startBright = brightness
                    var startVol = volumePercent
                    var seekTarget = startPos
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        if (pressed.size >= 2) {
                            if (mode == 1) hudText = null
                            mode = 4
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            if (zoom != 1f || pan != Offset.Zero) {
                                zoomScale = (zoomScale * zoom).coerceIn(0.5f, 4.0f)
                                panOffset = if (abs(zoomScale - 1f) < 0.03f) Offset.Zero else panOffset + pan
                                showHud("Zoom: ${(zoomScale * 100).roundToInt()}%")
                            }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                            continue
                        }
                        if (mode == 4) continue // the rest of a pinch never turns into a swipe
                        if (mode == 0 && event.changes.any { it.isConsumed }) break
                        val c = event.changes.firstOrNull { it.id == down.id } ?: pressed.first()
                        val dx = c.position.x - down.position.x
                        val dy = c.position.y - down.position.y
                        if (mode == 0 && !edge && swipeGestures) {
                            mode = PlayerGestures.classify(dx, dy, down.position.x, w, slop)
                            if (mode == 3) { syncVolumeFromSystem(); startVol = volumePercent }
                            if (mode == 2) startBright = brightness
                        }
                        if (mode == 0) continue
                        c.consume()
                        when (mode) {
                            1 -> {
                                seekTarget = PlayerGestures.seekTarget(startPos, dx, w, durationMs)
                                val delta = seekTarget - startPos
                                val sign = if (delta >= 0) "+" else "-"
                                showHud("${formatTime(seekTarget)}  [$sign${formatTime(abs(delta))}]")
                                // v2.9.52 (Shakti, Nov 20): the bottom timeline and time text follow the
                                // finger LIVE during a drag seek (before: they jumped only on release).
                                if (durationMs > 0L) dragFrac = (seekTarget.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                            }

                            2 -> applyBrightness(PlayerGestures.brightnessFor(startBright, dy, h))
                            3 -> {
                                val v = PlayerGestures.volumeFor(startVol, dy, h)
                                if (v != volumePercent) applyVolumePercent(v)
                            }
                        }
                    }
                    when (mode) {
                        1 -> { seekGuarded(seekTarget); dragFrac = null }

                    }
                }
            }
    ) {
        // Video Surface (TextureView so zoom, aspect ratio, and screenshot capture work smoothly)
        if (!isAudioOnly) {
            val vRatio = when (aspectMode) {
                AspectRatioMode.RATIO_16_9 -> 16f / 9f
                AspectRatioMode.RATIO_4_3 -> 4f / 3f
                else -> if (videoWidth > 0 && videoHeight > 0) videoWidth.toFloat() / videoHeight else 16f / 9f
            }
            // FIT = the whole picture, touching two edges, black bars on the others (default for every video).
            // FILL/CROP cover the screen, STRETCH fills it, 16:9 / 4:3 force a ratio, ORIGINAL = fit at 85 %.
            // v2.9.9: with Smart Adjust open the picture is lifted above the panel (never covered)
            androidx.compose.foundation.layout.BoxWithConstraints(
                Modifier.fillMaxSize().padding(bottom = if (inPip) 0.dp else if (smartAdjust.panelOpen) adjustPanelDp else if (subPanelOpen) subPanelDp else 0.dp),
                contentAlignment = if (subtitlePictureAtTop) Alignment.TopCenter else Alignment.Center,
            ) {
                val boxW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                val boxH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                val (fitW, fitH) = VideoFit.fit(boxW, boxH, vRatio)
                val density = androidx.compose.ui.platform.LocalDensity.current
                val sizeMod = when (aspectMode) {
                    AspectRatioMode.STRETCH -> Modifier.fillMaxSize()
                    AspectRatioMode.ORIGINAL -> with(density) { Modifier.size((fitW * 0.85f).toDp(), (fitH * 0.85f).toDp()) }
                    else -> with(density) { Modifier.size(fitW.toDp(), fitH.toDp()) }
                }
                val modeScale = PlayerMath.modeScale(aspectMode, boxW, boxH, fitW, fitH)
                val (baseW, baseH) = when (aspectMode) {
                    AspectRatioMode.STRETCH -> boxW to boxH
                    AspectRatioMode.ORIGINAL -> fitW * 0.85f to fitH * 0.85f
                    else -> fitW to fitH
                }
                val (frW, frH) = Letterbox.frame(boxW, boxH, baseW, baseH, modeScale, zoomScale)
                androidx.compose.runtime.SideEffect { if (videoFramePx.width != frW || videoFramePx.height != frH) videoFramePx = androidx.compose.ui.geometry.Size(frW, frH) }
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).also { tv ->
                            textureViewRef = tv
                            exoPlayer.setVideoTextureView(tv)
                        }
                    },
                    update = { tv ->
                        // v2.7: a re-created view must be attached again, else the video is black with sound
                        if (textureViewRef !== tv) exoPlayer.setVideoTextureView(tv)
                        textureViewRef = tv
                    },
                    onReset = null,
                    onRelease = { tv -> if (textureViewRef === tv) { exoPlayer.clearVideoTextureView(tv); textureViewRef = null } },
                    modifier = sizeMod.graphicsLayer {
                        scaleX = zoomScale * modeScale
                        scaleY = zoomScale * modeScale
                        translationX = panOffset.x
                        translationY = panOffset.y
                    }
                )
                // Allocate the extra EGL context only while this panel can use it.
                if (smartAdjust.panelOpen) AndroidView(
                    factory = { ctx -> smartAdjust.engine.createPreview(ctx) },
                    onReset = null,
                    onRelease = { view -> smartAdjust.engine.releasePreview(view) },
                    modifier = sizeMod.graphicsLayer {
                        scaleX = zoomScale * modeScale; scaleY = zoomScale * modeScale
                        translationX = panOffset.x; translationY = panOffset.y
                    },
                )
                // Reset ↺ + hold-to-compare at the picture's bottom-right (only while the panel is open)
                SmartAdjustOverlay(smartAdjust, Modifier.align(Alignment.BottomEnd))
            }
        } else {
            // Audio Visualizer / Artwork view for audio streaming
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                    modifier = Modifier.size(140.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.MusicNote, null, tint = Color.White, modifier = Modifier.size(68.dp))
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(currentItem.name, color = Color.White, style = MaterialTheme.typography.titleLarge, maxLines = 2, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 32.dp))
                Spacer(Modifier.height(6.dp))
                Text("Live Streaming · ${formatBytes(currentItem.size)}", color = Color.White.copy(alpha = 0.7f))
            }
        }

        // v2.9.10 Subtitle Overlay: ONE renderer (SubtitleLine) for the real lines and the sample, every setting live.
        // External files: offset + speed applied here; embedded tracks: offset applied in the text renderer itself.
        val activeSubText = remember(positionMs, subs.offsetMs, subs.speed, externalCues, embeddedSubText, subEnabled) {
            if (!subEnabled) ""
            else if (externalCues.isNotEmpty()) com.ghostsensei.drive.player.subs.SubTiming.activeText(externalCues, positionMs, subs.offsetMs, subs.speed)
            else embeddedSubText
        }
        // While the panel is open and no line is on screen, a sample line (same renderer, same position) shows the look;
        // dragging it — or a real line — moves the REAL position.
        val subPanelShown = subPanelOpen && !inPip
        val shownSubText = if (activeSubText.isBlank() && subPanelShown) tr("Subtitle looks like this", "Subtitle aisa dikhega", "सबटाइटल ऐसा दिखेगा") else activeSubText
        val subPicRatio = if (isAudioOnly || aspectMode == AspectRatioMode.STRETCH || aspectMode == AspectRatioMode.FILL || aspectMode == AspectRatioMode.CROP || zoomScale > 1.01f) null
            else when (aspectMode) {
                AspectRatioMode.RATIO_16_9 -> 16f / 9f
                AspectRatioMode.RATIO_4_3 -> 4f / 3f
                else -> if (videoWidth > 0 && videoHeight > 0) videoWidth.toFloat() / videoHeight else null
            }
        com.ghostsensei.drive.player.subs.SubtitleOverlay(
            text = shownSubText,
            style = subs.style,
            pip = inPip,
            bottomInset = if (inPip) 0.dp else if (smartAdjust.panelOpen) adjustPanelDp else if (subPanelOpen) subPanelDp else 0.dp,
            pictureRatio = subPicRatio,
            pictureScale = if (aspectMode == AspectRatioMode.ORIGINAL) 0.85f else 1f,
            pictureTopAligned = subtitlePictureAtTop,
            draggable = subPanelShown,
            onMarginChange = { m -> subs.update { it.copy(bottomMarginDp = m) } },
        )
        // v2.9.42 (Shakti 5:53 PM): no loading animation for a wait that ends inside the grace window - a seek into
        // an already-downloaded range re-buffers in a few hundred ms. The wait itself is untouched: playback resumes
        // the moment data is ready; only a wait still running after the grace draws the spinner/chip.
        val spinnerVisible by produceState(initialValue = false, isBuffering) {
            value = false
            if (isBuffering) {
                // Draw only for a real data wait (StreamWait). A reopen on bytes already on the phone stays silent.
                while (true) {
                    val v = PlayerSpinner.showUi(exoPlayer.playWhenReady, exoPlayer.playbackState, bufferingSinceMs, System.currentTimeMillis(), StreamWait.active())
                    if (v) { value = true; break }
                    delay(100)
                }
            }
        }
        // Buffering Spinner — v2.7: with "Load ho raha hai… N%" while the file comes from Telegram
        if (spinnerVisible && playerError == null && !fullDownload && exoPlayer.playWhenReady) {
            Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.material3.CircularProgressIndicator(color = Color.White, modifier = Modifier.size(52.dp))
                if (!inPip) {
                    // v2.9.8 (Kanha): buffering is silent — only the spinner, no "Loading… 20 MB · KB/s" line on the video.
                    if (showLoadHelp) {
                        Spacer(Modifier.height(12.dp))
                        Column(
                            Modifier.background(Color(0xCC1E1E28), RoundedCornerShape(16.dp)).padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (LoadHelp.tooSlow(streamSpeed, currentTotalBytes(), currentItem.duration.toLong()) || streamSpeed < 256L * 1024) {
                                Text(LoadHelp.slowHint(playerLang()), color = Color.White, style = MaterialTheme.typography.bodySmall)
                                Spacer(Modifier.height(10.dp))
                            }
                            androidx.compose.material3.Button(onClick = { startDownloadThenPlay() }) { Text(LoadHelp.downloadPlayText(playerLang())) }
                            Spacer(Modifier.height(6.dp))
                            androidx.compose.material3.OutlinedButton(onClick = { openInOtherPlayer() }) { Text(LoadHelp.externalText(playerLang()), color = Color.White) }
                            androidx.compose.material3.TextButton(onClick = {
                                showLoadHelp = false
                                loadHelpDismissedAt = System.currentTimeMillis()
                            }) { Text(LoadHelp.keepWaitingText(playerLang()), color = Color.White.copy(alpha = 0.8f)) }
                        }
                    }
                }
            }
        }
        // v2.9.40 (Shakti): the download rate the player already measured in the background, brought to the
        // front - small chips at the bottom: buffering rate on the left while buffering, live download
        // rate on the right whenever bytes are actually moving. Hidden in PiP and over the adjust panel.
        if (!inPip && !smartAdjust.panelOpen && playerError == null) {
            val bufChip = if (spinnerVisible && exoPlayer.playWhenReady && !fullDownload) LoadHelp.bufferingChip(playerLang(), streamSpeed) else ""
            if (bufChip.isNotEmpty()) {
                Text(
                    bufChip, color = Color.White, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 14.dp, bottom = 132.dp)
                        .background(Color(0x991E1E28), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        // v2.9.52 (Shakti, Nov 20): the live download rate keeps its old always-on condition even with
        // the controls hidden (it never forces them back on) - parked at the bottom-right, under the
        // timeline zone. While the controls ARE visible it sits inside the buffer row instead (no duplicate).
        if (!inPip && !touchLocked && !controlsVisible && !smartAdjust.panelOpen && playerError == null) {
            val liveRateHidden = LoadHelp.liveSpeedChip(streamSpeed, streamActive)
            if (liveRateHidden.isNotEmpty()) {
                Text(
                    liveRateHidden, color = Color.White, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 14.dp, bottom = 14.dp)
                        .background(Color(0x991E1E28), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        // v2.9.5 "Download karke chalao": progress of the full download; plays by itself when done
        if (fullDownload && playerError == null && !inPip) {
            val total = currentTotalBytes()
            Column(
                Modifier.align(Alignment.Center).padding(24.dp)
                    .background(Color(0xCC1E1E28), RoundedCornerShape(16.dp)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(LoadHelp.downloadingLine(playerLang(), streamDownloaded, total, streamSpeed), color = Color.White, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { LoadHelp.percent(streamDownloaded, total) / 100f },
                    modifier = Modifier.fillMaxWidth(0.8f),
                )
                Spacer(Modifier.height(6.dp))
                androidx.compose.material3.TextButton(onClick = {
                    fullDownload = false
                    gateway.stopAllFullDownloads()
                    bufferingSinceMs = System.currentTimeMillis()
                    exoPlayer.play()
                }) { Text(LoadHelp.cancelText(playerLang()), color = Color.White) }
            }
        }
        playerError?.let { msg ->
            Column(
                Modifier.align(Alignment.Center).padding(24.dp)
                    .background(Color(0xCC1E1E28), RoundedCornerShape(16.dp)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(msg, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                androidx.compose.material3.Button(onClick = {
                    playerError = null
                    recovery.reset()
                    isBuffering = true
                    bufferingSinceMs = System.currentTimeMillis()
                    // v2.9.5: continue where it was (also when the error came before the first frame)
                    loadOriginal(resumePoint())
                    exoPlayer.play()
                }) { Text(com.ghostsensei.drive.core.UploadVisibility.retryText(playerLang())) }
                // v2.9.5: a format/codec this player can't do → another player app (VLC, MX…)
                Spacer(Modifier.height(6.dp))
                androidx.compose.material3.OutlinedButton(onClick = { openInOtherPlayer() }) { Text(LoadHelp.externalText(playerLang()), color = Color.White) }
                if (!fullDownload && !isExternal) {
                    androidx.compose.material3.TextButton(onClick = { playerError = null; startDownloadThenPlay() }) {
                        Text(LoadHelp.downloadPlayText(playerLang()), color = Color.White.copy(alpha = 0.85f))
                    }
                }
            }
        }

        // Resume Banner
        // v2.9.10: max 5 s, below the top bar (never over its icons), gone on seek / Start over / any panel
        LaunchedEffect(resumeBannerMs) {
            if (resumeBannerMs > 0L) { delay(ResumeChip.AUTO_HIDE_MS); resumeBannerMs = 0L }
        }
        LaunchedEffect(activeSheet, subPanelOpen, smartAdjust.panelOpen) {
            if (activeSheet != PlayerSheet.NONE || subPanelOpen || smartAdjust.panelOpen) resumeBannerMs = 0L
        }
        // v2.9.54 (Shakti, Nov 21 14:24): no resume/start-over popup on the YouTube-style route.
        if (ResumeChip.visible(inPip, resumeBannerMs, positionMs)) {
            Surface(
                color = Color(0xCC1E1E28),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = ResumeChip.TOP_OFFSET_DP.dp),
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Resumed from ", "Yahan se shuru: ", "यहाँ से शुरू: ") + formatTime(resumeBannerMs), color = Color.White, fontSize = 13.sp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        tr("Start over", "Shuru se", "शुरू से"),
                        color = Color(0xFFBAC3FF),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        modifier = Modifier.clickable {
                            exoPlayer.seekTo(0L)
                            resumeBannerMs = 0L
                        }
                    )
                }
            }
        }

        // Double-tap seek ripple + brightness (left) / volume (right) pills
        SeekRippleOverlay(seekBurst, if (isAudioOnly) androidx.compose.ui.geometry.Size.Zero else videoFramePx, panOffset)
        AnimatedVisibility(
            visible = levelKind != 0 && !inPip,
            enter = fadeIn(tween(150)) + scaleIn(tween(200, easing = FastOutSlowInEasing), initialScale = 0.9f),
            exit = fadeOut(tween(250)),
            modifier = Modifier.align(if (levelKind == 1) Alignment.TopStart else Alignment.TopEnd).padding(horizontal = 12.dp, vertical = 42.dp),
        ) {
            LevelPill(levelKind, levelValue, levelLabel)
        }

        // Center HUD for Seek / Zoom / 2x Speed
        val currentHud = if (inPip || holding2x) null else hudText
        // v2.9.16: the polished 2x animation while held, for everyone
        FastForwardHud(visible = holding2x && !inPip, compact = false)
        AnimatedVisibility(
            visible = currentHud != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 64.dp),
        ) {
            Surface(color = Color(0xBB000000), shape = RoundedCornerShape(12.dp)) {
                Text(
                    text = currentHud.orEmpty(),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }

        // Locked Mode Overlay (nothing but the picture + subtitles in the small PiP window)
        if (inPip) {
            // no controls in PiP: the system shows play/pause from the media session
        } else if (touchLocked) {
            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(20.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color(0xCC000000),
                    modifier = Modifier.size(50.dp).clip(CircleShape).clickable {
                        // v2.9.52 (Shakti, Nov 20): no "Screen Unlocked" popup - the lock icon going away says it
                        touchLocked = false
                        controlsVisible = true
                    }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Lock, contentDescription = "Unlock", tint = Color.White)
                    }
                }
            }
        } else {
            // Full MX Player On-Screen Controls
            AnimatedVisibility(
                visible = controlsVisible && !smartAdjust.panelOpen && !subPanelOpen,
                enter = fadeIn(tween(200, easing = FastOutSlowInEasing)),
                exit = fadeOut(tween(200, easing = FastOutSlowInEasing)),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(
                    Modifier.fillMaxSize().background(
                        // light scrim only behind the top and bottom bars; the picture itself stays untouched
                        Brush.verticalGradient(
                            0f to Color(0x8C000000), 0.2f to Color.Transparent,
                            0.72f to Color.Transparent, 1f to Color(0x99000000),
                        )
                    )
                ) {
                    // Top Bar: Back, Title, Ghost AI, Smart Adjust, Audio, Subtitles, PiP, More.
                    // v2.9.10 (Kanha): no "Ghost Player" label, one-line title, Audio + PiP into ⋮ More on a narrow bar.
                    val subInfo = buildList {
                        if (videoWidth > 0) add("${videoWidth}×${videoHeight}")
                        if (volumePercent > 100) add("Boost $volumePercent%")
                        if (normalSpeed != 1.0f) add("${normalSpeed}x")
                        if (externalSubName != null) add("CC: $externalSubName")
                        if (sleepTimerEndMs > 0L) add("😴 " + SleepTimer(sleepTimerEndMs).label(System.currentTimeMillis()))
                        if (sleepAtTrackEnd) add("😴 " + tr("end", "end pe", "अंत में"))
                        if (backgroundPlay) add("🎧")
                    }.joinToString(" · ")
                    val topActions = buildList {

                        if (!isExternal) add(TopBarAction("ai", Icons.Filled.AutoAwesome, "Ghost AI", Color(0xFFBAC3FF)) { onOpenAi() })
                        if (!isAudioOnly) {
                            // v2.9.9 Smart Adjust (cyan while a look is applied)
                            // v2.9.28: only on phones that can run it (the device rule, not a past GPU failure)
                            if (smartAdjust.supported) add(TopBarAction("adjust", Icons.Filled.AutoFixHigh, "Smart Adjust", if (smartAdjust.active) Brand.Cyan else Color.White) {
                                controlsVisible = false; smartAdjust.open()
                            })
                        }
                        add(TopBarAction("audio", Icons.Filled.AudioFile, "Audio Track") { activeSheet = PlayerSheet.AUDIO })
                        add(TopBarAction("subs", Icons.Filled.Subtitles, "Subtitles") {
                            activeSheet = PlayerSheet.NONE; controlsVisible = false; if (smartAdjust.panelOpen) smartAdjust.done(); subPanelOpen = true
                        })
                        if (Build.VERSION.SDK_INT >= 26 && !isAudioOnly) {
                            add(TopBarAction("pip", Icons.Filled.PictureInPictureAlt, "PiP") {
                                if (!PlayerSystem.enterPip(activity, videoWidth, videoHeight)) {
                                    showHud(tr("This phone does not allow PiP", "Is phone pe PiP allowed nahi hai", "इस फ़ोन पर PiP की अनुमति नहीं है"))
                                }
                            })
                        }
                        // v2.9.50 (Shakti, Nov 20): MX/YouTube-style visible Up-next entry — the queue already exists, it was buried under More
                        if (playingQueue.size > 1) add(TopBarAction("queue", Icons.AutoMirrored.Filled.QueueMusic, tr("Up next", "Agla video", "अगला वीडियो")) { activeSheet = PlayerSheet.QUEUE })
                        add(TopBarAction("more", Icons.Filled.MoreVert, "More") { activeSheet = PlayerSheet.MORE })
                        
                    }
                    PlayerTopBar(
                        title = currentItem.name,
                        subInfo = subInfo,
                        onBack = { handlePlayerBack() },
                        actions = topActions,
                        modifier = Modifier
                            .animateEnterExit(
                                enter = slideInVertically(tween(220, easing = FastOutSlowInEasing)) { -it / 2 },
                                exit = slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { -it / 2 },
                            )
                            .fillMaxWidth().statusBarsPadding()
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag("player_original_top"),
                    )

                    // Center Quick Transport Controls (Prev, -10s, Play/Pause, +10s, Next)
                    val transportBtn = 48.dp
                    val transportIcon = 36.dp
                    val playBtn = 68.dp
                    val playIcon = 42.dp
                    Row(
                        Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // v2.9.54 (Shakti, Nov 21 14:24 "previous ka bhi option lao, beech mein rakho"):
                        // the watch page transport is the balanced five - prev, -10s, play, +10s, next.
                        IconButton(
                            onClick = {
                                val idx = playingQueue.indexOfFirst { it.messageId == currentItem.messageId }
                                if (idx > 0) {
                                    releaseStreams()
                                    currentItem = playingQueue[idx - 1]
                                } else { exoPlayer.seekTo(0L); lastKnownPosMs = 0L }
                            },
                            modifier = Modifier.size(transportBtn)
                        ) {
                            Icon(com.ghostsensei.drive.data.IconPack.icon("player_prev", Icons.Filled.SkipPrevious), "Previous", tint = Color.White, modifier = Modifier.size(transportIcon))
                        }
                        IconButton(
                            onClick = {
                                seekGuarded(SeekRules.skipTarget(exoPlayer.currentPosition, -seekStepMs, durationMs))
                            },
                            modifier = Modifier.size(transportBtn)
                        ) {
                            Icon(when (seekStepSec) { 5 -> Icons.Filled.Replay5; 30 -> Icons.Filled.Replay30; 10 -> Icons.Filled.Replay10; else -> Icons.Filled.FastRewind }, "-${seekStepSec}s", tint = Color.White, modifier = Modifier.size(transportIcon))
                        }
                        Surface(
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.22f),
                            modifier = Modifier.size(playBtn).testTag("player_play_pause").clip(CircleShape).clickable {
                                if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                MorphPlayPause(isPlaying, Modifier.size(playIcon))
                            }
                        }
                        IconButton(
                            onClick = {
                                // v2.9.5: was clamped to durationMs — 0 for a video sent as a file → restarted from the start
                                seekGuarded(SeekRules.skipTarget(exoPlayer.currentPosition, seekStepMs, durationMs))
                            },
                            modifier = Modifier.size(transportBtn)
                        ) {
                            Icon(when (seekStepSec) { 5 -> Icons.Filled.Forward5; 30 -> Icons.Filled.Forward30; 10 -> Icons.Filled.Forward10; else -> Icons.Filled.FastForward }, "+${seekStepSec}s", tint = Color.White, modifier = Modifier.size(transportIcon))
                        }
                        IconButton(
                            onClick = {
                                val idx = playingQueue.indexOfFirst { it.messageId == currentItem.messageId }
                                if (idx >= 0 && idx + 1 < playingQueue.size) {
                                    releaseStreams()
                                    currentItem = playingQueue[idx + 1]
                                }
                            },
                            modifier = Modifier.size(transportBtn)
                        ) {
                            Icon(com.ghostsensei.drive.data.IconPack.icon("player_next", Icons.Filled.SkipNext), "Next", tint = Color.White, modifier = Modifier.size(transportIcon))
                        }
                    }

                    // Bottom Bar: YouTube-style Seekbar (with grey buffered range + bookmark/A-B markers) & MX Shortcut Row
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .animateEnterExit(
                                enter = slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 3 },
                                exit = slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { it / 3 },
                            )
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        // v2.9.46: actual frame at the skip target while a burst runs (best-effort;
                        // the time text in the seekbar row below always shows regardless)
                        if (pendingBurstTargetMs >= 0L) {
                            val pv = burstPreviewBitmap
                            if (pv != null) {
                                androidx.compose.foundation.Image(
                                    pv,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .align(Alignment.CenterHorizontally)
                                        .padding(bottom = 8.dp)
                                        .width(200.dp)
                                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)),
                                )
                            }
                        }
                        // Original full time/seek row, including honest elapsed and total labels.
                        Row(Modifier.testTag("player_overlay_timeline"), verticalAlignment = Alignment.CenterVertically) {
                            Text(PlaybackTime.elapsed(dragFrac?.takeIf { PlaybackTime.knownDuration(durationMs) }?.let { (it * durationMs).toLong() } ?: if (pendingBurstTargetMs >= 0L) pendingBurstTargetMs else positionMs), color = Color.White, fontSize = 12.sp, modifier = Modifier.testTag("player_elapsed_time"))
                            Box(
                                Modifier
                                    .weight(1f)
                                    .padding(horizontal = 10.dp)
                                    .height(28.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                val dur = durationMs.coerceAtLeast(1L).toFloat()
                                val bufFrac = (bufferedMs.toFloat() / dur).coerceIn(0f, 1f)
                                val posFrac = dragFrac ?: ((if (pendingBurstTargetMs >= 0L) pendingBurstTargetMs else positionMs).toFloat() / dur).coerceIn(0f, 1f)
                                Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                                    // Unbuffered track
                                    drawRect(Color.White.copy(alpha = 0.16f), size = size)
                                    // Grey YouTube-style read-ahead buffered bar
                                    drawRect(Color(0xFF9FD3FF).copy(alpha = 0.95f), size = Size(size.width * bufFrac, size.height))
                                    // Played bar
                                    drawRect(Brand.accentHorizontal, size = Size(size.width * posFrac, size.height))
                                    // Bookmark ticks
                                    for (bm in bookmarks) {
                                        val x = (bm.timeMs.toFloat() / dur).coerceIn(0f, 1f) * size.width
                                        drawCircle(Color(0xFFFFD54F), radius = 5.dp.toPx(), center = Offset(x, size.height / 2f))
                                    }
                                    // A-B Repeat markers
                                    pointAMs?.let { a ->
                                        val x = (a.toFloat() / dur).coerceIn(0f, 1f) * size.width
                                        drawCircle(Color(0xFF00E676), radius = 6.dp.toPx(), center = Offset(x, size.height / 2f))
                                    }
                                    pointBMs?.let { b ->
                                        val x = (b.toFloat() / dur).coerceIn(0f, 1f) * size.width
                                        drawCircle(Color(0xFFFF5252), radius = 6.dp.toPx(), center = Offset(x, size.height / 2f))
                                    }
                                }
                                val seekSrc = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                                val seekDragged by seekSrc.collectIsDraggedAsState()
                                val seekPressed by seekSrc.collectIsPressedAsState()
                                // Drag = preview only (time bubble); the stream jumps once, when the finger lifts.
                                Slider(
                                    value = posFrac,
                                    onValueChange = { frac -> dragFrac = frac },
                                    onValueChangeFinished = {
                                        dragFrac?.let { frac ->
                                            // v2.9.5: no length known yet → say so instead of jumping to 0
                                            val target = SeekRules.barTarget(frac, durationMs)
                                            if (target == null) showHud(LoadHelp.lengthUnknownText(playerLang()))
                                            else seekGuarded(target)
                                        }
                                        dragFrac = null
                                    },
                                    interactionSource = seekSrc,
                                    thumb = { SeekThumb(seekDragged || seekPressed, formatTime((posFrac * dur).toLong())) },
                                    colors = androidx.compose.material3.SliderDefaults.colors(
                                        thumbColor = Color.White,
                                        activeTrackColor = Color.Transparent,
                                        inactiveTrackColor = Color.Transparent,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            Text(PlaybackTime.total(durationMs), color = Color.White, fontSize = 12.sp, modifier = Modifier.testTag("player_total_time"))

                        }

                        // Preserve the original buffer status and action row.
                        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp).testTag("player_original_buffer"), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                PlayerBuffer.snapshot(positionMs, bufferedMs, durationMs, TdDataSource.MAX_BUFFER_MS.toLong()).label() +
                                    " · " + PlayerBuffer.untilLabel(positionMs, bufferedMs),
                                color = Color.White.copy(alpha = 0.78f), fontSize = 11.sp,
                                modifier = Modifier.weight(1f),
                            )
                            // v2.9.52 (Shakti, Nov 20): live download rate moved off the video - directly
                            // under the timeline, RIGHT side ("right side par hi rahega, bas neeche").
                            val liveRate = LoadHelp.liveSpeedChip(streamSpeed, streamActive)
                            if (liveRate.isNotEmpty()) Text(liveRate, color = Color.White.copy(alpha = 0.78f), fontSize = 11.sp)
                        }

                        // MX Bottom Action Row: Lock, Orientation, Speed, A-B Repeat, Bookmark, Screenshot, Aspect Ratio
                        // v2.9.52 (Shakti, Nov 20): FULLSCREEN keeps this full row; the minimal watch page
                        // moves these tools into the top settings sheet instead.
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("player_original_actions"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = {
                                // v2.9.52 (Shakti, Nov 20): no "Screen locked" popup - the lock overlay itself says it
                                touchLocked = true
                            }) {
                                Icon(Icons.Filled.LockOpen, "Lock", tint = Color.White)
                            }
                            IconButton(onClick = {
                                val next = if (PlayerNavigation.rotateToLandscape(landscapeNow)) {
                                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                } else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                userOrientation = true
                                activity?.requestedOrientation = next
                                showHud(if (next == ActivityInfo.SCREEN_ORIENTATION_PORTRAIT) "Portrait" else "Landscape")
                            }) {
                                Icon(com.ghostsensei.drive.data.IconPack.icon("player_rotate", Icons.Filled.ScreenRotation), "Rotate", tint = Color.White)
                            }
                            TextButton(onClick = { activeSheet = PlayerSheet.SPEED }) {
                                Icon(Icons.Filled.Speed, null, tint = Color.White, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("${normalSpeed}x", color = Color.White)
                            }
                            TextButton(onClick = {
                                val next = AbRepeat(pointAMs, pointBMs).tap(positionMs)
                                pointAMs = next.a
                                pointBMs = next.b
                                showHud(
                                    when {
                                        next.active -> tr("A-B loop: ", "A-B loop: ", "A-B लूप: ") + "${formatTime(next.a!!)} → ${formatTime(next.b!!)}"
                                        next.a != null -> tr("Point A set ", "Point A set ", "पॉइंट A सेट ") + "(${formatTime(next.a)}) · " +
                                            tr("tap again for B", "B ke liye phir dabao", "B के लिए फिर दबाएँ")
                                        else -> tr("A-B loop off", "A-B loop band", "A-B लूप बंद")
                                    }
                                )
                            }) {
                                val abLabel = when {
                                    pointAMs != null && pointBMs != null -> "A↔B"
                                    pointAMs != null -> "A.."
                                    else -> "A-B"
                                }
                                Text(abLabel, color = if (pointAMs != null) Color(0xFF00E676) else Color.White, fontWeight = FontWeight.Bold)
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    bookmarks = if (isExternal) (bookmarks + com.ghostsensei.drive.core.VideoBookmark(positionMs, "At ${formatTime(positionMs)}")).sortedBy { it.timeMs }
                                else repo.addBookmark(currentItem.messageId, positionMs, "At ${formatTime(positionMs)}")
                                    showHud("Bookmark saved at ${formatTime(positionMs)} 🔖")
                                }
                            }) {
                                Icon(Icons.Filled.BookmarkAdd, "Bookmark", tint = Color.White)
                            }
                            if (!isAudioOnly) {
                                IconButton(onClick = {
                                    scope.launch {
                                        val msg = captureScreenshotToGallery(context, smartAdjust.engine.displayedTexture(textureViewRef), currentItem, positionMs, videoWidth, videoHeight)
                                        showHud(msg)
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    }
                                }) {
                                    Icon(Icons.Filled.CameraAlt, "Screenshot", tint = Color.White)
                                }
                                IconButton(onClick = {
                                    val modes = AspectRatioMode.entries
                                    val next = modes[(modes.indexOf(aspectMode) + 1) % modes.size]
                                    aspectMode = next
                                    zoomScale = 1f
                                    panOffset = Offset.Zero
                                    showHud(next.title())
                                }) {
                                    Icon(Icons.Filled.AspectRatio, "Aspect Ratio", tint = Color.White)
                                }
                            }
                        }
                    }
                }
            }
        }



        // v2.9.9 Smart Adjust panel: compact, ≤ 40 % height, the video stays above it
        if (!inPip) {
            SmartAdjustPanel(smartAdjust, Modifier.align(Alignment.BottomCenter), onHeightChanged = { adjustPanelDp = it })
        }

        // v2.9.10 (Kanha 9:06 PM, MX-style): Open · Sync · Speed · Panel · Customization, all live on the video. (v2.9.15: AI subtitles removed)
        if (!inPip && subPanelOpen) {
            val textOff = exoPlayer.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
            val timingChecked = subtitleTiming.values.count { it.status == SubtitleTimingMatch.Status.PARSED || it.status == SubtitleTimingMatch.Status.EMPTY }
            val timingUnavailable = subtitleTiming.size - timingChecked
            val timingStatus = when {
                subtitleTimingError -> "Could not read subtitle list. Reopen to retry"
                allDriveSubs == null -> "Reading subtitle list"
                else -> "Checked $timingChecked / ${allDriveSubs?.size ?: 0}" +
                    (if (timingUnavailable > 0) " · $timingUnavailable unavailable" else "") +
                    (if (subtitleTimingScanning) " · checking" else "") +
                    (if (subtitleVideoMs <= 0L) " · waiting for video duration" else "")
            }
            val subSources = buildList {
                SubtitleTimingMatch.rank(allDriveSubs ?: driveSubCandidates, subtitleVideoMs,
                    { subtitleTiming[subtitleKey(it)] }, { it.name }).forEach { subItem ->
                    add(com.ghostsensei.drive.player.subs.SubSource(subItem.name, externalSubMessageId == subItem.messageId, !subLoading,
                        best = SubtitleTimingMatch.matches(subtitleVideoMs, subtitleTiming[subtitleKey(subItem)]),
                        timingLabel = SubtitleTimingMatch.label(subtitleVideoMs, subtitleTiming[subtitleKey(subItem)], subtitleTimingScanning)) { loadDriveSubtitle(subItem) })
                }
                currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.forEach { group ->
                    for (i in 0 until group.length) {
                        val fmt = group.getTrackFormat(i)
                        val label = listOfNotNull(fmt.label, fmt.language).joinToString(" · ").ifBlank { "Track ${i + 1}" }
                        add(com.ghostsensei.drive.player.subs.SubSource(label, group.isTrackSelected(i) && externalCues.isEmpty() && !textOff) {
                            subtitleRequests.cancel(); subLoading = false
                            externalCues = emptyList(); externalSubName = null; externalSubMessageId = null
                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                .setOverrideForType(androidx.media3.common.TrackSelectionOverride(group.mediaTrackGroup, i)).build()
                            subEnabled = true
                        })
                    }
                }
            }
            com.ghostsensei.drive.player.subs.SubtitlePanel(
                c = subs,
                onDone = { subPanelOpen = false },
                onHeightChanged = { subPanelDp = it },
                sources = subSources,
                externalName = externalSubName,
                externalCues = externalCues,
                onOpenDrive = { activeSheet = PlayerSheet.DRIVE_SUBS },
                onOpenPhone = { phoneSubtitleRequest = beginSubtitleRequest(); subLoading = false; pickExternalSub.launch("*/*") },
                onRemoveExternal = { subtitleRequests.cancel(); subLoading = false; externalCues = emptyList(); externalSubName = null; externalSubMessageId = null },
                positionMs = positionMs,
                onSeek = { exoPlayer.seekTo(it) },
                pictureRatio = subPicRatio ?: 16f / 9f,
                timingStatus = timingStatus,
                onRetryTiming = if (subtitleTimingError || subtitleTiming.values.any { it.status == SubtitleTimingMatch.Status.FAILED }) ({ subtitleTimingAttempt += 1 }) else null,
                modifier = Modifier.align(Alignment.BottomCenter).testTag("subtitle_panel"),
            )
            if (subLoading) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(bottom = subPanelDp))
        }
    }

    // ------------------------------------------------------------------ MX Player Sheets (A6)
    streamDiagnosticText?.let { diagnostic ->
        AlertDialog(
            onDismissRequest = { streamDiagnosticText = null },
            title = { Text("Stream diagnostics") },
            text = {
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(diagnostic, modifier = Modifier.verticalScroll(rememberScrollState()))
                }
            },
            confirmButton = { TextButton(onClick = { streamDiagnosticText = null }) { Text("Close") } },
        )
    }

    when (activeSheet) {
        PlayerSheet.NONE -> Unit

        // v2.9.52 (Shakti, Nov 20): open the settings sheet at a usable height at once -
        // he had to drag it up by hand before.
        PlayerSheet.MORE -> {
            val driveOnly = setOf(tr("Favourite", "Favourite", "पसंदीदा"))
            val saveAction = if (external?.onSave != null) MoreAction(Icons.Filled.CloudUpload, tr("Save to Ghost Drive", "Ghost Drive mein save", "Ghost Drive में सेव")) {
                activeSheet = PlayerSheet.NONE; external.onSave.invoke()
            } else null
            val actions = playerMoreActions(saveAction, listOf(
                MoreAction(Icons.Filled.AudioFile, tr("Audio track", "Audio track", "ऑडियो ट्रैक")) { activeSheet = PlayerSheet.AUDIO },
                MoreAction(Icons.Filled.Subtitles, tr("Subtitles", "Subtitle", "सबटाइटल")) { activeSheet = PlayerSheet.NONE; controlsVisible = false; if (smartAdjust.panelOpen) smartAdjust.done(); subPanelOpen = true },
                MoreAction(Icons.AutoMirrored.Filled.QueueMusic, tr("Playing queue", "Queue", "कतार")) { activeSheet = PlayerSheet.QUEUE },
                MoreAction(Icons.Filled.AspectRatio, tr("Aspect ratio", "Aspect ratio", "आस्पेक्ट रेशियो")) { activeSheet = PlayerSheet.ASPECT },
                MoreAction(Icons.Filled.Tune, tr("Display", "Display", "डिस्प्ले")) { activeSheet = PlayerSheet.DISPLAY },
                MoreAction(Icons.Filled.Headphones, if (backgroundPlay) tr("Background play: ON", "Background play: ON", "बैकग्राउंड प्ले: चालू") else tr("Background play: OFF", "Background play: OFF", "बैकग्राउंड प्ले: बंद")) {
                    backgroundPlay = !backgroundPlay
                    showHud(
                        if (backgroundPlay) tr("Keeps playing when you leave the app 🎧", "App band karne pe bhi chalta rahega 🎧", "ऐप छोड़ने पर भी चलता रहेगा 🎧")
                        else tr("Background play off", "Background play band", "बैकग्राउंड प्ले बंद")
                    )
                },
                MoreAction(Icons.Filled.PictureInPicture, tr("Pop-up (PiP)", "Chhoti window (PiP)", "छोटी विंडो (PiP)")) {
                    activeSheet = PlayerSheet.NONE
                    if (!PlayerSystem.enterPip(activity, videoWidth, videoHeight)) showHud(tr("This phone does not allow PiP", "Is phone pe PiP allowed nahi hai", "इस फ़ोन पर PiP की अनुमति नहीं है"))
                },
                MoreAction(Icons.Filled.Bookmark, tr("Bookmarks", "Bookmark", "बुकमार्क")) { activeSheet = PlayerSheet.BOOKMARK },
                // v2.9.20 (Kanha 5:15 PM): "Cut" removed from this sheet
                MoreAction(if (currentItem.starred) Icons.Filled.Star else Icons.Filled.StarBorder, tr("Favourite", "Favourite", "पसंदीदा")) {
                    activeSheet = PlayerSheet.NONE
                    val nextStar = !currentItem.starred
                    currentItem = currentItem.copy(starred = nextStar)
                    vm?.star(listOf(com.ghostsensei.drive.data.DriveItem.File(currentItem)), nextStar)
                    showHud(if (nextStar) tr("Added to favourites ⭐", "Favourite mein add ⭐", "पसंदीदा में जोड़ा ⭐") else tr("Removed from favourites", "Favourite se hataya", "पसंदीदा से हटाया"))
                },
                MoreAction(Icons.Filled.Info, tr("Information", "Jaankari", "जानकारी")) { activeSheet = PlayerSheet.INFO },
                // v2.9.20 (Kanha 5:15 PM): "Share" removed from this sheet (file sharing elsewhere stays)
                MoreAction(Icons.Filled.CameraAlt, tr("Screenshot", "Screenshot", "स्क्रीनशॉट")) {
                    activeSheet = PlayerSheet.NONE
                    scope.launch {
                        val msg = captureScreenshotToGallery(context, smartAdjust.engine.displayedTexture(textureViewRef), currentItem, positionMs, videoWidth, videoHeight)
                        showHud(msg)
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                },
                MoreAction(Icons.Filled.Speed, tr("Speed", "Speed", "स्पीड")) { activeSheet = PlayerSheet.SPEED },
                MoreAction(Icons.Filled.Timer, if (sleepTimerEndMs > 0L || sleepAtTrackEnd) tr("Sleep timer: ON", "Sleep timer: ON", "स्लीप टाइमर: चालू") else tr("Sleep timer", "Sleep timer", "स्लीप टाइमर")) { activeSheet = PlayerSheet.SLEEP },

                MoreAction(Icons.AutoMirrored.Filled.HelpOutline, tr("Gestures help", "Gestures kaise", "जेस्चर मदद")) { activeSheet = PlayerSheet.TUTORIAL },
            )).filterNot { isExternal && it.label in driveOnly } // v2.9.17: Telegram/Drive-only actions hidden for phone files
            PlayerMoreSheet(actions, { activeSheet = PlayerSheet.NONE }, {
                streamDiagnosticText = "App " + com.ghostsensei.drive.BuildConfig.VERSION_NAME + "\n" +
                    PlayerBuffer.snapshot(positionMs, bufferedMs, durationMs, TdDataSource.MAX_BUFFER_MS.toLong()).label() +
                    "\nis_loading=" + exoPlayer.isLoading + " playback_state=" + exoPlayer.playbackState +
                    " play_when_ready=" + exoPlayer.playWhenReady + "\n" + streamDiagnostics.summary()
                activeSheet = PlayerSheet.NONE
            })
        }


        PlayerSheet.AUDIO -> ModalBottomSheet(onDismissRequest = { activeSheet = PlayerSheet.NONE }) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("Audio track & volume boost", "Audio track aur volume boost", "ऑडियो ट्रैक और वॉल्यूम बूस्ट"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                val audioGroups = remember(currentTracks) {
                    currentTracks.groups.mapIndexedNotNull { idx, g -> if (g.type == C.TRACK_TYPE_AUDIO) idx to g else null }
                }
                if (audioGroups.isEmpty()) {
                    Text(tr("Only one audio track in this video", "Is video mein ek hi audio track hai", "इस वीडियो में एक ही ऑडियो ट्रैक है"), style = MaterialTheme.typography.bodyMedium)
                } else {
                    audioGroups.forEach { (gIdx, group) ->
                        for (tIdx in 0 until group.length) {
                            val fmt = group.getTrackFormat(tIdx)
                            val selected = group.isTrackSelected(tIdx)
                            val label = listOfNotNull(
                                fmt.label,
                                fmt.language,
                                fmt.sampleMimeType,
                                if (fmt.channelCount > 0) "${fmt.channelCount}ch" else null
                            ).joinToString(" · ").ifBlank { tr("Audio track", "Audio track", "ऑडियो ट्रैक") + " #${gIdx + 1}" }
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable {
                                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                        .buildUpon()
                                        .setOverrideForType(
                                            androidx.media3.common.TrackSelectionOverride(group.mediaTrackGroup, tIdx)
                                        )
                                        .build()
                                    showHud("🔊 $label")
                                }.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, null, tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.width(12.dp))
                                Text(label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    }
                }
                HorizontalDivider()
                Text(tr("Volume (up to 200% boost): ", "Volume (200% tak boost): ", "वॉल्यूम (200% तक बूस्ट): ") + "$volumePercent%", fontWeight = FontWeight.Medium)
                Slider(
                    value = volumePercent.toFloat(),
                    onValueChange = { applyVolumePercent(it.roundToInt()) },
                    valueRange = 0f..200f,
                )
                if (volumePercent > 150) {
                    Text(tr("Very loud: may crackle on small phone speakers", "Bahut tez: phone speaker pe awaaz phat sakti hai", "बहुत तेज़: फ़ोन स्पीकर पर आवाज़ फट सकती है"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Play in background", "Background mein chalao", "बैकग्राउंड में चलाएँ"), fontWeight = FontWeight.Medium)
                        Text(tr("Audio keeps playing when you leave the app (media notification)", "App se bahar jaane pe bhi awaaz chalti rahegi (notification ke saath)", "ऐप से बाहर जाने पर भी आवाज़ चलती रहेगी (नोटिफ़िकेशन के साथ)"), style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = backgroundPlay, onCheckedChange = { backgroundPlay = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Pop-up on Home (PiP)", "Home dabane pe chhoti window (PiP)", "होम दबाने पर छोटी विंडो (PiP)"), fontWeight = FontWeight.Medium)
                        Text(tr("A playing video shrinks to a small window", "Chalti video chhoti window ban jayegi", "चलता वीडियो छोटी विंडो बन जाएगा"), style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = autoPip, onCheckedChange = { autoPip = it })
                }
                Spacer(Modifier.height(16.dp))
            }
        }

        PlayerSheet.SUBTITLE -> Unit // v2.9.9: replaced by the compact subtitle panel over the player

        PlayerSheet.DRIVE_SUBS -> ModalBottomSheet(onDismissRequest = { activeSheet = PlayerSheet.NONE }) {
            // The shared cancellable timing scan populates this list, even when opened without the panel.
            var q by remember { mutableStateOf("") }
            Column(Modifier.padding(bottom = com.ghostsensei.drive.ui.rememberImeFallbackBottom()).padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("Subtitle from Drive", "Drive se subtitle", "ड्राइव से सबटाइटल"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = q,
                    onValueChange = { q = it },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    placeholder = { Text(tr("Search .srt / .vtt / .ass", ".srt / .vtt / .ass dhoondo", ".srt / .vtt / .ass खोजें")) },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (subLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                val all = allDriveSubs
                when {
                    subtitleTimingError -> {
                        Text("Could not read the subtitle list")
                        TextButton(onClick = { subtitleTimingAttempt += 1 }) { Text("Retry") }
                    }
                    all == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    all.isEmpty() -> Text(
                        tr("No subtitle files in your Drive yet. Upload a .srt/.vtt file, or load one from the phone.",
                            "Drive mein abhi koi subtitle file nahi hai. .srt/.vtt upload karo, ya phone se lagao.",
                            "ड्राइव में अभी कोई सबटाइटल फ़ाइल नहीं है। .srt/.vtt अपलोड करें, या फ़ोन से लगाएँ।"),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    else -> {
                        val ranked = SubtitleTimingMatch.rank(all, subtitleVideoMs, { subtitleTiming[subtitleKey(it)] }, { it.name })
                        val shown = if (q.isBlank()) ranked else ranked.filter { it.name.contains(q.trim(), ignoreCase = true) }
                        Text("${shown.size} / ${all.size}", style = MaterialTheme.typography.bodySmall)
                        Text("Green: end timing ±1 min, not dialogue sync.", style = MaterialTheme.typography.bodySmall)
                        LazyColumn(Modifier.heightIn(max = 360.dp)) {
                            items(shown, key = { it.messageId }) { subItem ->
                                com.ghostsensei.drive.player.subs.SubtitleSourceRow(
                                    com.ghostsensei.drive.player.subs.SubSource(subItem.name, externalSubMessageId == subItem.messageId, !subLoading,
                                        best = SubtitleTimingMatch.matches(subtitleVideoMs, subtitleTiming[subtitleKey(subItem)]),
                                        timingLabel = SubtitleTimingMatch.label(subtitleVideoMs, subtitleTiming[subtitleKey(subItem)], subtitleTimingScanning)) {
                                        loadDriveSubtitle(subItem)
                                    }, Modifier.padding(vertical = 3.dp))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }

        PlayerSheet.QUEUE -> ModalBottomSheet(onDismissRequest = { activeSheet = PlayerSheet.NONE }) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Playing Queue (${playingQueue.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("Auto-play next", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.width(6.dp))
                    Switch(checked = autoPlayNext, onCheckedChange = { autoPlayNext = it })
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 340.dp)) { // v2.9.27: max, not fixed
                    items(playingQueue, key = { it.messageId }) { qItem ->
                        val active = qItem.messageId == currentItem.messageId
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .background(if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                                .clickable {
                                    if (!active) {
                                        releaseStreams()
                                        currentItem = qItem
                                    }
                                    activeSheet = PlayerSheet.NONE
                                }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(if (active) Icons.Filled.PlayArrow else Icons.AutoMirrored.Filled.QueueMusic, null)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(qItem.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                                Text(formatBytes(qItem.size), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }

        PlayerSheet.ASPECT -> ModalBottomSheet(onDismissRequest = { activeSheet = PlayerSheet.NONE }) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Aspect ratio", "Aspect ratio (screen size)", "आस्पेक्ट रेशियो"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                AspectRatioMode.entries.forEach { m ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                            aspectMode = m
                            zoomScale = 1f
                            panOffset = Offset.Zero
                            activeSheet = PlayerSheet.NONE
                            showHud(m.title())
                        }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.AspectRatio, null)
                        Spacer(Modifier.width(14.dp))
                        Text(m.title(), fontWeight = if (aspectMode == m) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }

        PlayerSheet.DISPLAY -> ModalBottomSheet(onDismissRequest = { activeSheet = PlayerSheet.NONE }) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(tr("Display", "Display", "डिस्प्ले"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(tr("Brightness: ", "Brightness: ", "ब्राइटनेस: ") + "${(brightness * 100).roundToInt()}%")
                Slider(value = brightness, onValueChange = { applyBrightness(it) }, valueRange = 0.02f..1.0f)

                Text(tr("Screen rotation", "Screen ghumana", "स्क्रीन घुमाना"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { userOrientation = true; activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }) { Text(tr("Landscape", "Leta hua", "लैंडस्केप")) }
                    OutlinedButton(onClick = { userOrientation = true; activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }) { Text(tr("Portrait", "Seedha", "पोर्ट्रेट")) }
                    OutlinedButton(onClick = { userOrientation = false; autoOrient() }) { Text(tr("Auto", "Auto", "ऑटो")) }
                }

                Text(tr("Hide controls after", "Controls kitni der baad chhupein", "कंट्रोल कितनी देर बाद छिपें"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2, 4, 8).forEach { sec ->
                        FilterChip(selected = controlsTimeoutSec == sec, onClick = { controlsTimeoutSec = sec }, label = { Text("$sec sec") })
                    }
                }
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Pop-up on Home (PiP)", "Home dabane pe chhoti window (PiP)", "होम दबाने पर छोटी विंडो (PiP)"), Modifier.weight(1f))
                    Switch(checked = autoPip, onCheckedChange = { autoPip = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Play in background", "Background mein chalao", "बैकग्राउंड में चलाएँ"), Modifier.weight(1f))
                    Switch(checked = backgroundPlay, onCheckedChange = { backgroundPlay = it })
                }
                Spacer(Modifier.height(16.dp))
            }
        }

        PlayerSheet.BOOKMARK -> ModalBottomSheet(onDismissRequest = { activeSheet = PlayerSheet.NONE }) {
            var note by remember { mutableStateOf("") }
            Column(Modifier.padding(bottom = com.ghostsensei.drive.ui.rememberImeFallbackBottom()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Bookmarks (${bookmarks.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Note at ${formatTime(positionMs)}") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(onClick = {
                        val l = note.ifBlank { "Bookmark at ${formatTime(positionMs)}" }
                        note = ""
                        scope.launch {
                            bookmarks = if (isExternal) (bookmarks.filterNot { kotlin.math.abs(it.timeMs - positionMs) < 1_000L } +
                                com.ghostsensei.drive.core.VideoBookmark(positionMs, l)).sortedBy { it.timeMs }
                                else repo.addBookmark(currentItem.messageId, positionMs, l)
                        }
                    }) {
                        Text("Add")
                    }
                }
                LazyColumn(Modifier.heightIn(max = 260.dp)) { // v2.9.27: max, not fixed
                    items(bookmarks, key = { it.timeMs }) { bm ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                exoPlayer.seekTo(bm.timeMs)
                                positionMs = bm.timeMs
                                activeSheet = PlayerSheet.NONE
                            }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Bookmark, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Text(formatTime(bm.timeMs), fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(12.dp))
                            Text(bm.label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            IconButton(onClick = {
                                scope.launch { bookmarks = if (isExternal) bookmarks.filterNot { it.timeMs == bm.timeMs } else repo.removeBookmark(currentItem.messageId, bm.timeMs) }
                            }) {
                                Icon(Icons.Filled.Delete, "Delete")
                            }
                        }
                    }
                }
            }
        }

        PlayerSheet.INFO -> AlertDialog(
            onDismissRequest = { activeSheet = PlayerSheet.NONE },
            title = { Text("Media Information") },
            text = {
                val durSec = (durationMs / 1000L).coerceAtLeast(1L)
                val estBitrateKbps = ((currentItem.size * 8L) / 1000L / durSec)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Name: ${currentItem.name}")
                    Text("Size: ${formatBytes(currentItem.size)}")
                    Text("MIME: ${currentItem.mime}")
                    if (videoWidth > 0) Text("Resolution: ${videoWidth}×${videoHeight}")
                    videoFormat?.sampleMimeType?.let { Text("Video Codec: $it ${videoFormat?.codecs.orEmpty()}") }
                    if ((videoFormat?.frameRate ?: -1f) > 0f) Text("Frame Rate: ${"%.2f".format(videoFormat!!.frameRate)} fps")
                    audioFormat?.sampleMimeType?.let { Text("Audio Codec: $it (${audioFormat?.channelCount ?: 2} ch, ${audioFormat?.sampleRate ?: 48000} Hz)") }
                    Text("Duration: ${formatTime(durationMs)}")
                    Text("Bitrate: ~$estBitrateKbps kbps")
                }
            },
            confirmButton = { TextButton(onClick = { activeSheet = PlayerSheet.NONE }) { Text("OK") } }
        )

        PlayerSheet.TUTORIAL -> AlertDialog(
            onDismissRequest = { activeSheet = PlayerSheet.NONE },
            title = { Text(tr("Ghost Player gestures", "Ghost Player ke gestures", "Ghost Player जेस्चर")) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("• Right side, swipe up/down: volume (up to 200% boost 🔥)", "• Right side upar/neeche swipe: volume (200% tak boost 🔥)", "• दाईं ओर ऊपर/नीचे स्वाइप: वॉल्यूम (200% तक बूस्ट 🔥)"))
                    Text(tr("• Left side, swipe up/down: brightness", "• Left side upar/neeche swipe: brightness", "• बाईं ओर ऊपर/नीचे स्वाइप: ब्राइटनेस"))
                    Text(tr("• Swipe left/right: seek (shows the time, jumps when you lift)", "• Left/right swipe: aage-peeche (time dikhega, ungli hatate hi jump)", "• बाएँ/दाएँ स्वाइप: आगे-पीछे (समय दिखेगा, उंगली हटाते ही जंप)"))
                    Text(tr("• Double-tap left / right: −$seekStepSec s / +$seekStepSec s (tap more to add)", "• Left/right double-tap: −$seekStepSec s / +$seekStepSec s (aur tap = aur aage)", "• बाएँ/दाएँ डबल-टैप: −$seekStepSec s / +$seekStepSec s"))
                    Text(tr("• Double-tap middle: play / pause", "• Beech mein double-tap: play / pause", "• बीच में डबल-टैप: प्ले / पॉज़"))
                    Text(tr("• Long-press: 2× speed while held", "• Daba ke rakho: 2× speed", "• दबाकर रखें: 2× स्पीड"))
                    Text(tr("• Pinch: zoom & move the picture", "• Do ungli se pinch: zoom aur move", "• पिंच: ज़ूम और खिसकाएँ"))
                    Text(tr("• Lock: blocks touches; tap the screen, then the lock to unlock", "• Lock: touch band; screen tap karo phir lock dabao", "• लॉक: टच बंद; स्क्रीन टैप करें फिर लॉक दबाएँ"))
                    Text(tr("• A-B: tap for A, tap again for B, the part loops; third tap clears", "• A-B: ek baar A, dobara B, wo hissa loop; teesri baar band", "• A-B: पहली बार A, फिर B, वह हिस्सा लूप; तीसरी बार बंद"))
                    Text(tr("• Home while playing: small pop-up window (PiP)", "• Chalti video mein Home: chhoti window (PiP)", "• चलते वीडियो में होम: छोटी विंडो (PiP)"))
                }
            },
            confirmButton = { TextButton(onClick = { activeSheet = PlayerSheet.NONE }) { Text(tr("Got it", "Samajh gaya", "समझ गया")) } }
        )

        PlayerSheet.SPEED -> ModalBottomSheet(onDismissRequest = { activeSheet = PlayerSheet.NONE }) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("Speed: ", "Speed: ", "स्पीड: ") + "${"%.2f".format(normalSpeed)}x", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                val speeds = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f, 4.0f)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    speeds.forEach { s ->
                        FilterChip(
                            selected = normalSpeed == s,
                            onClick = {
                                // v2.9.16: every speed is free
                                normalSpeed = s; exoPlayer.playbackParameters = PlaybackParameters(s)
                            },
                            label = { Text("${s}x") },
                        )
                    }
                }
                Slider(
                    value = normalSpeed,
                    onValueChange = {
                        normalSpeed = (it * 20).roundToInt() / 20f
                        exoPlayer.playbackParameters = PlaybackParameters(normalSpeed)
                    },
                    valueRange = 0.25f..4.0f,
                )
                Spacer(Modifier.height(16.dp))
            }
        }

        PlayerSheet.SLEEP -> ModalBottomSheet(onDismissRequest = { activeSheet = PlayerSheet.NONE }) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("Sleep timer", "Sleep timer", "स्लीप टाइमर"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                var nowTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
                LaunchedEffect(sleepTimerEndMs) { while (sleepTimerEndMs > 0L) { nowTick = System.currentTimeMillis(); delay(1000) } }
                val timer = SleepTimer(sleepTimerEndMs, sleepAtTrackEnd)
                Text(
                    when {
                        sleepTimerEndMs > 0L -> tr("Stops in ", "Band hoga ", "बंद होगा ") + timer.label(nowTick)
                        sleepAtTrackEnd -> tr("Stops at the end of this video", "Is video ke end pe band hoga", "इस वीडियो के अंत में बंद होगा")
                        else -> tr("Off", "Band", "बंद")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    FilterChip(
                        selected = !timer.isOn,
                        onClick = {
                            sleepAtTrackEnd = false; sleepTimerEndMs = 0L
                            showHud(tr("Sleep timer off", "Sleep timer band", "स्लीप टाइमर बंद"))
                            activeSheet = PlayerSheet.NONE
                        },
                        label = { Text(tr("Off", "Band", "बंद")) },
                    )
                    SleepTimer.OPTIONS_MIN.forEach { mins ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                val t = SleepTimer.minutes(mins, System.currentTimeMillis())
                                sleepAtTrackEnd = false
                                sleepTimerEndMs = t.endAtMs
                                showHud(tr("Sleep timer: $mins min 😴", "Sleep timer: $mins min 😴", "स्लीप टाइमर: $mins मिनट 😴"))
                                activeSheet = PlayerSheet.NONE
                            },
                            label = { Text("$mins min") },
                        )
                    }
                    FilterChip(
                        selected = sleepAtTrackEnd,
                        onClick = {
                            sleepAtTrackEnd = true
                            sleepTimerEndMs = 0L
                            showHud(tr("Stops at the end of the video 😴", "Video ke end pe band 😴", "वीडियो के अंत में बंद 😴"))
                            activeSheet = PlayerSheet.NONE
                        },
                        label = { Text(tr("End of video", "Video khatam hone pe", "वीडियो के अंत में")) },
                    )
                }
                HorizontalDivider()
                Text(tr("Repeat", "Repeat", "दोहराएँ"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    FilterChip(selected = repeatMode == Player.REPEAT_MODE_OFF, onClick = { repeatMode = Player.REPEAT_MODE_OFF }, label = { Text(tr("Off", "Band", "बंद")) })
                    FilterChip(selected = repeatMode == Player.REPEAT_MODE_ONE, onClick = { repeatMode = Player.REPEAT_MODE_ONE }, label = { Text(tr("This video", "Yehi video", "यही वीडियो")) })
                    FilterChip(selected = repeatMode == Player.REPEAT_MODE_ALL, onClick = { repeatMode = Player.REPEAT_MODE_ALL }, label = { Text(tr("Whole queue", "Poori queue", "पूरी कतार")) })
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
        }

    }
}

fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

/**
 * v2.6: saves the frame on screen to the phone gallery (Pictures/GhostDrive) and returns the message to show.
 * Reads the picture straight off the TextureView at the video's own size (capped at 1920 px) — it never
 * downloads the video (v2.5 fell back to downloading the whole file).
 */
private suspend fun captureScreenshotToGallery(
    context: Context,
    textureView: TextureView?,
    item: ItemEntity,
    positionMs: Long,
    videoW: Int,
    videoH: Int,
): String {
    val failed = tr("Screenshot failed — let the video start first", "Screenshot nahi hua — video chalne do, phir try karo", "स्क्रीनशॉट नहीं हुआ — वीडियो चलने दें, फिर कोशिश करें")
    val bitmap: Bitmap = withContext(Dispatchers.Main) {
        runCatching {
            val tv = textureView ?: return@runCatching null
            if (!tv.isAvailable) return@runCatching null
            val (w, h) = PlayerMath.shotSize(videoW, videoH, tv.width, tv.height)
            if (w <= 0 || h <= 0) null else tv.getBitmap(w, h)
        }.getOrNull()
    } ?: return failed
    return withContext(Dispatchers.IO) {
        val name = "Ghost_${item.name.substringBeforeLast('.').take(60)}_${formatTime(positionMs).replace(':', '-')}.jpg"
        val ok = runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
                val written = context.contentResolver.openOutputStream(uri)?.use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out) } ?: false
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
                if (!written) context.contentResolver.delete(uri, null, null)
                written
            } else {
                // Android 8–9: the public Pictures folder needs the storage permission; without it, the app's own Pictures folder
                val granted = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                @Suppress("DEPRECATION")
                val base = if (granted) Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                else context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
                val dir = File(base ?: context.filesDir, com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER).apply { mkdirs() }
                val out = File(dir, name)
                out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                if (granted) runCatching {
                    android.media.MediaScannerConnection.scanFile(context, arrayOf(out.absolutePath), arrayOf("image/jpeg"), null)
                }
                true
            }
        }.getOrDefault(false)
        runCatching { bitmap.recycle() }
        if (ok) tr("Screenshot saved to Gallery › Pictures/${com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER} 📸", "Screenshot Gallery mein save › Pictures/${com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER} 📸", "स्क्रीनशॉट गैलरी में सेव › Pictures/${com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER} 📸")
        else failed
    }
}

@OptIn(UnstableApi::class)
private suspend fun trimAndSaveVideo(
    context: Context,
    item: ItemEntity,
    startMs: Long,
    endMs: Long,
): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        val src = Graph.repo.downloadLocal(item, priority = 32) { _, _ -> }
        val outFile = File(context.cacheDir, "cut_${System.currentTimeMillis()}_${item.name}")
        val done = kotlinx.coroutines.CompletableDeferred<Boolean>()
        withContext(Dispatchers.Main) {
            val clipped = MediaItem.Builder()
                .setUri(Uri.fromFile(src))
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(startMs)
                        .setEndPositionMs(endMs)
                        .build()
                )
                .build()
            val transformer = Transformer.Builder(context)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        done.complete(true)
                    }

                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        done.complete(false)
                    }
                })
                .build()
            transformer.start(clipped, outFile.absolutePath)
        }
        if (!done.await() || !outFile.exists()) return@withContext false
        val clipName = "Cut_${item.name}"
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, clipName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + com.ghostsensei.drive.BuildConfig.EXPORT_FOLDER)
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                context.contentResolver.openOutputStream(uri)?.use { out -> outFile.inputStream().use { it.copyTo(out) } }
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
                Graph.repo.enqueueUploads(listOf(uri), item.folderId, persist = false)
            }
        }
        outFile.delete()
        true
    }.getOrDefault(false)
}

/** The hosting Activity, also through ContextWrappers (the localized theme context wraps it). */
fun android.content.Context.findActivity(): Activity? {
    var c: android.content.Context? = this
    while (c is android.content.ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

private fun isAudioOnlyItem(i: ItemEntity): Boolean = i.kind == "AUDIO" || i.mime.startsWith("audio/")

/** 0 English, 1 Hinglish, 2 Hindi (the app's tr() language). */
private fun playerLang(): Int = when (com.ghostsensei.drive.Graph.prefs.lang.value) {
    com.ghostsensei.drive.data.AppLang.ENGLISH -> 0; com.ghostsensei.drive.data.AppLang.HINDI -> 2; else -> 1
}


