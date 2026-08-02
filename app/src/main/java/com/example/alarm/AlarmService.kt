package com.example.alarm

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log

/**
 * Foreground Service responsável pelo ciclo de vida do alarme:
 * som, vibração e WakeLock. Roda até o usuário interagir com AlarmActivity.
 *
 * INVARIANTE: startForeground() é SEMPRE a primeira chamada em onStartCommand,
 * para evitar ForegroundServiceDidNotStartInTimeException no Android 12+.
 *
 * BUG C03 CORRIGIDO: handleSnooze() agora usa setExactAndAllowWhileIdle()
 * (não setAlarmClock) com um PendingIntent que aponta para o AlarmReceiver
 * com a action correta — garantindo que o snooze dispare o receiver, não
 * apenas uma alarme de exibição no relógio do sistema.
 *
 * BUG A03 CORRIGIDO: stopAlarm() libera o WakeLock e chama stopSelf()
 * independente do estado do serviço. onDestroy() chama stopAlarm() como
 * fallback final.
 */
class AlarmService : Service() {

    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null

    companion object {
        const val ACTION_STOP_ALARM   = "com.example.ACTION_STOP_ALARM"
        const val ACTION_SNOOZE_ALARM = "com.example.ACTION_SNOOZE_ALARM"

        private const val TAG                   = "AlarmService"
        private const val NOTIFICATION_CHANNEL  = "alarm_channel_v3"
        private const val WAKELOCK_TAG          = "TurnoSeguro:AlarmWakeLock"
        private const val WAKELOCK_MAX_MS       = 15L * 60_000L   // 15 minutos máximo
        private const val SNOOZE_DURATION_MS    = 5L  * 60_000L   // 5 minutos de snooze
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Se intent é null (restart após kill): usar ID 1 para não crashar em startForeground.
        val alarmId = intent?.getIntExtra("ALARM_ID", 1)?.takeIf { it > 0 } ?: 1

        // CRÍTICO: startForeground() deve ser a PRIMEIRA chamada.
        startForeground(alarmId, buildNotification(alarmId))

        return when (intent?.action) {
            ACTION_STOP_ALARM -> {
                stopAlarm()
                START_NOT_STICKY
            }

            ACTION_SNOOZE_ALARM -> {
                scheduleSnooze(alarmId)
                stopAlarm()
                START_NOT_STICKY
            }

            else -> {
                acquireWakeLock()
                launchAlarmScreen(alarmId)
                playAlarmSound()
                startVibration()
                START_STICKY
            }
        }
    }

    // ─── WakeLock ─────────────────────────────────────────────────────────────

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKELOCK_TAG).apply {
            acquire(WAKELOCK_MAX_MS)
        }
        Log.d(TAG, "WakeLock adquirido.")
    }

    // ─── AlarmActivity ────────────────────────────────────────────────────────

    private fun launchAlarmScreen(alarmId: Int) {
        val intent = Intent(this, AlarmActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            putExtra("ALARM_ID", alarmId)
        }
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Falha ao iniciar AlarmActivity", e)
        }
    }

    // ─── Snooze ───────────────────────────────────────────────────────────────

    /**
     * Agenda o snooze como alarme exato apontando para AlarmReceiver.
     *
     * BUG C03 CORRIGIDO: o segundo parâmetro de setAlarmClock() é o showIntent
     * (mostrado no relógio do sistema) — não deve ser usado como operationIntent.
     * Usamos setExactAndAllowWhileIdle() que chama o AlarmReceiver diretamente,
     * que por sua vez inicia o AlarmService novamente com o som.
     */
    private fun scheduleSnooze(alarmId: Int) {
        val triggerAt = System.currentTimeMillis() + SNOOZE_DURATION_MS
        val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager

        val snoozeIntent = Intent(this, AlarmReceiver::class.java).apply {
            action = "com.example.ALARM_TRIGGER"
            putExtra("ALARM_ID", alarmId)
        }

        // RequestCode diferente do alarme normal para não sobrescrever o PendingIntent do ciclo.
        val pi = PendingIntent.getBroadcast(
            this,
            // ID dedicado para snooze: evita colisão com os alarmes regulares.
            alarmId + 50_000,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                Log.e(TAG, "Permissão ausente para alarme exato — snooze não agendado.")
                return
            }

            // setExactAndAllowWhileIdle: funciona mesmo com o dispositivo em Doze mode.
            // Dispara o receiver diretamente, que reinicia o AlarmService com som + vibração.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }

            Log.i(TAG, "Snooze agendado: alarmId=$alarmId, em ${SNOOZE_DURATION_MS / 60_000}min")
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException ao agendar snooze", e)
        }
    }

    // ─── Som ──────────────────────────────────────────────────────────────────

    private fun playAlarmSound() {
        if (mediaPlayer?.isPlaying == true) return

        try {
            val prefs = getSharedPreferences("TurnoSeguroPrefs", Context.MODE_PRIVATE)
            val uriStr = prefs.getString("alarm_ringtone_uri", null)
            val alarmUri = if (!uriStr.isNullOrBlank()) {
                android.net.Uri.parse(uriStr)
            } else {
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            }

            mediaPlayer = MediaPlayer().apply {
                setDataSource(this@AlarmService, alarmUri)
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .setLegacyStreamType(AudioManager.STREAM_ALARM)
                        .build()
                )
                isLooping = true
                prepare()
                start()
            }
            Log.i(TAG, "Tocando alarme: $alarmUri")
        } catch (e: Exception) {
            Log.e(TAG, "Falha ao tocar alarme, tentando fallback", e)
            tryFallbackSound()
        }
    }

    private fun tryFallbackSound() {
        try {
            val fallbackUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: return

            mediaPlayer = MediaPlayer().apply {
                setDataSource(this@AlarmService, fallbackUri)
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                isLooping = true
                prepare()
                start()
            }
            Log.i(TAG, "Fallback de som ativado: $fallbackUri")
        } catch (e: Exception) {
            Log.e(TAG, "Fallback também falhou. Sem som.", e)
        }
    }

    // ─── Vibração ─────────────────────────────────────────────────────────────

    private fun startVibration() {
        // Padrão agressivo: ideal para despertar usuário.
        val pattern = longArrayOf(0, 1000, 500, 1000, 500, 1000, 500)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vibrator = vm.defaultVibrator
                vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                @Suppress("DEPRECATION")
                vibrator?.vibrate(pattern, 0)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Falha ao iniciar vibração", e)
        }
    }

    // ─── Parar ────────────────────────────────────────────────────────────────

    /**
     * Para som, vibração e libera WakeLock.
     * Chamado pelo ACTION_STOP_ALARM, pelo ACTION_SNOOZE_ALARM e pelo onDestroy().
     *
     * BUG A03: WakeLock é liberado aqui com verificação isHeld. Se o
     * AlarmService for morto pelo OS e rebornado via START_STICKY,
     * a AlarmActivity não conseguirá interagir — mas o startForeground()
     * no topo de onStartCommand garante que o sistema não mate o serviço
     * sem antes notificar o usuário.
     */
    private fun stopAlarm() {
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        } catch (e: Exception) {
            Log.w(TAG, "Erro ao parar MediaPlayer", e)
        } finally {
            mediaPlayer = null
        }

        try {
            vibrator?.cancel()
        } catch (e: Exception) {
            Log.w(TAG, "Erro ao cancelar vibration", e)
        } finally {
            vibrator = null
        }

        if (wakeLock?.isHeld == true) {
            try {
                wakeLock?.release()
                Log.d(TAG, "WakeLock liberado.")
            } catch (e: Exception) {
                Log.w(TAG, "Erro ao liberar WakeLock", e)
            } finally {
                wakeLock = null
            }
        }

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        super.onDestroy()
        // Garante limpeza mesmo em crash ou kill do OS.
        stopAlarm()
    }

    // ─── Notificação ──────────────────────────────────────────────────────────

    private fun buildNotification(alarmId: Int): android.app.Notification {
        ensureNotificationChannel()

        val fullScreenIntent = Intent(this, AlarmActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            putExtra("ALARM_ID", alarmId)
        }
        val fullScreenPi = PendingIntent.getActivity(
            this,
            alarmId,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return androidx.core.app.NotificationCompat.Builder(this, NOTIFICATION_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("⏰ É hora do plantão!")
            .setContentText("Toque para ver o alarme")
            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_MAX)
            .setCategory(androidx.core.app.NotificationCompat.CATEGORY_ALARM)
            .setFullScreenIntent(fullScreenPi, true)
            .setOngoing(true)
            .setAutoCancel(false)
            .build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(NOTIFICATION_CHANNEL) == null) {
                NotificationChannel(
                    NOTIFICATION_CHANNEL,
                    "Alarmes do Plantão",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    setBypassDnd(true)
                    description = "Notificações de alarme do Turno Seguro"
                    enableVibration(false) // vibração controlada pelo Service
                }.also { nm.createNotificationChannel(it) }
            }
        }
    }
}
