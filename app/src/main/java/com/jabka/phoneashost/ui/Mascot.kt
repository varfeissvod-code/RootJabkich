package com.jabka.phoneashost.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.jabka.phoneashost.R

/**
 * Маскот-помощник: лёгкая покачивающаяся анимация + "речевой пузырь" с
 * текущим статусом. Сама иконка — простая геометрическая заглушка
 * (см. res/drawable/mascot_chibi.xml); для полноценного аниме-арта сюда
 * стоит подставить готовые иллюстрации художника.
 */
@Composable
fun Mascot(statusText: String, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "mascot-bounce")
    val bounce by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "bounce",
    )

    Row(modifier = modifier.padding(8.dp)) {
        androidx.compose.foundation.Image(
            painter = painterResource(R.drawable.mascot_chibi),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .graphicsLayer { translationY = -bounce * 6f }
                .padding(end = 8.dp),
        )
        if (statusText.isNotBlank()) {
            Card(shape = RoundedCornerShape(topStart = 2.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 16.dp)) {
                Text(statusText, modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
