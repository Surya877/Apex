package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.OrderResult
import com.example.data.PaperTradingEngine
import com.example.data.local.ApexDatabase
import com.example.domain.OrderSide
import com.example.domain.OrderType
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    private lateinit var db: ApexDatabase
    private lateinit var engine: PaperTradingEngine

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, ApexDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        engine = PaperTradingEngine(db.dao())
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `app name matches apex trader branding`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Apex Trader", context.getString(R.string.app_name))
    }

    @Test
    fun `paper trading blocks negative balance and tracks realized pnl accurately`() = runTest {
        engine.ensureAccount(100_000.0)

        // Attempt oversized order — must reject safely
        val oversized = engine.placeOrder(
            symbol = "RELIANCE",
            side = OrderSide.BUY,
            orderType = OrderType.MARKET,
            quantity = 500,
            marketPrice = 1_300.0,
            limitPrice = null,
            stopLoss = null,
            targetPrice = null,
            slippageBps = 5.0,
            notifyStopTarget = true
        )
        assertTrue(oversized is OrderResult.Rejected)

        // Valid buy order
        val buy = engine.placeOrder(
            symbol = "RELIANCE",
            side = OrderSide.BUY,
            orderType = OrderType.MARKET,
            quantity = 10,
            marketPrice = 1_300.0,
            limitPrice = null,
            stopLoss = 1_250.0,
            targetPrice = 1_400.0,
            slippageBps = 0.0,
            notifyStopTarget = true
        )
        assertTrue(buy is OrderResult.Success)
        val afterBuy = db.dao().getPaperAccount()!!
        assertTrue(afterBuy.cashBalance < 100_000.0)
        assertTrue(afterBuy.cashBalance > 0.0)

        // Attempt overselling more shares than held — must reject
        val oversell = engine.placeOrder(
            symbol = "RELIANCE",
            side = OrderSide.SELL,
            orderType = OrderType.MARKET,
            quantity = 20,
            marketPrice = 1_350.0,
            limitPrice = null,
            stopLoss = null,
            targetPrice = null,
            slippageBps = 0.0,
            notifyStopTarget = true
        )
        assertTrue(oversell is OrderResult.Rejected)

        // Trigger target price monitor — auto closes position with positive realized P&L
        engine.evaluateMonitors(mapOf("RELIANCE" to 1_420.0), slippageBps = 0.0, notifyStopTarget = true)
        assertEquals(0, db.dao().getPositions().size)
        val afterExit = db.dao().getPaperAccount()!!
        assertTrue("Expected positive realized PnL after hitting target", afterExit.realizedPnl > 0.0)
    }

    @Test
    fun `yahoo live quote parser extracts exact regularMarketPrice and metadata`() {
        val json = """
            {"chart":{"result":[{"meta":{
              "regularMarketPrice":1294.75,
              "chartPreviousClose":1280.50,
              "regularMarketDayHigh":1299.00,
              "regularMarketDayLow":1278.20,
              "regularMarketVolume":4851200,
              "regularMarketTime":1735020000
            }}]}}
        """.trimIndent()
        val quote = com.example.data.market.YahooFinanceClient().parseLiveMeta("RELIANCE", json, latencyMs = 118L)
        assertEquals(1294.75, quote.ltp, 1e-6)
        assertEquals(1280.50, quote.previousClose!!, 1e-6)
        assertEquals(4851200L, quote.volume)
        assertEquals(1735020000L * 1000L, quote.timestampUtc)
    }

    @Test
    fun `upstox batch quote parser maps NSE ISIN instrument keys accurately`() {
        val json = """
            {"status":"success","data":{
              "NSE_EQ:RELIANCE":{
                "instrument_token":"NSE_EQ|INE002A01018",
                "last_price":1291.40,
                "volume":5120300,
                "last_trade_time":1735020100000,
                "ohlc":{"open":1282.0,"high":1295.0,"low":1279.0,"close":1280.25}
              }
            }}
        """.trimIndent()
        val quotes = com.example.data.market.UpstoxLiveClient()
            .parseUpstoxQuotes(json, com.example.core.SymbolRegistry.all, latencyMs = 45L)
        assertEquals(1, quotes.size)
        assertEquals("RELIANCE", quotes.first().symbol)
        assertEquals(1291.40, quotes.first().ltp, 1e-6)
        assertEquals(1280.25, quotes.first().previousClose!!, 1e-6)
    }

    @Test
    fun `broker websocket parser handles single and batch tick envelopes`() {
        val ws = com.example.data.market.BrokerWebSocketClient()
        val single = ws.parseTickPayload("""{"symbol":"TCS","ltp":4210.5,"volume":230000,"ts":1735020200000}""")
        assertEquals(1, single.size)
        assertEquals("TCS", single.first().symbol)
        assertEquals(4210.5, single.first().ltp, 1e-6)

        val batch = ws.parseTickPayload("""{"ticks":[{"symbol":"INFY","ltp":1902.1},{"symbol":"SBIN","last_price":846.8}]}""")
        assertEquals(2, batch.size)
        assertEquals("INFY", batch[0].symbol)
        assertEquals("SBIN", batch[1].symbol)
    }
}
