package com.musicapp.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SplashScreen(onFinished: () -> Unit) {
    val bars = List(5) { remember { Animatable(0.2f) } }
    LaunchedEffect(Unit) {
        bars.forEachIndexed { index, bar ->
            launch {
                delay(index * 70L)
                bar.animateTo(1f, tween(420))
            }
        }
        delay(1100)
        onFinished()
    }
    Column(
        Modifier.fillMaxSize().background(Color(0xFF0A0A0A)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            bars.forEachIndexed { index, bar ->
                val barHeight = if (index == 2) 72.dp else if (index == 1 || index == 3) 52.dp else 36.dp
                Box(
                    Modifier
                        .width(12.dp)
                        .height(barHeight * bar.value)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (index == 2) Color(0xFF1ED760) else Color(0xFF1DB954)),
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        Text("夜律", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
}
