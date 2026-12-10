package dev.sexywallet.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sexywallet.data.WalletItem

/** A style an item can be drawn in: its theme index and a display name. */
data class CardStyle(val theme: Int, val name: String)

/** The styles on offer for an item: a special document's own designs, otherwise the card finishes. */
fun stylesFor(item: WalletItem): List<CardStyle> =
    SpecialCards.forItem(item)?.styles?.mapIndexed { i, name -> CardStyle(i, name) } ?: AllCardStyles

private fun currentStyle(item: WalletItem): Int {
    val n = stylesFor(item).size
    return ((item.theme % n) + n) % n
}

/**
 * Shown when an open card is held. Live previews of every style, plus an edit shortcut for items
 * that are edited by hand ([onEdit] is null for items that come from a service, like Aadhaar).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardStyleSheet(
    item: WalletItem,
    onPick: (theme: Int) -> Unit,
    onEdit: (() -> Unit)?,
    onDismiss: () -> Unit,
    onUpdate: ((WalletItem) -> Unit)? = null,
    revealed: Boolean = false,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Surface1) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            Text("Edit card", color = TextHi, fontSize = 20.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 24.dp))
            Text("Style", color = TextLo, fontSize = 13.sp, modifier = Modifier.padding(start = 24.dp, top = 16.dp, bottom = 10.dp))
            StylePicker(item, onPick)
            if (onUpdate != null && (item.isAadhaar() || item.isPan())) {
                PhotoEditor(item, revealed, onUpdate, Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp))
            }
            if (onEdit != null) {
                Spacer(Modifier.height(20.dp))
                HorizontalDivider(color = Stroke)
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onEdit).padding(horizontal = 24.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Edit, null, tint = TextMid, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(12.dp))
                    Text("Edit details", color = TextHi, fontSize = 15.sp)
                }
            }
        }
    }
}

/** The one style picker, used when adding, editing and on long-press: a special card's own looks, or design + colour. */
@Composable
fun StylePicker(item: WalletItem, onPick: (theme: Int) -> Unit, previewWidth: androidx.compose.ui.unit.Dp = 212.dp) {
    if (SpecialCards.forItem(item) == null) { DesignPicker(item, onPick, previewWidth); return }
    val styles = stylesFor(item)
    val selected = currentStyle(item)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (selected - 1).coerceAtLeast(0))
    LazyRow(state = list, contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(styles, key = { it.theme }) { style ->
            StylePreview(item.copy(theme = style.theme), style.name, style.theme == selected, previewWidth) { onPick(style.theme) }
        }
    }
}

/**
 * Design and colour for a generic card, picked separately: live previews of every line design in the
 * current colour, then a row of colour swatches that keeps the design.
 */
@Composable
fun DesignPicker(item: WalletItem, onPick: (theme: Int) -> Unit, previewWidth: androidx.compose.ui.unit.Dp = 212.dp) {
    val design = CardDesign.of(item.theme)
    val colour = colourOf(item.theme)
    val designs = rememberLazyListState(initialFirstVisibleItemIndex = (design.ordinal - 1).coerceAtLeast(0))
    val colours = rememberLazyListState(initialFirstVisibleItemIndex = (colour - 2).coerceAtLeast(0))
    Column {
        LazyRow(
            state = designs,
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(CardDesign.entries, key = { it.name }) { d ->
                StylePreview(item.copy(theme = themeOf(d, colour)), d.title, d == design, previewWidth) { onPick(themeOf(d, colour)) }
            }
        }
        Spacer(Modifier.height(14.dp))
        LazyRow(
            state = colours,
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(Skins.size) { i ->
                val s = Skins[i]
                val sel = i == colour
                val ring = androidx.compose.foundation.shape.CircleShape
                Box(
                    Modifier.size(38.dp).clip(ring)
                        .border(2.dp, if (sel) TextHi else Color.Transparent, ring)
                        .padding(if (sel) 5.dp else 1.dp).clip(ring)
                        .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(s.light, s.dark)))
                        .border(1.dp, Stroke, ring)
                        .clickable { onPick(themeOf(design, i)) },
                )
            }
        }
        Text("${design.title} · ${Skins[colour].name}", color = TextMid, fontSize = 13.sp,
            modifier = Modifier.padding(start = 24.dp, top = 10.dp))
    }
}

/** A full-size card scaled down, so text and layout look exactly like the real thing. */
@Composable
private fun StylePreview(item: WalletItem, name: String, selected: Boolean, width: androidx.compose.ui.unit.Dp = 212.dp, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(Modifier.width(width), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.clip(shape)
                .border(if (selected) 2.dp else 1.dp, if (selected) Brass else Color.Transparent, shape)
                .clickable(onClick = onClick)
                .padding(4.dp),
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1.586f), contentAlignment = Alignment.Center) {
                val full = 360.dp
                val k = maxWidth / full
                Box(Modifier.requiredSize(full, full / 1.586f).graphicsLayer { scaleX = k; scaleY = k }) {
                    WalletCard(item, shadow = false)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(name, color = if (selected) TextHi else TextMid, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}
