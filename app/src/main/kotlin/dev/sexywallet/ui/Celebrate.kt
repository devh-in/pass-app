package dev.sexywallet.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.OpenableColumns
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieProperty
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import com.airbnb.lottie.compose.rememberLottieDynamicProperties
import com.airbnb.lottie.compose.rememberLottieDynamicProperty
import dev.sexywallet.R
import dev.sexywallet.services.DebugLog
import java.io.File
import java.util.zip.ZipInputStream
import kotlin.math.abs

/** How a successful payment celebrates. Everything is the user's to change in Settings → Payment celebration. */
data class Celebration(
    /** One of [CelebrationAnims] keys, "custom" (the user's Lottie) or "none". */
    val anim: String = "confetti",
    /** One of [CelebrationPalettes] keys; "party" leaves the animation's own colours. */
    val palette: String = "party",
    /** The hue (0..360) behind the "custom" palette. */
    val hue: Float = 150f,
    /** One of [CelebrationSounds] keys, "custom" (the user's clip) or "none". */
    val sound: String = "chime",
    val volume: Float = .8f,
    /** Play the sound even when the phone is on silent or vibrate. */
    val onSilent: Boolean = false,
    val vibrate: Boolean = true,
    /** One of [CelebrationBackgrounds] keys; "custom" takes [bgHue]. */
    val bg: String = "default",
    val bgHue: Float = 220f,
    /** The glow behind the tick: how strong (0..1), how far it reaches (x screen width) and how soft its edge is (0..1). */
    val glow: Float = .22f,
    val glowSize: Float = 1f,
    val glowSoft: Float = .5f,
    /** One of [CelebrationTicks] keys; "custom" takes [tickHue], "palette" follows the animation's first colour. */
    val tick: String = "green",
    val tickHue: Float = 150f,
    val animName: String = "",
    val soundName: String = "",
    val soundMs: Long = 0,
)

class CelebrationChoice(val key: String, val label: String, val res: Int)

val CelebrationAnims = listOf(
    CelebrationChoice("confetti", "Confetti", R.raw.paid_confetti),
    CelebrationChoice("fireworks", "Fireworks", R.raw.paid_fireworks),
    CelebrationChoice("rain", "Confetti rain", R.raw.paid_rain),
    CelebrationChoice("stars", "Stars", R.raw.paid_stars),
)

val CelebrationSounds = listOf(
    CelebrationChoice("chime", "Chime", R.raw.paid_chime),
    CelebrationChoice("coins", "Coins", R.raw.paid_coins),
    CelebrationChoice("pop", "Pop", R.raw.paid_pop),
    CelebrationChoice("tada", "Ta-da", R.raw.paid_tada),
)

/** Palettes are ordered colour slots; slot i of a built-in animation takes colour i % size. */
val CelebrationPalettes: List<Pair<String, String>> = listOf(
    "party" to "Party", "gold" to "Gold", "kotak" to "Kotak", "neon" to "Neon",
    "pastel" to "Pastel", "ocean" to "Ocean", "mono" to "Mono", "custom" to "Your colour",
)

private val PartyColours = listOf(0xFFDBB061, 0xFFF03D42, 0xFF4CC28A, 0xFFFFFFFF, 0xFF4DA1FF, 0xFFFFD973, 0xFFB88CFF)

fun paletteColours(key: String, hue: Float = 150f): List<Color> = when (key) {
    "gold" -> listOf(0xFFE8B04B, 0xFFFFD970, 0xFFC98E2B, 0xFFFFF3C4, 0xFFB8860B)
    "kotak" -> listOf(0xFFED1A4D, 0xFF003874, 0xFFFFFFFF, 0xFFFF6F8E, 0xFF2F6BC4)
    "neon" -> listOf(0xFF39FF14, 0xFFFF2BD6, 0xFF00F0FF, 0xFFFFF200, 0xFF9D4BFF)
    "pastel" -> listOf(0xFFFFB3C7, 0xFFB5E8D5, 0xFFC8B6FF, 0xFFFFE5A5, 0xFFA7D8FF)
    "ocean" -> listOf(0xFF0EA5E9, 0xFF22D3EE, 0xFF67E8F9, 0xFFFFFFFF, 0xFF2563EB)
    "mono" -> listOf(0xFFFFFFFF, 0xFFBDBDBD, 0xFF8E8E93, 0xFFE5E5EA)
    "custom" -> return listOf(
        Color.hsv(hue, .75f, 1f), Color.hsv(hue, .40f, 1f), Color.hsv((hue + 28) % 360, .70f, .95f),
        Color.hsv((hue + 332) % 360, .70f, .95f), Color.White,
    )
    else -> PartyColours
}.map { Color(it) }

val CelebrationBackgrounds: List<Pair<String, String>> = listOf(
    "default" to "Default", "black" to "Black", "midnight" to "Midnight", "forest" to "Forest",
    "wine" to "Wine", "plum" to "Plum", "mocha" to "Mocha", "custom" to "Your colour",
)

val CelebrationTicks: List<Pair<String, String>> = listOf(
    "green" to "Green", "brass" to "Brass", "blue" to "Blue", "red" to "Kotak red", "violet" to "Violet",
    "white" to "White", "palette" to "Match", "custom" to "Your colour",
)

fun Celebration.background(): Color = when (bg) {
    "black" -> Color.Black
    "midnight" -> Color(0xFF0B1226)
    "forest" -> Color(0xFF0B1A12)
    "wine" -> Color(0xFF1E0A10)
    "plum" -> Color(0xFF170D22)
    "mocha" -> Color(0xFF1B140F)
    "custom" -> Color.hsv(bgHue, .55f, .17f)
    else -> Color(0xFF0F0F10)
}

fun Celebration.tickColour(): Color = tickColour(tick)

fun Celebration.tickColour(key: String): Color = when (key) {
    "brass" -> Color(0xFFD4A55A)
    "blue" -> Color(0xFF4DA1FF)
    "red" -> Color(0xFFED1A4D)
    "violet" -> Color(0xFF9D7BFF)
    "white" -> Color(0xFFF4F4F5)
    "palette" -> paletteColours(palette, hue).first()
    "custom" -> Color.hsv(tickHue, .70f, .88f)
    else -> Color(0xFF4CC38A)
}

/** The success backdrop: the chosen colour, then a radial glow in the tick's colour centred on the tick. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCelebrationBackdrop(c: Celebration, centreY: Float = .28f) {
    drawRect(c.background())
    val tone = c.tickColour()
    val a = c.glow.coerceIn(0f, 1f)
    if (a <= 0f) return
    // softness moves where the glow starts fading: hard keeps it full almost to the edge, soft fades from the centre
    val hold = (1f - c.glowSoft.coerceIn(0f, 1f)) * .85f
    drawRect(androidx.compose.ui.graphics.Brush.radialGradient(
        0f to tone.copy(a), hold to tone.copy(a * (if (hold > 0f) .9f else 1f)), 1f to Color.Transparent,
        center = androidx.compose.ui.geometry.Offset(size.width / 2, size.height * centreY),
        radius = (size.width * c.glowSize.coerceIn(.3f, 2.5f)).coerceAtLeast(1f),
    ))
}

/** Settings for the celebration, plus the user's own animation and sound, kept in the app's private storage. */
object CelebrationStore {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("celebrate", Context.MODE_PRIVATE)
    private fun dir(ctx: Context) = File(ctx.filesDir, "celebrate").apply { mkdirs() }
    fun animFile(ctx: Context) = File(dir(ctx), "anim.json")
    fun soundFile(ctx: Context) = File(dir(ctx), "sound")

    fun load(ctx: Context): Celebration = sp(ctx).run {
        Celebration(
            anim = getString("anim", null) ?: "confetti",
            palette = getString("palette", null) ?: "party",
            hue = getFloat("hue", 150f),
            sound = getString("sound", null) ?: "chime",
            volume = getFloat("volume", .8f),
            onSilent = getBoolean("onSilent", false),
            vibrate = getBoolean("vibrate", true),
            bg = getString("bg", null) ?: "default",
            bgHue = getFloat("bgHue", 220f),
            glow = getFloat("glow", .22f),
            glowSize = getFloat("glowSize", 1f),
            glowSoft = getFloat("glowSoft", .5f),
            tick = getString("tick", null) ?: "green",
            tickHue = getFloat("tickHue", 150f),
            animName = getString("animName", null).orEmpty(),
            soundName = getString("soundName", null).orEmpty(),
            soundMs = getLong("soundMs", 0),
        )
    }

    fun save(ctx: Context, c: Celebration) {
        sp(ctx).edit().putString("anim", c.anim).putString("palette", c.palette).putFloat("hue", c.hue)
            .putString("sound", c.sound).putFloat("volume", c.volume).putBoolean("onSilent", c.onSilent)
            .putBoolean("vibrate", c.vibrate)
            .putString("bg", c.bg).putFloat("bgHue", c.bgHue).putFloat("glow", c.glow).putFloat("glowSize", c.glowSize)
            .putFloat("glowSoft", c.glowSoft).putString("tick", c.tick).putFloat("tickHue", c.tickHue)
            .putString("animName", c.animName).putString("soundName", c.soundName)
            .putLong("soundMs", c.soundMs).apply()
    }

    /** Takes a Lottie .json or a .lottie / .zip bundle. Returns null when it's saved, or what went wrong. Call off the main thread. */
    fun importAnim(ctx: Context, uri: Uri): String? = runCatching {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes(MAX_ANIM) } ?: return "Couldn't open that file"
        val json = if (bytes.size > 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) jsonFromZip(bytes)
            else bytes.decodeToString()
        if (json == null) return "No animation inside that file"
        val comp = LottieCompositionFactory.fromJsonStringSync(json, null)
        if (comp.value == null) return "That isn't a Lottie animation"
        animFile(ctx).writeText(json)
        null
    }.getOrElse { DebugLog.line("celebrate anim import: ${it.message}"); it.message ?: "Couldn't read that file" }

    /** Copies an audio clip in. Returns its length in ms, or an error. Clips over five seconds play their first five. */
    fun importSound(ctx: Context, uri: Uri): Result<Long> = runCatching {
        val out = soundFile(ctx)
        ctx.contentResolver.openInputStream(uri)?.use { i ->
            val bytes = i.readBytes(MAX_SOUND)
            out.writeBytes(bytes)
        } ?: error("Couldn't open that file")
        val ms = MediaMetadataRetriever().run {
            try { setDataSource(out.path); extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() }
            catch (t: Throwable) { null } finally { release() }
        }
        if (ms == null || ms <= 0) { out.delete(); error("That doesn't look like audio") }
        ms
    }.onFailure { DebugLog.line("celebrate sound import: ${it.message}") }

    fun displayName(ctx: Context, uri: Uri): String = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()?.substringBeforeLast('.') ?: "Your file"

    private fun jsonFromZip(bytes: ByteArray): String? {
        ZipInputStream(bytes.inputStream()).use { z ->
            var fallback: String? = null
            while (true) {
                val e = z.nextEntry ?: break
                val n = e.name.lowercase()
                if (e.isDirectory || !n.endsWith(".json") || n.endsWith("manifest.json")) continue
                val text = z.readBytes().decodeToString()
                if (n.startsWith("animations/")) return text
                if (fallback == null) fallback = text
            }
            return fallback
        }
    }

    private fun java.io.InputStream.readBytes(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > limit) error("That file is too big")
        }
        return out.toByteArray()
    }

    private const val MAX_ANIM = 8 shl 20
    private const val MAX_SOUND = 12 shl 20
}

/** The saved celebration, read once per screen. */
@Composable
fun rememberCelebration(): Celebration {
    val ctx = LocalContext.current
    return remember { CelebrationStore.load(ctx) }
}

/**
 * The money-went-through moment: the chosen animation bursting from the tick (played once), the chosen sound and a
 * short buzz. Pass [config] to preview a choice that isn't saved; otherwise the saved one plays.
 */
@Composable
fun PaidCelebration(modifier: Modifier = Modifier, config: Celebration? = null, contentScale: ContentScale = ContentScale.Crop) {
    val ctx = LocalContext.current
    val c = config ?: remember { CelebrationStore.load(ctx) }
    LaunchedEffect(Unit) {
        celebrationSound(ctx, c)
        if (c.vibrate) buzz(ctx)
    }
    if (c.anim == "none") return
    val custom = c.anim == "custom"
    val customJson = remember(c.anim) {
        if (custom) runCatching { CelebrationStore.animFile(ctx).takeIf { it.exists() }?.readText() }.getOrNull() else null
    }
    val spec = when {
        customJson != null -> LottieCompositionSpec.JsonString(customJson)
        else -> LottieCompositionSpec.RawRes((CelebrationAnims.firstOrNull { it.key == c.anim } ?: CelebrationAnims[0]).res)
    }
    val comp by rememberLottieComposition(spec)
    val progress by animateLottieCompositionAsState(comp, iterations = 1)
    val colours = paletteColours(c.palette, c.hue).map { it.toArgb() }
    val recolour = c.palette != "party"
    val props = if (customJson != null) {
        // someone else's animation: map each of its own colours onto the palette, so distinct colours stay distinct
        fun map(argb: Int?): Int = when {
            argb == null -> 0
            !recolour -> argb
            else -> colours[abs(argb % colours.size)]
        }
        rememberLottieDynamicProperties(
            rememberLottieDynamicProperty(LottieProperty.COLOR, "**") { map(it.startValue) },
            rememberLottieDynamicProperty(LottieProperty.STROKE_COLOR, "**") { map(it.startValue) },
        )
    } else {
        // built-ins name each piece's layer p0..p6 by colour slot
        rememberLottieDynamicProperties(*Array(7) { i ->
            rememberLottieDynamicProperty(LottieProperty.COLOR, "p$i", "**") { if (recolour) colours[i % colours.size] else it.startValue ?: 0 }
        })
    }
    if (progress < 1f) LottieAnimation(comp, { progress }, modifier.fillMaxSize(),
        contentScale = contentScale, alignment = Alignment.Center, dynamicProperties = props)
}

/** Plays the chosen sound on the media stream, ducking any music, and never for longer than five seconds. */
fun celebrationSound(ctx: Context, c: Celebration) {
    if (c.sound == "none" || c.volume <= 0f) return
    val am = ctx.getSystemService(AudioManager::class.java) ?: return
    if (!c.onSilent && am.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
    val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs).build()
    val mp = MediaPlayer()
    val main = Handler(Looper.getMainLooper())
    var done = false
    fun finish() {
        if (done) return
        done = true
        main.removeCallbacksAndMessages(mp)
        runCatching { mp.stop() }; mp.release()
        am.abandonAudioFocusRequest(focus)
    }
    try {
        mp.setAudioAttributes(attrs)
        val own = CelebrationStore.soundFile(ctx)
        if (c.sound == "custom" && own.exists()) mp.setDataSource(own.path)
        else ctx.resources.openRawResourceFd((CelebrationSounds.firstOrNull { it.key == c.sound } ?: CelebrationSounds[0]).res)
            .use { mp.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
        mp.setVolume(c.volume, c.volume)
        mp.setOnCompletionListener { finish() }
        mp.setOnErrorListener { _, what, extra -> DebugLog.line("celebrate sound error $what/$extra"); finish(); true }
        mp.setOnPreparedListener {
            am.requestAudioFocus(focus)
            it.start()
            // fade the last 400 ms of a long clip, then stop at five seconds
            val steps = 8
            for (s in 1..steps) main.postAtTime({
                if (!done) runCatching { val v = c.volume * (1f - s / steps.toFloat()); mp.setVolume(v, v) }
            }, mp, android.os.SystemClock.uptimeMillis() + 4600 + s * 50L)
            main.postAtTime({ finish() }, mp, android.os.SystemClock.uptimeMillis() + 5000)
        }
        mp.prepareAsync()
    } catch (t: Throwable) {
        DebugLog.line("celebrate sound: ${t.message}")
        finish()
    }
}

private fun buzz(ctx: Context) = runCatching {
    val v = ctx.getSystemService(Vibrator::class.java) ?: return@runCatching
    if (!v.hasVibrator()) return@runCatching
    v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 28, 80, 46), intArrayOf(0, 170, 0, 255), -1))
}
