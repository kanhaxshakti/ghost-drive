package com.ghostsensei.drive.ai.voice

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.R

/** Maps a preset code to its original 3D-cartoon character avatar resource. Avatars are original
 *  designs with assigned personas (perceived age/personality are design choices, not voice facts). */
internal fun voiceAvatarRes(code: String): Int? = when (code) {
    "F1" -> R.drawable.voice_asha; "F2" -> R.drawable.voice_tara; "F3" -> R.drawable.voice_mira
    "F4" -> R.drawable.voice_diya; "F5" -> R.drawable.voice_noor
    // Male mapping follows measured pitch (median F0 of the app's own EN+HI preview samples,
    // autocorrelation tracker): M2 147Hz brightest/youngest-sounding, M1 133, M4 116, M3 96, M5 88
    // deepest/oldest-sounding. Younger-sounding presets get younger-looking characters.
    "M1" -> R.drawable.voice_arjun; "M2" -> R.drawable.voice_dev; "M3" -> R.drawable.voice_neel
    "M4" -> R.drawable.voice_kabir; "M5" -> R.drawable.voice_veer
    else -> null
}

/** Design-review candidates for the Reading voices dialog. The user picks one before it ships;
 *  production keeps the default until then. Every style must keep: readable full-row selection
 *  (never the tiny radio alone), the radio as the semantics anchor for existing tests, phone
 *  legibility, and the same tags/behavior. Presentation only: no voice, pack or status logic. */
enum class VoiceDialogStyle(val label: String, val grid: Boolean = false) {
    TonalBorder("A · tonal card + accent border"),
    SolidFill("B · solid tonal fill"),
    AvatarRing("C · character avatar, slim glass row"),
    MinimalLines("D · minimal hairline list"),
    Tiles("E · two-column tiles", grid = true),
    PillList("F · pill rows"),
    AccentBar("G · left accent bar"),
    Elevated("H · elevated cards"),
    Compact("I · compact density"),
    Contrast("J · high-contrast outline"),
}

@Composable
private fun voiceAvatar(name: String, selected: Boolean, avatarRes: Int? = null) {
    val cs = MaterialTheme.colorScheme
    Surface(shape = CircleShape,
        color = if (selected) cs.primaryContainer else cs.surfaceVariant,
        modifier = Modifier.size(30.dp).then(
            if (selected) Modifier.border(2.dp, cs.primary, CircleShape) else Modifier)) {
        if (avatarRes != null) {
            Image(painterResource(avatarRes), contentDescription = null,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Box(contentAlignment = Alignment.Center) {
                Text(name.take(1), style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun voiceRadio(selected: Boolean, radioTag: String, onSelect: () -> Unit, size: Int = 48) {
    RadioButton(selected = selected, onClick = onSelect,
        modifier = Modifier.testTag(radioTag).then(if (size != 48) Modifier.size(size.dp) else Modifier))
}

/** One voice row rendered in the chosen candidate style. Same contract in every style:
 *  whole row selectable (Role.Radio), radio keeps its testTag, selected state is obvious. */
@Composable
internal fun voiceDialogRow(
    style: VoiceDialogStyle,
    selected: Boolean,
    rowTag: String,
    radioTag: String,
    title: String,
    subtitle: String,
    onSelect: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
    avatarRes: Int? = null,
) {
    val cs = MaterialTheme.colorScheme
    val pick = Modifier.testTag(rowTag).selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)

    @Composable
    fun titles() = Column(Modifier.padding(vertical = 8.dp)) {
        Text(title, style = if (style == VoiceDialogStyle.Compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (style == VoiceDialogStyle.MinimalLines && selected) cs.primary else cs.onSurface)
        Text(subtitle, style = MaterialTheme.typography.bodySmall,
            color = when {
                selected && style == VoiceDialogStyle.TonalBorder -> cs.onSecondaryContainer
                style == VoiceDialogStyle.Compact -> cs.onSurfaceVariant
                else -> cs.onSurfaceVariant
            })
    }

    when (style) {
        VoiceDialogStyle.TonalBorder -> {
            val shape = RoundedCornerShape(16.dp)
            Surface(modifier = Modifier.fillMaxWidth().then(pick).then(
                    if (selected) Modifier.border(1.dp, cs.primary, shape) else Modifier),
                shape = shape,
                color = if (selected) cs.secondaryContainer else cs.surfaceVariant.copy(alpha = 0.35f),
                tonalElevation = if (selected) 2.dp else 0.dp) {
                Row(Modifier.padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    voiceRadio(selected, radioTag, onSelect)
                    Box(Modifier.weight(1f)) { titles() }
                    trailing?.invoke()
                }
            }
        }
        VoiceDialogStyle.SolidFill -> {
            Surface(modifier = Modifier.fillMaxWidth().then(pick), shape = RoundedCornerShape(16.dp),
                color = if (selected) cs.primaryContainer else cs.surface,
                tonalElevation = if (selected) 1.dp else 0.dp) {
                Row(Modifier.padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    voiceRadio(selected, radioTag, onSelect)
                    Box(Modifier.weight(1f)) { titles() }
                    trailing?.invoke()
                }
            }
        }
        VoiceDialogStyle.AvatarRing -> {
            // User-chosen hybrid (19:39/19:40): C's avatar-leading layout in A's slim translucent
            // treatment, not C's original oversized boxes. Gender-only subtitle keeps one line.
            val shape = RoundedCornerShape(14.dp)
            // Unselected rows stay glass-like: low-alpha fill + hairline outline, so they read
            // translucent over the dialog surface instead of solid boxes (user's 19:40 ask).
            Surface(modifier = Modifier.fillMaxWidth().then(pick).then(
                    if (selected) Modifier.border(1.dp, cs.primary, shape)
                    else Modifier.border(1.dp, cs.outlineVariant.copy(alpha = 0.5f), shape)),
                shape = shape,
                color = if (selected) cs.secondaryContainer else cs.surfaceVariant.copy(alpha = 0.18f),
                tonalElevation = if (selected) 2.dp else 0.dp) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    voiceAvatar(title.substringBefore(' '), selected, avatarRes)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                        Text(title, style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) cs.onSecondaryContainer else cs.onSurface)
                        Text(subtitle.substringBefore(" ·"), style = MaterialTheme.typography.bodySmall,
                            color = if (selected) cs.onSecondaryContainer else cs.onSurfaceVariant)
                    }
                    trailing?.invoke()
                    voiceRadio(selected, radioTag, onSelect, size = 36)
                }
            }
        }
        VoiceDialogStyle.MinimalLines -> {
            Column(Modifier.fillMaxWidth().then(pick)) {
                Row(Modifier.padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    voiceRadio(selected, radioTag, onSelect)
                    Box(Modifier.weight(1f)) { titles() }
                    trailing?.invoke()
                }
                HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.5f))
            }
        }
        VoiceDialogStyle.Tiles -> {
            val shape = RoundedCornerShape(18.dp)
            Surface(modifier = Modifier.fillMaxWidth().then(pick).then(
                    if (selected) Modifier.border(1.5.dp, cs.primary, shape) else Modifier),
                shape = shape,
                color = if (selected) cs.secondaryContainer else cs.surfaceVariant.copy(alpha = 0.3f),
                tonalElevation = if (selected) 3.dp else 0.dp) {
                Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    voiceAvatar(title.substringBefore(' '), selected, avatarRes)
                    Spacer(Modifier.height(6.dp))
                    Text(title, style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        voiceRadio(selected, radioTag, onSelect, size = 32)
                        trailing?.invoke()
                    }
                }
            }
        }
        VoiceDialogStyle.PillList -> {
            Surface(modifier = Modifier.fillMaxWidth().then(pick), shape = RoundedCornerShape(50),
                color = if (selected) cs.tertiaryContainer else cs.surfaceVariant.copy(alpha = 0.3f)) {
                Row(Modifier.padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    voiceRadio(selected, radioTag, onSelect)
                    Box(Modifier.weight(1f)) { titles() }
                    trailing?.invoke()
                }
            }
        }
        VoiceDialogStyle.AccentBar -> {
            Surface(modifier = Modifier.fillMaxWidth().then(pick), shape = RoundedCornerShape(14.dp),
                color = cs.surfaceVariant.copy(alpha = if (selected) 0.5f else 0.25f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(color = if (selected) cs.primary else cs.surface.copy(alpha = 0f),
                        shape = RoundedCornerShape(3.dp),
                        modifier = Modifier.padding(start = 10.dp).size(width = 3.dp, height = 30.dp)) {}
                    voiceRadio(selected, radioTag, onSelect)
                    Box(Modifier.weight(1f)) { titles() }
                    trailing?.invoke()
                    Spacer(Modifier.width(6.dp))
                }
            }
        }
        VoiceDialogStyle.Elevated -> {
            val shape = RoundedCornerShape(18.dp)
            Surface(modifier = Modifier.fillMaxWidth().then(pick).then(
                    if (selected) Modifier.border(1.dp, cs.primary, shape) else Modifier),
                shape = shape,
                color = if (selected) cs.secondaryContainer else cs.surface,
                tonalElevation = if (selected) 8.dp else 4.dp,
                shadowElevation = if (selected) 6.dp else 2.dp) {
                Row(Modifier.padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    voiceRadio(selected, radioTag, onSelect)
                    Box(Modifier.weight(1f)) { titles() }
                    trailing?.invoke()
                }
            }
        }
        VoiceDialogStyle.Compact -> {
            Surface(modifier = Modifier.fillMaxWidth().then(pick), shape = RoundedCornerShape(12.dp),
                color = if (selected) cs.surfaceVariant.copy(alpha = 0.6f) else cs.surface) {
                Row(Modifier.padding(end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    voiceRadio(selected, radioTag, onSelect)
                    Box(Modifier.weight(1f)) { titles() }
                    trailing?.invoke()
                }
            }
        }
        VoiceDialogStyle.Contrast -> {
            val shape = RoundedCornerShape(14.dp)
            Surface(modifier = Modifier.fillMaxWidth().then(pick).then(
                    if (selected) Modifier.border(1.5.dp, cs.primary, shape)
                    else Modifier.border(1.dp, cs.outlineVariant.copy(alpha = 0.6f), shape)),
                shape = shape,
                color = cs.surface) {
                Row(Modifier.padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    voiceRadio(selected, radioTag, onSelect)
                    Box(Modifier.weight(1f)) { titles() }
                    trailing?.invoke()
                }
            }
        }
    }
}
