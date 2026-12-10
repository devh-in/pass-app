package dev.sexywallet.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A full-screen page: a solid bar with back (and an optional [action]), then a large [title] and [subtitle]
 * that scroll away. Once the title has gone under the bar, a small copy fades into the bar and a hairline
 * separates it from the content, so nothing ever reads as text sitting loose under the bar.
 */
@Composable
fun Page(
    title: String,
    onBack: () -> Unit,
    subtitle: String? = null,
    action: (@Composable () -> Unit)? = null,
    scroll: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val titleGone = with(LocalDensity.current) { 48.dp.toPx() }
    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            Row(
                Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp)
                    .drawBehind {
                        val a = (scroll.value / titleGone).coerceIn(0f, 1f)
                        drawLine(Stroke.copy(alpha = Stroke.alpha * a), Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = TextHi, modifier = Modifier.size(22.dp))
                }
                Text(
                    title, color = TextHi, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                    modifier = Modifier.weight(1f).graphicsLayer {
                        val a = ((scroll.value - titleGone * .5f) / (titleGone * .5f)).coerceIn(0f, 1f)
                        alpha = a
                        translationY = (1f - a) * 8.dp.toPx()
                    },
                )
                action?.invoke()
            }
            Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 20.dp)) {
                Text(title, color = TextHi, fontSize = 32.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp))
                if (subtitle != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(subtitle, color = TextMid, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(start = 4.dp, end = 12.dp))
                }
                Spacer(Modifier.height(24.dp))
                content()
                Spacer(Modifier.height(32.dp).navigationBarsPadding())
            }
        }
    }
    BackHandler(onBack = onBack)
}
