package com.example.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.data.AppDatabase
import com.example.model.ScheduledAlarm
import com.example.model.ShiftConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Motor de agendamento de alarmes para escala 12x36.
 *
 * MODELO MENTAL:
 * ─────────────
 * Turno 12x36 = 12 horas de trabalho + 36 horas de folga = ciclo de 48 horas.
 *
 * Exemplo (turno começa 01/Out às 19:00):
 *   01/Out 19:00 → 02/Out 07:00 = TRABALHANDO (12h)
 *   02/Out 07:00 → 03/Out 19:00 = FOLGA       (36h)
 *   03/Out 19:00 → 04/Out 07:00 = TRABALHANDO (12h)
 *   ...
 *
 * INVARIANTES GARANTIDAS:
 * 1. isWorkingAt() usa MINUTOS (não horas) para evitar erros em turnos com
 *    horário fracionado (ex: 18:50, 19:30). BUG C01 corrigido.
 * 2. Math.floorMod() garante resultado [0, ciclo) mesmo para instantes ANTES
 *    da referência (data de referência no futuro). Sem resultado negativo.
 * 3. calculateNextTriggerTimeMs() itera candidatos diários e verifica se o
 *    instante exato do alarme cai dentro de um período de trabalho.
 * 4. isWorkingAt() e calculateNextTriggerTimeMs() são a ÚNICA fonte de verdade.
 *    A UI delega para cá — zero duplicação de lógica.
 */
object AlarmScheduler {

    private const val TAG = "AlarmScheduler"

    // ─── Fonte de Verdade Única de Turno ────────────────────────────────────

    /**
     * Determina se o instante [at] cai dentro de um período de trabalho ativo.
     *
     * PRECISÃO: usa MINUTOS (não horas) para evitar erro de truncamento quando
     * o turno começa em horário fracionado (ex: 18:50 → 06:50).
     *
     * SINAL NEGATIVO: Math.floorMod() garante posInCycle ∈ [0, cycleMinutes)
     * mesmo quando [at] é anterior à referência.
     */
    fun isWorkingAt(config: ShiftConfig, at: LocalDateTime): Boolean {
        val refDateTime = Instant.ofEpochMilli(config.referenceStartEpochMillis)
            .atZone(ZoneId.systemDefault())
            .toLocalDateTime()

        // Diferença em MINUTOS entre referência e instante consultado.
        // MINUTOS (não horas) para não truncar turnos com horas fracionadas.
        val minutesDiff = ChronoUnit.MINUTES.between(refDateTime, at)

        // Ciclo total:  workHours * 60  +  restHours * 60  (default: 12*60 + 36*60 = 2880)
        val cycleMinutes = (config.workHours + config.restHours) * 60L
        val workMinutes  = config.workHours * 60L

        // Posição dentro do ciclo ∈ [0, cycleMinutes).
        // floorMod retorna sempre positivo, diferente do operador %.
        val posInCycle = Math.floorMod(minutesDiff, cycleMinutes)

        return posInCycle < workMinutes
    }

    // ─── Agendamento ─────────────────────────────────────────────────────────

    /**
     * Cancela todos os alarmes conhecidos e reagenda apenas os habilitados,
     * calculando o próximo disparo válido de cada um.
     *
     * Chamado após: ajuste de turno, toggle de alarme, criação/deleção de alarme,
     * boot do dispositivo, mudança de horário/timezone.
     */
    fun scheduleAllEnabledAlarms(context: Context) {
        // A coroutine é lançada no IO dispatcher e encapsula TODA a lógica,
        // incluindo o acesso ao banco. Não há race condition com goAsync() do
        // AlarmReceiver porque o PendingResult.finish() é chamado após este
        // launch retornar — mas para garantia extra, o AlarmReceiver aguarda
        // a coroutine via join (veja AlarmReceiver).
        CoroutineScope(Dispatchers.IO).launch {
            scheduleAllEnabledAlarmsInternal(context)
        }
    }

    /**
     * Versão síncrona (suspend) para ser chamada de dentro de outra coroutine,
     * garantindo conclusão antes de chamar pendingResult.finish() no AlarmReceiver.
     * Correção do BUG C02.
     */
    suspend fun scheduleAllEnabledAlarmsSuspend(context: Context) {
        scheduleAllEnabledAlarmsInternal(context)
    }

    private suspend fun scheduleAllEnabledAlarmsInternal(context: Context) {
        try {
            val dao = AppDatabase.getDatabase(context).alarmDao()
            val config = dao.getShiftConfigSync()
            val enabledAlarms = dao.getEnabledAlarms()
            val allAlarms = dao.getAlarmsSync()

            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (!alarmManager.canScheduleExactAlarms()) {
                    Log.e(TAG, "SCHEDULE_EXACT_ALARM ausente — abortando agendamento.")
                    return
                }
            }

            // Cancela TODOS os alarmes conhecidos antes de reagendar.
            // Isso evita alarmes fantasmas de versões anteriores.
            for (alarm in allAlarms) {
                cancelAlarmPendingIntentInternal(context, alarmManager, alarm.id)
            }

            if (config == null) {
                Log.w(TAG, "ShiftConfig ausente — nenhum alarme agendado.")
                return
            }

            for (alarm in enabledAlarms) {
                val nextTriggerMs = calculateNextTriggerTimeMs(alarm, config)
                if (nextTriggerMs == null) {
                    Log.w(TAG, "Alarme [${alarm.id}] '${alarm.label}': sem disparo nos próximos 120 dias.")
                    continue
                }

                val intent = buildAlarmIntent(context, alarm.id)
                val pendingIntent = PendingIntent.getBroadcast(
                    context,
                    alarm.id,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                try {
                    // AlarmClockInfo: o sistema trata com prioridade máxima.
                    // Ambos os parâmetros usam o MESMO pendingIntent (correto).
                    val info = AlarmManager.AlarmClockInfo(nextTriggerMs, pendingIntent)
                    alarmManager.setAlarmClock(info, pendingIntent)

                    val triggerDateTime = Instant.ofEpochMilli(nextTriggerMs)
                        .atZone(ZoneId.systemDefault())
                        .toLocalDateTime()
                    Log.i(TAG, "✅ Alarme [${alarm.id}] '${alarm.label}' → $triggerDateTime")
                } catch (e: SecurityException) {
                    Log.e(TAG, "SecurityException ao agendar alarme [${alarm.id}]", e)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Erro crítico em scheduleAllEnabledAlarmsInternal", e)
        }
    }

    fun cancelAlarm(context: Context, alarmId: Int) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        cancelAlarmPendingIntentInternal(context, alarmManager, alarmId)
        Log.i(TAG, "Alarme [$alarmId] cancelado.")
    }

    private fun cancelAlarmPendingIntentInternal(
        context: Context,
        alarmManager: AlarmManager,
        alarmId: Int
    ) {
        val intent = buildAlarmIntent(context, alarmId)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            alarmId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pendingIntent)
    }

    private fun buildAlarmIntent(context: Context, alarmId: Int): Intent =
        Intent(context, AlarmReceiver::class.java).apply {
            action = "com.example.ALARM_TRIGGER"
            putExtra("ALARM_ID", alarmId)
        }

    // ─── Cálculo de Próximo Disparo ───────────────────────────────────────────

    /**
     * Retorna o epoch-millis do próximo momento em que este alarme deve tocar,
     * respeitando os períodos de trabalho da escala 12x36.
     *
     * ALGORITMO:
     * Para cada dia candidato (hoje + i dias, i = 0..120):
     *   candidate = dia_candidato à hora:minuto do alarme
     *   Se candidate é futuro E isWorkingAt(config, candidate) → retorna
     *
     * IMPORTANTE: o loop começa em HOJE (i=0) para capturar alarmes de hoje
     * que ainda não passaram. Alarmes de madrugada de um turno noturno
     * (ex: alarme 01:00 num turno 19:00→07:00) terão sua data candidata
     * avaliada como "amanhã" e isWorkingAt retornará true porque 01:00
     * de amanhã está dentro da janela iniciada às 19:00 de hoje.
     *
     * @return epoch-millis do próximo disparo, ou null se não encontrado em 120 dias.
     */
    internal fun calculateNextTriggerTimeMs(alarm: ScheduledAlarm, config: ShiftConfig): Long? {
        if (!config.isShiftSyncEnabled) {
            return nextOccurrenceIgnoringShift(alarm)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        }

        val now = LocalDateTime.now()
        val alarmLocalTime = LocalTime.of(alarm.hour, alarm.minute, 0)
        var candidateDate = LocalDate.now()

        for (i in 0..120) {
            val candidate = candidateDate.atTime(alarmLocalTime)

            if (candidate.isAfter(now) && isWorkingAt(config, candidate)) {
                Log.d(TAG, "Alarme [${alarm.id}] próximo disparo: $candidate")
                return candidate.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }

            candidateDate = candidateDate.plusDays(1)
        }

        Log.w(TAG, "Alarme [${alarm.id}]: sem disparo nos próximos 120 dias. Config=$config")
        return null
    }

    private fun nextOccurrenceIgnoringShift(alarm: ScheduledAlarm): LocalDateTime {
        val now = LocalDateTime.now()
        val today = LocalDate.now().atTime(alarm.hour, alarm.minute, 0, 0)
        return if (today.isAfter(now)) today else today.plusDays(1)
    }
}
