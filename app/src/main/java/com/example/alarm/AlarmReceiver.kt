package com.example.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.AppDatabase
import com.example.model.HistoryEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Ponto de entrada para eventos do sistema e disparos de alarme.
 *
 * Responsabilidades:
 * 1. Receber ALARM_TRIGGER → iniciar AlarmService imediatamente.
 * 2. Gravar histórico no banco.
 * 3. Re-agendar TODOS os alarmes para o próximo ciclo.
 * 4. Re-agendar após BOOT, mudança de horário/timezone.
 *
 * BUG C02 CORRIGIDO:
 * goAsync() dá ao receiver ~10s antes de o Android matar o processo.
 * O AlarmService é iniciado IMEDIATAMENTE (síncrono, antes do goAsync).
 * O trabalho assíncrono usa scheduleAllEnabledAlarmsSuspend() — versão suspend
 * que aguarda conclusão antes de chamar pendingResult.finish().
 * Isso garante que o re-agendamento complete antes do processo ser finalizado.
 */
class AlarmReceiver : BroadcastReceiver() {

    private companion object {
        private const val TAG = "AlarmReceiver"
        private val RESCHEDULE_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            "android.intent.action.TIME_SET"
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        Log.d(TAG, "onReceive: action=$action")

        when {
            action == "com.example.ALARM_TRIGGER" -> handleAlarmTrigger(context, intent)
            action in RESCHEDULE_ACTIONS -> rescheduleAll(context)
            else -> Log.d(TAG, "Ação não tratada: $action")
        }
    }

    private fun handleAlarmTrigger(context: Context, intent: Intent) {
        val alarmId = intent.getIntExtra("ALARM_ID", -1)

        if (alarmId <= 0) {
            Log.e(TAG, "handleAlarmTrigger: alarmId inválido ($alarmId) — descartando.")
            return
        }

        // CRÍTICO: Inicia o foreground service ANTES do goAsync() e ANTES de qualquer
        // trabalho assíncrono. O AlarmService deve estar rodando o mais rápido possível
        // para manter o WakeLock ativo e exibir a notificação.
        val serviceIntent = Intent(context, AlarmService::class.java).apply {
            putExtra("ALARM_ID", alarmId)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ContextCompat.startForegroundService(context, serviceIntent)
        } else {
            context.startService(serviceIntent)
        }

        // Agora usa goAsync() para o trabalho de banco + reagendamento.
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                // 1. Gravar histórico
                val dao = AppDatabase.getDatabase(context).alarmDao()
                val alarm = dao.getAlarmById(alarmId)
                if (alarm != null) {
                    val label = alarm.label.ifBlank { "Sem Nome" }
                    val time = String.format("%02d:%02d", alarm.hour, alarm.minute)
                    dao.insertHistory(HistoryEntry(description = "Alarme tocou: $label ($time)"))
                    Log.i(TAG, "Histórico gravado: $label $time")
                } else {
                    Log.w(TAG, "Alarme $alarmId não encontrado no banco para gravar histórico.")
                }

                // 2. Re-agendar SUSPENSO — aguarda conclusão antes do finish().
                // BUG C02 corrigido: scheduleAllEnabledAlarmsSuspend() bloqueia até
                // o AlarmManager receber todos os novos PendingIntents.
                AlarmScheduler.scheduleAllEnabledAlarmsSuspend(context)
                Log.i(TAG, "Re-agendamento concluído para alarme $alarmId.")

            } catch (e: Exception) {
                Log.e(TAG, "Erro ao processar disparo do alarme $alarmId", e)
            } finally {
                // finish() SEMPRE chamado. Sem finally → process leak garantido.
                pendingResult.finish()
            }
        }
    }

    private fun rescheduleAll(context: Context) {
        val pendingResult = goAsync()
        Log.i(TAG, "Re-agendando todos alarmes após evento de sistema.")
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AlarmScheduler.scheduleAllEnabledAlarmsSuspend(context)
            } catch (e: Exception) {
                Log.e(TAG, "Erro ao re-agendar após evento de sistema", e)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
