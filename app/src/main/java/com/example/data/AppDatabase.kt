package com.example.data

import android.content.Context
import androidx.room.*
import com.example.model.HistoryEntry
import com.example.model.ScheduledAlarm
import com.example.model.ShiftConfig
import kotlinx.coroutines.flow.Flow

@Dao
interface AlarmDao {
    @Query("SELECT * FROM shift_config WHERE id = 1")
    fun getShiftConfig(): Flow<ShiftConfig?>
    
    @Query("SELECT * FROM shift_config WHERE id = 1")
    suspend fun getShiftConfigSync(): ShiftConfig?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdateConfig(config: ShiftConfig)

    @Query("SELECT * FROM scheduled_alarm ORDER BY hour, minute")
    fun getAlarms(): Flow<List<ScheduledAlarm>>

    @Query("SELECT * FROM scheduled_alarm")
    suspend fun getAlarmsSync(): List<ScheduledAlarm>

    @Insert
    suspend fun insertAlarm(alarm: ScheduledAlarm): Long

    @Update
    suspend fun updateAlarm(alarm: ScheduledAlarm)

    @Delete
    suspend fun deleteAlarm(alarm: ScheduledAlarm)
    
    @Query("SELECT * FROM scheduled_alarm WHERE isEnabled = 1")
    suspend fun getEnabledAlarms(): List<ScheduledAlarm>

    @Query("SELECT * FROM scheduled_alarm WHERE id = :id")
    suspend fun getAlarmById(id: Int): ScheduledAlarm?

    @Query("SELECT * FROM history_entry ORDER BY epochMillis DESC")
    fun getHistory(): Flow<List<HistoryEntry>>

    @Insert
    suspend fun insertHistory(entry: HistoryEntry)
}

@Database(entities = [ShiftConfig::class, ScheduledAlarm::class, HistoryEntry::class], version = 2, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun alarmDao(): AlarmDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                // Se a estrutura não mudou ou usou auto-migration, fica vazio.
                // Isso evita o 'IllegalStateException' de ausência de migração
                // e salva os dados sem jogar fora a base toda.
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "alarm_database"
                )
                // BUG M01 CORRIGIDO: Remover fallbackToDestructiveMigration para
                // não deletar alarmes do usuário em caso de bump na versão.
                // Usando addMigrations com uma migração vazia se a estrutura não mudou.
                .addMigrations(MIGRATION_1_2)
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
