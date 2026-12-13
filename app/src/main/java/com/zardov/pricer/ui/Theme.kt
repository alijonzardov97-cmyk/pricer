package com.zardov.pricer.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object C {
    val bg = Color(0xFF0B0D10)
    val card = Color(0xFF14181D)
    val line = Color(0xFF262C33)
    val text = Color(0xFFE8EAED)
    val soft = Color(0xFFB8BDC3)
    val muted = Color(0xFF9AA0A6)
    val lime = Color(0xFFC6FF3D)
    val cyan = Color(0xFF22E6D0)
    val pink = Color(0xFFFF4DA6)
    val amber = Color(0xFFFFB84D)
    val limeBg = Color(0xFF1D2A0A)
    val amberBg = Color(0xFF3A2A10)
    val pinkBg = Color(0xFF3A1020)
    val grayBg = Color(0xFF262C33)
    val acc = Color(0xFFFFB84D)
    val accBg = Color(0xFF2E2108)
    val good = Color(0xFF4ADE80)
    val goodBg = Color(0xFF0E2A1A)
    val bad = Color(0xFFFF6B6B)
    val badBg = Color(0xFF2E1010)
}

val Mono = FontFamily.Monospace

@Composable
fun PricerTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.acc, onPrimary = C.bg, secondary = C.acc,
            background = C.bg, onBackground = C.text, surface = C.card, onSurface = C.text,
            outline = C.line, surfaceVariant = C.card, onSurfaceVariant = C.muted
        ),
        content = content
    )
}

@Composable
fun PCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    var m = modifier.fillMaxWidth().padding(bottom = 8.dp).clip(shape).background(C.card).border(BorderStroke(0.5.dp, C.line), shape)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Column(m.padding(12.dp), content = content)
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier, size: Int = 12) {
    Text(text, color = C.muted, fontSize = size.sp, modifier = modifier)
}

@Composable
fun Body(text: String, modifier: Modifier = Modifier, color: Color = C.text, size: Int = 14, weight: FontWeight = FontWeight.Normal) {
    Text(text, color = color, fontSize = size.sp, fontWeight = weight, modifier = modifier)
}

@Composable
fun Num(text: String, modifier: Modifier = Modifier, color: Color = C.text, size: Int = 14) {
    Text(text, color = color, fontSize = size.sp, fontFamily = Mono, modifier = modifier)
}

@Composable
fun H(text: String, modifier: Modifier = Modifier) {
    Text(text, color = C.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = modifier.padding(top = 6.dp, bottom = 8.dp))
}

@Composable
fun Chip(text: String, fg: Color, bg: Color, modifier: Modifier = Modifier) {
    Text(
        text, color = fg, fontSize = 11.sp,
        modifier = modifier.clip(RoundedCornerShape(10.dp)).background(bg).padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
fun Line(left: String, right: String, rightColor: Color = C.text, mono: Boolean = true) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(left, color = C.muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(right, color = rightColor, fontSize = 13.sp, fontFamily = if (mono) Mono else FontFamily.Default, textAlign = TextAlign.End)
    }
}

@Composable
fun Seg(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val shape = RoundedCornerShape(8.dp)
            Box(
                Modifier.weight(1f).clip(shape)
                    .background(if (on) C.accBg else C.card)
                    .border(BorderStroke(0.5.dp, if (on) C.acc else C.line), shape)
                    .clickable { onSelect(i) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, color = if (on) C.acc else C.soft, fontSize = 12.sp, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
fun PBtn(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = true) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier.fillMaxWidth().padding(vertical = 4.dp).clip(shape)
            .background(if (primary) C.acc else C.card)
            .border(BorderStroke(0.5.dp, if (primary) C.acc else C.line), shape)
            .clickable(onClick = onClick)
            .padding(vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (primary) C.bg else C.text, fontSize = 14.sp, fontWeight = if (primary) FontWeight.Medium else FontWeight.Normal)
    }
}

@Composable
fun PField(
    label: String, value: String, onChange: (String) -> Unit,
    modifier: Modifier = Modifier, keyboard: KeyboardType = KeyboardType.Text,
    password: Boolean = false, singleLine: Boolean = true
) {
    OutlinedTextField(
        value = value, onValueChange = onChange,
        label = { Text(label, fontSize = 12.sp) },
        singleLine = singleLine,
        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboard),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = C.acc, unfocusedBorderColor = C.line,
            focusedTextColor = C.text, unfocusedTextColor = C.text,
            cursorColor = C.acc, focusedLabelColor = C.acc, unfocusedLabelColor = C.muted
        ),
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp)
    )
}

@Composable
fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = C.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = C.bg, checkedTrackColor = C.acc, uncheckedThumbColor = C.muted, uncheckedTrackColor = C.card)
        )
    }
}
