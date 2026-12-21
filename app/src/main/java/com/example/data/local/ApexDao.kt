package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ApexDao {
    // Candles
    @Query("SELECT * FROM historical_candles WHERE symbol = :symbol AND intervalKey = :intervalKey ORDER BY timestampUtc ASC")
    suspend fun getCandles(symbol: String, intervalKey: String): List<CandleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCandles(candles: List<CandleEntity>)

    @Query("DELETE FROM historical_candles WHERE symbol = :symbol AND intervalKey = :intervalKey AND isSynthetic = :isSynthetic")
    suspend fun clearCandles(symbol: String, intervalKey: String, isSynthetic: Boolean)

    // Predictions ledger (never deletes failed predictions)
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPrediction(entity: PredictionEntity)

    @Query("SELECT * FROM model_predictions ORDER BY generatedAtUtc DESC LIMIT 200")
    fun observePredictions(): Flow<List<PredictionEntity>>

    @Query("SELECT * FROM model_predictions WHERE evaluated = 0 ORDER BY generatedAtUtc ASC")
    suspend fun getPendingPredictions(): List<PredictionEntity>

    @Query("SELECT * FROM model_predictions ORDER BY generatedAtUtc DESC")
    suspend fun getAllPredictions(): List<PredictionEntity>

    @Query(
        "UPDATE model_predictions SET evaluated = 1, actualPrice = :actualPrice, " +
            "actualClass = :actualClass, isCorrect = :isCorrect, evaluatedAtUtc = :evaluatedAtUtc " +
            "WHERE id = :id"
    )
    suspend fun markPredictionEvaluated(
        id: String,
        actualPrice: Double,
        actualClass: String,
        isCorrect: Boolean,
        evaluatedAtUtc: Long
    )

    // Signals
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSignal(signal: SignalEntity)

    @Query("SELECT * FROM trading_signals ORDER BY generatedAtUtc DESC LIMIT 150")
    fun observeSignals(): Flow<List<SignalEntity>>

    @Query("SELECT * FROM trading_signals WHERE symbol = :symbol ORDER BY generatedAtUtc DESC LIMIT 20")
    fun observeSignalsForSymbol(symbol: String): Flow<List<SignalEntity>>

    @Query("SELECT * FROM trading_signals WHERE symbol = :symbol ORDER BY generatedAtUtc DESC LIMIT 1")
    suspend fun getLatestSignalForSymbol(symbol: String): SignalEntity?

    @Query("UPDATE trading_signals SET outcomePrice = :outcomePrice, outcomeClass = :outcomeClass, isCorrect = :isCorrect, validityStatus = :status WHERE id = :id")
    suspend fun updateSignalOutcome(id: String, outcomePrice: Double, outcomeClass: String, isCorrect: Boolean, status: String)

    // Paper account
    @Query("SELECT * FROM paper_accounts WHERE id = 1")
    fun observePaperAccount(): Flow<PaperAccountEntity?>

    @Query("SELECT * FROM paper_accounts WHERE id = 1")
    suspend fun getPaperAccount(): PaperAccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPaperAccount(account: PaperAccountEntity)

    // Paper orders
    @Query("SELECT * FROM paper_orders ORDER BY createdAtUtc DESC LIMIT 100")
    fun observeOrders(): Flow<List<PaperOrderEntity>>

    @Query("SELECT * FROM paper_orders WHERE status = 'PENDING'")
    suspend fun getPendingOrders(): List<PaperOrderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOrder(order: PaperOrderEntity)

    // Paper positions
    @Query("SELECT * FROM paper_positions ORDER BY symbol ASC")
    fun observePositions(): Flow<List<PaperPositionEntity>>

    @Query("SELECT * FROM paper_positions")
    suspend fun getPositions(): List<PaperPositionEntity>

    @Query("SELECT * FROM paper_positions WHERE symbol = :symbol")
    suspend fun getPosition(symbol: String): PaperPositionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPosition(position: PaperPositionEntity)

    @Query("DELETE FROM paper_positions WHERE symbol = :symbol")
    suspend fun deletePosition(symbol: String)

    // Paper trades (closed)
    @Query("SELECT * FROM paper_trades ORDER BY closedAtUtc DESC LIMIT 100")
    fun observeTrades(): Flow<List<PaperTradeEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrade(trade: PaperTradeEntity)

    // Equity curve snapshots
    @Query("SELECT * FROM equity_snapshots ORDER BY timestampUtc ASC")
    fun observeEquitySnapshots(): Flow<List<EquitySnapshotEntity>>

    @Insert
    suspend fun insertEquitySnapshot(snapshot: EquitySnapshotEntity)

    // Backtest runs
    @Query("SELECT * FROM backtest_runs ORDER BY executedAtUtc DESC LIMIT 30")
    fun observeBacktestRuns(): Flow<List<BacktestRunEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBacktestRun(run: BacktestRunEntity)

    // System logs
    @Query("SELECT * FROM system_logs ORDER BY timestampUtc DESC LIMIT 100")
    fun observeLogs(): Flow<List<SystemLogEntity>>

    @Insert
    suspend fun insertLog(log: SystemLogEntity)

    // Notifications
    @Query("SELECT * FROM app_notifications ORDER BY timestampUtc DESC LIMIT 60")
    fun observeNotifications(): Flow<List<NotificationEntity>>

    @Insert
    suspend fun insertNotification(notification: NotificationEntity)

    @Query("UPDATE app_notifications SET isRead = 1")
    suspend fun markAllNotificationsRead()

    // Reset paper account
    @Query("DELETE FROM paper_orders")
    suspend fun clearOrders()

    @Query("DELETE FROM paper_positions")
    suspend fun clearPositions()

    @Query("DELETE FROM paper_trades")
    suspend fun clearTrades()

    @Query("DELETE FROM equity_snapshots")
    suspend fun clearEquitySnapshots()

    // Macro briefings history
    @Query("SELECT * FROM macro_briefings ORDER BY generatedAtUtc DESC LIMIT 30")
    fun observeMacroBriefings(): Flow<List<MacroBriefingEntity>>

    @Query("SELECT * FROM macro_briefings ORDER BY generatedAtUtc DESC LIMIT 1")
    suspend fun getLatestMacroBriefing(): MacroBriefingEntity?

    @Insert
    suspend fun insertMacroBriefing(entity: MacroBriefingEntity)

    // Custom user symbols
    @Query("SELECT * FROM custom_symbols ORDER BY addedAtUtc ASC")
    fun observeCustomSymbols(): Flow<List<CustomSymbolEntity>>

    @Query("SELECT * FROM custom_symbols ORDER BY addedAtUtc ASC")
    suspend fun getCustomSymbols(): List<CustomSymbolEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCustomSymbol(entity: CustomSymbolEntity)

    @Query("DELETE FROM custom_symbols WHERE symbol = :symbol")
    suspend fun deleteCustomSymbol(symbol: String)
}

