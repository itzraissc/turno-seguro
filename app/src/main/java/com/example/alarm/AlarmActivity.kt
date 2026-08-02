package com.example.alarm

import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlarmOff
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/**
 * Activity de tela cheia exibida quando o alarme dispara.
 * Implementa as flags de sistema necessárias para aparecer sobre
 * tela bloqueada e com a tela desligada.
 */
class AlarmActivity : ComponentActivity() {

    private var alarmId: Int = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        alarmId = intent.getIntExtra("ALARM_ID", -1)

        // Flags de janela para sobrepor tela de bloqueio (API < 27 e API >= 27)
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            keyguardManager.requestDismissKeyguard(this, null)
        }

        setContent {
            MyApplicationTheme {
                AlarmScreen(
                    onDismiss = { stopAlarmAndFinish() },
                    onSnooze = { snoozeAndFinish() }
                )
            }
        }
    }

    private fun stopAlarmAndFinish() {
        val stopIntent = Intent(this, AlarmService::class.java).apply {
            action = AlarmService.ACTION_STOP_ALARM
            putExtra("ALARM_ID", alarmId)
        }
        startService(stopIntent)
        cancelNotification()
        finishAndRemoveTask()
    }

    private fun snoozeAndFinish() {
        // Delega o snooze para o Service — ele sabe reagendar com AlarmManager
        val snoozeIntent = Intent(this, AlarmService::class.java).apply {
            action = AlarmService.ACTION_SNOOZE_ALARM
            putExtra("ALARM_ID", alarmId)
        }
        startService(snoozeIntent)
        cancelNotification()
        finishAndRemoveTask()
    }

    private fun cancelNotification() {
        if (alarmId > 0) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(alarmId)
        }
    }

    @Suppress("DEPRECATION")
    @Deprecated("Bloqueia o botão voltar para impedir fechar o alarme acidentalmente")
    override fun onBackPressed() {
        // Intentionally blocked: user must interact with the slide buttons.
    }
}

/**
 * Componente de deslize para ação — similar ao "slide to unlock" da Samsung.
 * Threshold de 80% do curso para ativar (tolerante a deslizes curtos mas não
 * a toques acidentais).
 */
@Composable
fun SlideToUnlock(
    onUnlock: () -> Unit,
    modifier: Modifier = Modifier,
    text: String = "Deslize para desligar",
    icon: ImageVector = Icons.Default.AlarmOff,
    containerColor: Color = Color(0xFFFFEBEE),
    iconBackgroundColor: Color = Color(0xFFD32F2F),
    iconColor: Color = Color.White
) {
    var offsetX by remember { mutableFloatStateOf(0f) }
    var trackWidth by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current

    val iconSize = 80.dp
    val iconSizePx = with(density) { iconSize.toPx() }
    val padding = with(density) { 4.dp.toPx() }
    val maxOffset = (trackWidth - iconSizePx - padding * 2).coerceAtLeast(0f)

    // Fade out the label as the icon slides over it
    val labelAlpha by animateFloatAsState(
        targetValue = if (offsetX > maxOffset * 0.3f) 0f else 1f,
        animationSpec = tween(150),
        label = "labelAlpha"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(88.dp)
            .clip(RoundedCornerShape(44.dp))
            .background(containerColor)
            .onSizeChanged { trackWidth = it.width.toFloat() },
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            text = text,
            modifier = Modifier
                .fillMaxWidth()
                .alpha(labelAlpha)
                .padding(start = iconSize + 12.dp, end = 16.dp),
            textAlign = TextAlign.Center,
            color = Color(0xFF1C1B1F),
            fontWeight = FontWeight.Black,
            fontSize = 18.sp
        )

        Box(
            modifier = Modifier
                .offset { IntOffset((offsetX + padding).roundToInt(), 0) }
                .size(iconSize)
                .clip(CircleShape)
                .background(iconBackgroundColor)
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (offsetX >= maxOffset * 0.80f) {
                                // Threshold atingido: ação confirmada
                                onUnlock()
                            }
                            // Sempre volta ao início — onUnlock vai fechar a tela
                            offsetX = 0f
                        }
                    ) { change, dragAmount ->
                        change.consume()
                        offsetX = (offsetX + dragAmount).coerceIn(0f, maxOffset)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(40.dp)
            )
        }
    }
}

@Composable
fun AlarmScreen(onDismiss: () -> Unit, onSnooze: () -> Unit) {
    var currentTime by remember { mutableStateOf(LocalTime.now()) }

    LaunchedEffect(Unit) {
        while (true) {
            currentTime = LocalTime.now()
            delay(1000)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0D0D0D), Color(0xFF1A0000))
                )
            )
            .windowInsetsPadding(WindowInsets.systemBars)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxHeight()
        ) {
            Spacer(Modifier.height(48.dp))

            // Clock + label
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = currentTime.format(DateTimeFormatter.ofPattern("HH:mm")),
                    fontSize = 112.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    letterSpacing = (-2).sp
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "ACORDE! É SEU PLANTÃO",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Black,
                    color = Color(0xFFFF5252),
                    textAlign = TextAlign.Center,
                    letterSpacing = 1.sp
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Deslize totalmente para a direita",
                    fontSize = 14.sp,
                    color = Color.White.copy(alpha = 0.5f),
                    textAlign = TextAlign.Center
                )
            }

            // Slide buttons
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 56.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                SlideToUnlock(
                    onUnlock = onDismiss,
                    text = "DESLIZAR PARA DESLIGAR",
                    icon = Icons.Default.AlarmOff,
                    containerColor = Color(0x33FF5252),
                    iconBackgroundColor = Color(0xFFD32F2F),
                    iconColor = Color.White
                )
                SlideToUnlock(
                    onUnlock = onSnooze,
                    text = "ADIAR POR 5 MINUTOS",
                    icon = Icons.Default.Snooze,
                    containerColor = Color(0x331976D2),
                    iconBackgroundColor = Color(0xFF1565C0),
                    iconColor = Color.White
                )
            }
        }
    }
}
