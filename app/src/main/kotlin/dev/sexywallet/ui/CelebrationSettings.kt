package dev.sexywallet.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun celebrationSummary(c: Celebration): String {
    val anim = when (c.anim) {
        "none" -> "No animation"
        "custom" -> c.animName.ifBlank { "Your animation" }
        else -> CelebrationAnims.firstOrNull { it.key == c.anim }?.label ?: "Confetti"
    }
    val sound = when (c.sound) {
        "none" -> "silent"
        "custom" -> c.soundName.ifBlank { "your sound" }
        else -> (CelebrationSounds.firstOrNull { it.key == c.sound }?.label ?: "Chime").lowercase()
    }
    return "$anim, $sound"
}

/** Settings → Payment celebration: pick the animation, its colours, the sound and the buzz, with a live preview. */
@Composable
fun CelebrationPage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var c by remember { mutableStateOf(CelebrationStore.load(ctx)) }
    var play by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var full by remember { mutableStateOf(false) }
    fun set(n: Celebration, replay: Boolean = true) {
        c = n; CelebrationStore.save(ctx, n)
        if (replay) play++
    }

    val pickAnim = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val err = withContext(Dispatchers.IO) { CelebrationStore.importAnim(ctx, uri) }
            val name = withContext(Dispatchers.IO) { CelebrationStore.displayName(ctx, uri) }
            busy = false
            if (err != null) note = err
            else { note = null; set(c.copy(anim = "custom", animName = name, palette = "party")) }
        }
    }
    val pickSound = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { CelebrationStore.importSound(ctx, uri) }
            val name = withContext(Dispatchers.IO) { CelebrationStore.displayName(ctx, uri) }
            busy = false
            r.onSuccess { ms -> note = null; set(c.copy(sound = "custom", soundName = name, soundMs = ms)) }
                .onFailure { note = it.message ?: "Couldn't use that file" }
        }
    }
    val hasOwnAnim = remember(c.animName) { CelebrationStore.animFile(ctx).exists() }
    val hasOwnSound = remember(c.soundName) { CelebrationStore.soundFile(ctx).exists() }

    FullPage("Payment celebration", onBack, subtitle = "What happens when money goes through. Tap the preview to play it again.") {
        // a little phone, so the animation shows at the same proportions as on the payment screen
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            BoxWithConstraints(Modifier.width(190.dp).aspectRatio(.5f).clip(RoundedCornerShape(26.dp))
                .drawBehind { drawCelebrationBackdrop(c, .30f) }
                .border(1.dp, StrokeHi, RoundedCornerShape(26.dp)).clickable { play++ }) {
                Box(Modifier.offset(x = maxWidth / 2 - 40.dp, y = maxHeight * .30f - 40.dp)) {
                    key(play) { Burst(true, c.tickColour(), 80.dp) }
                }
                Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("₹149", color = TextHi, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    Text("Paid", color = TextMid, fontSize = 12.sp)
                }
                key(play) { if (play > 0) PaidCelebration(Modifier.fillMaxSize(), config = c, contentScale = ContentScale.Fit) }
                if (play == 0) Box(Modifier.align(Alignment.Center).size(52.dp).clip(CircleShape).background(Color.Black.copy(.45f)),
                    contentAlignment = Alignment.Center) { Icon(Icons.Rounded.PlayArrow, "Play", tint = Color.White, modifier = Modifier.size(30.dp)) }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("See it on the real payment screen", color = Brass, fontSize = 14.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(10.dp)).clickable { full = true }
                .padding(horizontal = 12.dp, vertical = 8.dp))
        note?.let { Text(it, color = Negative, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp)) }
        if (busy) Text("Reading the file…", color = TextMid, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp))

        Heading("Animation")
        Chips {
            CelebrationAnims.forEach { a -> Chip(a.label, c.anim == a.key) { set(c.copy(anim = a.key)) } }
            if (hasOwnAnim) Chip(c.animName.ifBlank { "Yours" }, c.anim == "custom") { set(c.copy(anim = "custom")) }
            Chip(if (hasOwnAnim) "Change file" else "Your own", false, icon = true) {
                pickAnim.launch(arrayOf("application/json", "application/zip", "application/octet-stream", "*/*"))
            }
            Chip("None", c.anim == "none") { set(c.copy(anim = "none")) }
        }
        Hint("Your own takes any Lottie animation, a .json or .lottie file, like the free ones on LottieFiles.")

        if (c.anim != "none") {
            Heading("Colours")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CelebrationPalettes.forEach { (k, label) ->
                    val sel = c.palette == k
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clip(RoundedCornerShape(12.dp))
                        .clickable { set(c.copy(palette = k)) }.padding(4.dp)) {
                        Swatch(paletteColours(k, c.hue), sel)
                        Spacer(Modifier.height(6.dp))
                        Text(if (k == "party" && c.anim == "custom") "Original" else label,
                            color = if (sel) TextHi else TextMid, fontSize = 12.sp)
                    }
                }
            }
            if (c.palette == "custom") HueSlider(c.hue, { c = c.copy(hue = it) }) { set(c) }
        }

        Heading("Background")
        Swatches(CelebrationBackgrounds, c.bg, { listOf(c.copy(bg = it).background()) }) { set(c.copy(bg = it)) }
        if (c.bg == "custom") HueSlider(c.bgHue, { c = c.copy(bgHue = it) }) { set(c) }

        Heading("Glow")
        Level("Strength", c.glow, 0f..1f, { c = c.copy(glow = it) }) { set(c) }
        Level("Size", c.glowSize, .3f..2.5f, { c = c.copy(glowSize = it) }) { set(c) }
        Level("Softness", c.glowSoft, 0f..1f, { c = c.copy(glowSoft = it) }) { set(c) }

        Heading("Check mark")
        Swatches(CelebrationTicks, c.tick, { listOf(c.tickColour(it)) }, labelOf = { k, l -> if (k == "palette") "Match colours" else l }) {
            set(c.copy(tick = it))
        }
        if (c.tick == "custom") HueSlider(c.tickHue, { c = c.copy(tickHue = it) }) { set(c) }

        Heading("Sound")
        Chips {
            CelebrationSounds.forEach { s -> Chip(s.label, c.sound == s.key) { set(c.copy(sound = s.key)) } }
            if (hasOwnSound) Chip(c.soundName.ifBlank { "Yours" }, c.sound == "custom") { set(c.copy(sound = "custom")) }
            Chip(if (hasOwnSound) "Change file" else "Your own", false, icon = true) { pickSound.launch(arrayOf("audio/*")) }
            Chip("None", c.sound == "none") { set(c.copy(sound = "none")) }
        }
        Hint(if (c.sound == "custom" && c.soundMs > 5000) "Plays the first 5 seconds of your clip, fading out at the end."
            else "Your own takes any audio file. Up to 5 seconds plays; anything longer fades out at 5.")
        if (c.sound != "none") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Text("Volume", color = TextMid, fontSize = 14.sp, modifier = Modifier.width(72.dp).padding(start = 4.dp))
                Slider(c.volume, { c = c.copy(volume = it) }, onValueChangeFinished = { set(c.copy(), replay = false); celebrationSound(ctx, c) },
                    modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(thumbColor = Brass, activeTrackColor = Brass, inactiveTrackColor = Surface2))
            }
            Toggle("Play on silent", "Also when the phone is on silent or vibrate", c.onSilent) { set(c.copy(onSilent = it), replay = false) }
        }
        Toggle("Vibrate", "A short double buzz", c.vibrate) { set(c.copy(vibrate = it), replay = false) }
        Spacer(Modifier.height(20.dp))
        Text("Reset to default", color = TextMid, fontSize = 14.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(10.dp))
                .clickable { set(Celebration(animName = c.animName, soundName = c.soundName, soundMs = c.soundMs)) }
                .padding(horizontal = 12.dp, vertical = 8.dp))
    }
    if (full) dev.sexywallet.Extras.PayPreview { full = false }
}

@Composable
private fun Swatches(options: List<Pair<String, String>>, selected: String, colours: (String) -> List<Color>,
                     labelOf: (String, String) -> String = { _, l -> l }, onPick: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        options.forEach { (k, label) ->
            val sel = selected == k
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clip(RoundedCornerShape(12.dp))
                .clickable { onPick(k) }.padding(4.dp)) {
                Swatch(colours(k), sel)
                Spacer(Modifier.height(6.dp))
                Text(labelOf(k, label), color = if (sel) TextHi else TextMid, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun HueSlider(hue: Float, onChange: (Float) -> Unit, onDone: () -> Unit) {
    Spacer(Modifier.height(10.dp))
    Box(Modifier.fillMaxWidth().height(10.dp).padding(horizontal = 10.dp).clip(CircleShape)
        .background(Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f % 360, .75f, 1f) })))
    Slider(hue, onChange, valueRange = 0f..359f, onValueChangeFinished = onDone,
        colors = SliderDefaults.colors(thumbColor = Color.hsv(hue, .75f, 1f), activeTrackColor = Color.Transparent,
            inactiveTrackColor = Color.Transparent))
}

@Composable
private fun Level(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit, onDone: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = TextMid, fontSize = 14.sp, modifier = Modifier.width(84.dp).padding(start = 4.dp))
        Slider(value, onChange, valueRange = range, onValueChangeFinished = onDone, modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = Brass, activeTrackColor = Brass, inactiveTrackColor = Surface2))
    }
}

@Composable
private fun Heading(text: String) =
    Text(text, color = TextLo, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 28.dp, bottom = 10.dp))

@Composable
private fun Hint(text: String) =
    Text(text, color = TextLo, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp, end = 8.dp))

@Composable
private fun Chips(content: @Composable () -> Unit) =
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }

@Composable
private fun Chip(label: String, selected: Boolean, icon: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(18.dp)).background(if (selected) Brass else Surface2)
        .border(1.dp, if (selected) Brass else Stroke, RoundedCornerShape(18.dp))
        .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon) { Icon(Icons.Rounded.Add, null, tint = TextMid, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)) }
        Text(label, color = if (selected) OnBrass else TextMid, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun Swatch(colours: List<Color>, selected: Boolean) {
    Box(Modifier.size(46.dp).clip(CircleShape).border(2.dp, if (selected) Brass else Color.Transparent, CircleShape).padding(4.dp)) {
        Canvas(Modifier.fillMaxSize().clip(CircleShape)) {
            val sweep = 360f / colours.size
            colours.forEachIndexed { i, col -> drawArc(col, -90f + i * sweep, sweep, true, Offset.Zero, Size(size.width, size.height)) }
        }
    }
}

@Composable
private fun Toggle(title: String, sub: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(12.dp)).clickable { onToggle(!checked) }
        .padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = TextHi, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(sub, color = TextMid, fontSize = 13.sp)
        }
        Switch(checked, onToggle, colors = SwitchDefaults.colors(checkedThumbColor = OnBrass, checkedTrackColor = Brass,
            uncheckedThumbColor = TextLo, uncheckedTrackColor = Surface2, uncheckedBorderColor = StrokeHi))
    }
}
