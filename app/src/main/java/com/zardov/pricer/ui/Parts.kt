package com.zardov.pricer.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Небольшая кнопка в строке карточки. */
@Composable
fun SmallBtn(text: String, onClick: () -> Unit, primary: Boolean = false, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier.clip(shape).background(if (primary) C.acc else C.card)
            .border(BorderStroke(0.5.dp, if (primary) C.acc else C.line), shape)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (primary) C.bg else C.text, fontSize = 12.sp, fontWeight = if (primary) FontWeight.Medium else FontWeight.Normal)
    }
}

/** Плитка с числом: подпись сверху, значение моноширинным. */
@Composable
fun Tile(label: String, value: String, color: Color, modifier: Modifier = Modifier, sub: String = "") {
    val shape = RoundedCornerShape(12.dp)
    Column(modifier.clip(shape).background(C.card).border(BorderStroke(0.5.dp, C.line), shape).padding(12.dp)) {
        Muted(label)
        Num(value, color = color, size = 20)
        if (sub.isNotBlank()) Muted(sub, size = 11)
    }
}

/** Пустой экран: значок, заголовок, пояснение и кнопка. */
@Composable
fun Empty(icon: ImageVector, title: String, text: String, button: String? = null, onClick: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(C.accBg), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = C.acc, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(12.dp))
        Body(title, size = 16, weight = FontWeight.Medium)
        Spacer(Modifier.height(4.dp))
        Text(text, color = C.muted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
        if (button != null) {
            Spacer(Modifier.height(14.dp))
            SmallBtn(button, onClick, primary = true)
        }
    }
}

/** Короткое сообщение внизу экрана с необязательной кнопкой «Отменить». */
class Toast(val text: String, val undo: (() -> Unit)? = null)

@Composable
fun ToastBar(vm: AppVm) {
    val t = vm.toast ?: return
    LaunchedEffect(t) {
        delay(5000)
        if (vm.toast === t) vm.toast = null
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(12.dp))
            .background(C.line).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(t.text, color = C.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
        t.undo?.let { u ->
            Text("Отменить", color = C.acc, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clickable { u(); vm.toast = null }.padding(start = 12.dp))
        }
    }
}


/** Подсказки под полем ввода: только из данных самого пользователя. */
@Composable
fun Hints(options: List<String>, typed: String, onPick: (String) -> Unit) {
    val t = typed.trim()
    val list = options.filter { it.isNotBlank() && !it.equals(t, true) && (t.isEmpty() || it.contains(t, true)) }
        .distinct().take(8)
    if (list.isEmpty()) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 2.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        list.forEach {
            val shape = RoundedCornerShape(14.dp)
            Text(
                it, color = C.text, fontSize = 13.sp, maxLines = 1,
                modifier = Modifier.clip(shape).background(C.card).border(BorderStroke(1.dp, C.line), shape)
                    .clickable { onPick(it) }.padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
    }
}
