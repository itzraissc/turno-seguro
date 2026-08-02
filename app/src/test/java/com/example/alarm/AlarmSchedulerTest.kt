package com.example.alarm

import com.example.model.ScheduledAlarm
import com.example.model.ShiftConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Testes unitários do motor de agendamento 12x36.
 *
 * Estes testes são a PROVA FORMAL de que a lógica de turno é correta.
 * Cada teste documenta um invariante do sistema e previne regressões.
 *
 * Convenção de nomes: `função_QUANDO_condição_ENTÃO_resultado`
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AlarmSchedulerTest {

    // ──────────────────────────────────────────────────────────────────────────
    // Fixtures compartilhadas
    // ──────────────────────────────────────────────────────────────────────────

    /**
     * Cria um ShiftConfig com referência no instante especificado.
     * ZoneId.systemDefault() é usado para garantir consistência com a produção.
     */
    private fun configFrom(year: Int, month: Int, day: Int, hour: Int, minute: Int): ShiftConfig {
        val epoch = ZonedDateTime.of(year, month, day, hour, minute, 0, 0, ZoneId.systemDefault())
            .toInstant().toEpochMilli()
        return ShiftConfig(
            id = 1,
            referenceStartEpochMillis = epoch,
            workHours = 12,
            restHours = 36,
            isShiftSyncEnabled = true
        )
    }

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): LocalDateTime =
        LocalDateTime.of(year, month, day, hour, minute)

    // ──────────────────────────────────────────────────────────────────────────
    // isWorkingAt — turno noturno padrão 19:00→07:00
    // ──────────────────────────────────────────────────────────────────────────

    @Test
    fun `isWorkingAt_QUANDO_no_inicio_do_turno_ENTAO_retorna_true`() {
        val config = configFrom(2023, 10, 1, 19, 0)
        assertTrue(AlarmScheduler.isWorkingAt(config, at(2023, 10, 1, 19, 0)))
    }

    @Test
    fun `isWorkingAt_QUANDO_no_meio_do_turno_noturno_ENTAO_retorna_true`() {
        val config = configFrom(2023, 10, 1, 19, 0)
        // Turno: 01/Out 19:00 → 02/Out 07:00
        assertTrue(AlarmScheduler.isWorkingAt(config, at(2023, 10, 1, 23, 59)))
        assertTrue(AlarmScheduler.isWorkingAt(config, at(2023, 10, 2, 1, 0)))
        assertTrue(AlarmScheduler.isWorkingAt(config, at(2023, 10, 2, 3, 0)))
        assertTrue(AlarmScheduler.isWorkingAt(config, at(2023, 10, 2, 6, 59)))
    }

    @Test
    fun `isWorkingAt_QUANDO_exatamente_no_fim_do_turno_ENTAO_retorna_false`() {
        val config = configFrom(2023, 10, 1, 19, 0)
        // 07:00 do dia 2 é o início da folga, não o fim do turno
        assertFalse(AlarmScheduler.isWorkingAt(config, at(2023, 10, 2, 7, 0)))
    }

    @Test
    fun `isWorkingAt_QUANDO_na_folga_36h_ENTAO_retorna_false`() {
        val config = configFrom(2023, 10, 1, 19, 0)
        // Folga: 02/Out 07:00 → 03/Out 19:00
        assertFalse(AlarmScheduler.isWorkingAt(config, at(2023, 10, 2, 7, 0)))
        assertFalse(AlarmScheduler.isWorkingAt(config, at(2023, 10, 2, 12, 0)))
        assertFalse(AlarmScheduler.isWorkingAt(config, at(2023, 10, 2, 19, 0)))
        assertFalse(AlarmScheduler.isWorkingAt(config, at(2023, 10, 3, 1, 0)))
        assertFalse(AlarmScheduler.isWorkingAt(config, at(2023, 10, 3, 18, 59)))
    }

    @Test
    fun `isWorkingAt_QUANDO_inicio_do_segundo_turno_ENTAO_retorna_true`() {
        val config = configFrom(2023, 10, 1, 19, 0)
        // Segundo turno: 03/Out 19:00 → 04/Out 07:00
        assertTrue(AlarmScheduler.isWorkingAt(config, at(2023, 10, 3, 19, 0)))
        assertTrue(AlarmScheduler.isWorkingAt(config, at(2023, 10, 4, 1, 0)))
        assertFalse(AlarmScheduler.isWorkingAt(config, at(2023, 10, 4, 7, 0)))
    }

    @Test
    fun `isWorkingAt_QUANDO_instante_antes_da_referencia_ENTAO_usa_floorMod_corretamente`() {
        val config = configFrom(2023, 10, 1, 19, 0)
        // O turno ANTERIOR começou 29/Set 19:00 (48h antes da referência).
        // Antes do fix, % negativo retornaria erro. floorMod corrige isso.
        assertTrue(AlarmScheduler.isWorkingAt(config, at(2023, 9, 29, 19, 0)))
        assertTrue(AlarmScheduler.isWorkingAt(config, at(2023, 9, 30, 1, 0)))
        assertFalse(AlarmScheduler.isWorkingAt(config, at(2023, 9, 30, 7, 0)))
        assertFalse(AlarmScheduler.isWorkingAt(config, at(2023, 9, 30, 19, 0)))
        assertFalse(AlarmScheduler.isWorkingAt(config, at(2023, 10, 1, 18, 59)))
    }

    // ──────────────────────────────────────────────────────────────────────────
    // isWorkingAt — turno com horário fracionado (BUG C01 — precisão em minutos)
    // ──────────────────────────────────────────────────────────────────────────

    @Test
    fun `isWorkingAt_QUANDO_turno_comeca_em_horario_fracionado_ENTAO_calcula_com_precisao_de_minutos`() {
        // Turno começa 18:50, termina 06:50 (12h depois)
        val config = configFrom(2023, 10, 1, 18, 50)

        // Dentro do turno
        assertTrue(AlarmScheduler.isWorkingAt(config, at(2023, 10, 1, 18, 50)))
        assertTrue(AlarmScheduler.isWorkingAt(config, at(2023, 10, 1, 18, 55))) // alarme real do pai
        assertTrue(AlarmScheduler.isWorkingAt(config, at(2023, 10, 2, 1, 0)))
        assertTrue(AlarmScheduler.isWorkingAt(config, at(2023, 10, 2, 6, 49)))

        // Exatamente no fim (06:50 = folga)
        assertFalse(AlarmScheduler.isWorkingAt(config, at(2023, 10, 2, 6, 50)))
        assertFalse(AlarmScheduler.isWorkingAt(config, at(2023, 10, 2, 7, 0)))

        // Folga
        assertFalse(AlarmScheduler.isWorkingAt(config, at(2023, 10, 2, 18, 49)))
    }

    // ──────────────────────────────────────────────────────────────────────────
    // calculateNextTriggerTimeMs — alarmes de madrugada em turno noturno
    // ──────────────────────────────────────────────────────────────────────────

    @Test
    fun `calculateNextTriggerTimeMs_QUANDO_alarme_madrugada_turno_noturno_ENTAO_retorna_proximo_turno`() {
        // Turno 19:00 → 07:00. Alarme às 02:00.
        // Se for hoje às 15:00 (ainda não começou o turno), o próximo disparo
        // deve ser hoje às 02:00... não! Hoje às 02:00 já passou. O próximo
        // é AMANHÃ às 02:00, dentro do turno que começa HOJE às 19:00.
        val config = configFrom(2022, 1, 1, 19, 0) // referência no passado para fixar ciclo

        val alarm = ScheduledAlarm(id = 1, hour = 2, minute = 0, label = "Madrugada")

        val result = AlarmScheduler.calculateNextTriggerTimeMs(alarm, config)
        assertNotNull("Deve encontrar próximo disparo para alarme das 02:00", result)

        // O resultado deve estar no futuro
        assertTrue("Next trigger deve ser no futuro", result!! > System.currentTimeMillis())

        // O resultado deve cair dentro de um período de trabalho
        val resultDateTime = java.time.Instant.ofEpochMilli(result)
            .atZone(ZoneId.systemDefault()).toLocalDateTime()
        assertTrue(
            "Next trigger deve ser durante período de trabalho (era: $resultDateTime)",
            AlarmScheduler.isWorkingAt(config, resultDateTime)
        )
    }

    @Test
    fun `calculateNextTriggerTimeMs_QUANDO_shiftSync_desabilitado_ENTAO_agenda_proxima_ocorrencia`() {
        val config = ShiftConfig(
            referenceStartEpochMillis = System.currentTimeMillis(),
            isShiftSyncEnabled = false
        )
        val alarm = ScheduledAlarm(id = 1, hour = 7, minute = 0, label = "Sem sync")
        val result = AlarmScheduler.calculateNextTriggerTimeMs(alarm, config)
        assertNotNull(result)
        assertTrue(result!! > System.currentTimeMillis())
    }

    @Test
    fun `calculateNextTriggerTimeMs_QUANDO_todos_dias_sao_folga_ENTAO_retorna_null`() {
        // Configuração impossível: work=0 → jamais estará em turno
        val config = ShiftConfig(
            referenceStartEpochMillis = System.currentTimeMillis(),
            workHours = 0,
            restHours = 48,
            isShiftSyncEnabled = true
        )
        val alarm = ScheduledAlarm(id = 1, hour = 8, minute = 0, label = "Impossível")
        val result = AlarmScheduler.calculateNextTriggerTimeMs(alarm, config)
        assertNull("Deve retornar null quando nunca haverá turno", result)
    }

    // ──────────────────────────────────────────────────────────────────────────
    // isWorkingAt — ciclo completo de múltiplos dias
    // ──────────────────────────────────────────────────────────────────────────

    @Test
    fun `isWorkingAt_QUANDO_verificado_por_10_ciclos_completos_ENTAO_padrao_alternado_correto`() {
        val config = configFrom(2023, 1, 1, 8, 0) // Turno dia: 08:00 → 20:00

        // Verifica 10 ciclos completos (10 * 48h = 480h)
        for (cycleIndex in 0 until 10) {
            val turnoInicioH = cycleIndex * 48
            val turnoMeioH   = turnoInicioH + 6
            val folgaInicioH = turnoInicioH + 12
            val folgaMeioH   = turnoInicioH + 24

            val turnoInicio = at(2023, 1, 1, 8, 0).plusHours(turnoInicioH.toLong())
            val turnoMeio   = at(2023, 1, 1, 8, 0).plusHours(turnoMeioH.toLong())
            val folgaInicio = at(2023, 1, 1, 8, 0).plusHours(folgaInicioH.toLong())
            val folgaMeio   = at(2023, 1, 1, 8, 0).plusHours(folgaMeioH.toLong())

            assertTrue(
                "Ciclo $cycleIndex: $turnoInicio deve ser turno",
                AlarmScheduler.isWorkingAt(config, turnoInicio)
            )
            assertTrue(
                "Ciclo $cycleIndex: $turnoMeio deve ser turno",
                AlarmScheduler.isWorkingAt(config, turnoMeio)
            )
            assertFalse(
                "Ciclo $cycleIndex: $folgaInicio deve ser folga",
                AlarmScheduler.isWorkingAt(config, folgaInicio)
            )
            assertFalse(
                "Ciclo $cycleIndex: $folgaMeio deve ser folga",
                AlarmScheduler.isWorkingAt(config, folgaMeio)
            )
        }
    }
}
