package dev.sexywallet.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Small controls shared by the settings-style screens. */

@Composable
fun SectionLabel(text: String) {
    Text(text, color = TextLo, fontSize = 13.sp, modifier = Modifier.padding(top = 24.dp, bottom = 8.dp))
}

@Composable
fun <T> Segmented(options: List<Pair<String, T>>, value: T, onChange: (T) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Surface1).border(1.dp, Stroke, RoundedCornerShape(10.dp))
            .padding(4.dp),
    ) {
        options.forEach { (label, v) ->
            val sel = v == value
            Box(
                Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(8.dp))
                    .background(if (sel) Surface2 else Color.Transparent).clickable { onChange(v) },
                contentAlignment = Alignment.Center,
            ) { Text(label, color = if (sel) TextHi else TextMid, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
        }
    }
}

enum class TextKind(val keyboard: KeyboardType) {
    TEXT(KeyboardType.Text), URI(KeyboardType.Uri), EMAIL(KeyboardType.Email), NUMBER(KeyboardType.Number),
    SECRET(KeyboardType.Password),
}

@Composable
fun TextInput(
    label: String,
    value: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    kind: TextKind = TextKind.TEXT,
    isError: Boolean = false,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true, isError = isError,
        visualTransformation = if (kind == TextKind.SECRET) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = kind.keyboard, autoCorrectEnabled = false),
        shape = RoundedCornerShape(10.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Brass, unfocusedBorderColor = Stroke, focusedLabelColor = Brass, unfocusedLabelColor = TextLo,
            cursorColor = Brass, focusedContainerColor = Surface1, unfocusedContainerColor = Surface1,
        ),
        modifier = modifier,
    )
}
