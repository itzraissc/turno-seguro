package com.example.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "shift_config")
data class ShiftConfig(
    @PrimaryKey
    val id: Int = 1,
    val referenceStartEpochMillis: Long,
    val workHours: Int = 12,
    val restHours: Int = 36,
    val isShiftSyncEnabled: Boolean = true
)

@Entity(tableName = "scheduled_alarm")
data class ScheduledAlarm(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val hour: Int,
    val minute: Int,
    val isEnabled: Boolean = true,
    val label: String = ""
)

@Entity(tableName = "history_entry")
data class HistoryEntry(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val epochMillis: Long = System.currentTimeMillis(),
    val description: String
)
