package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        CandleEntity::class,
        PredictionEntity::class,
        SignalEntity::class,
        PaperAccountEntity::class,
        PaperOrderEntity::class,
        PaperPositionEntity::class,
        PaperTradeEntity::class,
        BacktestRunEntity::class,
        EquitySnapshotEntity::class,
        SystemLogEntity::class,
        NotificationEntity::class,
        MacroBriefingEntity::class,
        CustomSymbolEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class ApexDatabase : RoomDatabase() {
    abstract fun dao(): ApexDao

    companion object {
        @Volatile
        private var INSTANCE: ApexDatabase? = null

        fun getInstance(context: Context): ApexDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ApexDatabase::class.java,
                    "apex_trader_ai.db"
                )
                    .fallbackToDestructiveMigration(true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
