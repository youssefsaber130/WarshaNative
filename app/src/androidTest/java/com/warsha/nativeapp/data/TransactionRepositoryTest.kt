package com.warsha.nativeapp.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TransactionRepositoryTest {
    private lateinit var db: WarshaDatabase
    private lateinit var repo: TransactionRepository
    private lateinit var dao: WarshaDao

    @Before fun createDb() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, WarshaDatabase::class.java)
            .allowMainThreadQueries().build()
        dao = db.dao()
        repo = TransactionRepository(db)
    }

    @After fun closeDb() = db.close()

    @Test fun weightedAverageAndSupplierBalanceRemainConsistent() = runBlocking {
        repo.createMaterial("كرتون", "كيلو")
        repo.createAccount("مورد", "s", "")
        repo.buyMaterial("مورد", "كرتون", 10.0, 1000.0, 500.0, "2026-01-01")
        repo.buyMaterial("مورد", "كرتون", 10.0, 3000.0, 3000.0, "2026-01-02")
        val material = dao.material("كرتون")!!
        assertEquals(20.0, material.quantity, 0.000001)
        assertEquals(200.0, material.unitCost, 0.000001)
        assertEquals(-500.0, dao.account("مورد")!!.balance, 0.000001)

        repo.returnMaterial("مورد", "كرتون", 5.0, 1000.0, "2026-01-03")
        val afterReturn = dao.material("كرتون")!!
        assertEquals(15.0, afterReturn.quantity, 0.000001)
        assertEquals(200.0, afterReturn.unitCost, 0.000001)
        assertEquals(500.0, dao.account("مورد")!!.balance, 0.000001)
    }

    @Test fun manufacturingAndSaleRecordCogsAndReceivable() = runBlocking {
        repo.createMaterial("ورق", "كيلو")
        repo.createProduct("علبة")
        repo.createAccount("عميل", "c", "")
        repo.buyMaterial("", "ورق", 10.0, 1000.0, 1000.0)
        repo.manufacture("علبة", 2.0, mapOf("ورق" to 3.0), 300.0, 100.0, 100.0)
        assertEquals(400.0, dao.product("علبة")!!.unitCost, 0.000001)
        repo.sellProduct("عميل", "علبة", 1.0, 1000.0, 600.0)
        val sale = dao.allOperations().first { it.kind == "sell" }
        assertEquals(400.0, sale.cost, 0.000001)
        assertEquals(400.0, dao.account("عميل")!!.balance, 0.000001)
        repo.accountMovement("عميل", 100.0, "in")
        assertEquals(300.0, dao.account("عميل")!!.balance, 0.000001)
    }

    @Test fun legacyBackupKeepsStockContactsAndOperationHistory() {
        val legacy = """{
          "m":{"كرتون":{"q":12.5,"c":8.25,"u":"كيلو"}},
          "p":{"علبة":{"q":4,"c":15}},
          "d":{"عميل":0},
          "c":{"عميل":{"type":"c","phone":"0100"}},
          "ops":[{"k":"sell","date":"2026-02-03","n":"علبة","who":"عميل","q":1,"t":30,"paid":20,"cost":15,"v":10}]
        }"""
        val snapshot = LegacyJson.parse(legacy)
        assertEquals(12.5, snapshot.materials.single().quantity, 0.000001)
        assertEquals(8.25, snapshot.materials.single().unitCost, 0.000001)
        assertEquals("كيلو", snapshot.materials.single().unit)
        assertEquals("0100", snapshot.accounts.single().phone)
        assertEquals("c", snapshot.accounts.single().type)
        assertEquals("sell", snapshot.operations.single().kind)
        assertEquals(10.0, snapshot.operations.single().balanceDelta, 0.000001)
    }

    @Test fun openingBalancesAndCashSaleUseOriginalSigns() = runBlocking {
        repo.createProduct("علبة")
        repo.createMaterial("ورق", "كيلو")
        repo.createAccount("عميل", "c", "")
        repo.createAccount("مورد", "s", "")
        repo.accountMovement("عميل", 500.0, "opening_in", "2026-03-01")
        repo.accountMovement("مورد", 250.0, "opening_out", "2026-03-01")
        assertEquals(500.0, dao.account("عميل")!!.balance, 0.000001)
        assertEquals(-250.0, dao.account("مورد")!!.balance, 0.000001)
        repo.buyMaterial("", "ورق", 2.0, 20.0, 20.0, "2026-03-02")
        repo.manufacture("علبة", 2.0, mapOf("ورق" to 2.0), 0.0, 0.0, 0.0, "2026-03-02")
        repo.sellProduct("", "علبة", 1.0, 100.0, 100.0, "2026-03-03")
        assertEquals(1.0, dao.product("علبة")!!.quantity, 0.000001)
        assertEquals(500.0, dao.account("عميل")!!.balance, 0.000001)
    }

    @Test fun nativeBackupRoundTripRestoresAllCoreTables() = runBlocking {
        repo.createMaterial("ورق", "كيلو")
        repo.createProduct("علبة")
        repo.createAccount("مورد", "s", "0123")
        repo.buyMaterial("مورد", "ورق", 5.0, 250.0, 100.0, "2026-04-01")
        val json = BackupJson.export(dao)
        val snapshot = LegacyJson.parse(json)
        BackupJson.restore(db, snapshot)
        assertEquals(5.0, dao.material("ورق")!!.quantity, 0.000001)
        assertEquals(50.0, dao.material("ورق")!!.unitCost, 0.000001)
        assertEquals(-150.0, dao.account("مورد")!!.balance, 0.000001)
        assertEquals(1, dao.allOperations().size)
    }

    @Test fun explicitResetClearsEveryCoreTableAtomically() = runBlocking {
        repo.createMaterial("ورق", "كيلو")
        repo.createProduct("علبة")
        repo.createAccount("عميل", "c", "")
        repo.buyMaterial("", "ورق", 1.0, 10.0, 10.0)
        BackupJson.clearAll(db)
        assertTrue(dao.allMaterials().isEmpty())
        assertTrue(dao.allProducts().isEmpty())
        assertTrue(dao.allAccounts().isEmpty())
        assertTrue(dao.allOperations().isEmpty())
        assertTrue(dao.allOperationMaterials().isEmpty())
    }

    @Test fun insufficientStockRollsBackManufacturing() = runBlocking {
        repo.createMaterial("ورق", "كيلو")
        repo.createProduct("علبة")
        repo.buyMaterial("", "ورق", 1.0, 100.0, 100.0)
        val result = runCatching { repo.manufacture("علبة", 1.0, mapOf("ورق" to 2.0), 0.0, 0.0, 0.0) }
        assertTrue(result.isFailure)
        assertEquals(1.0, dao.material("ورق")!!.quantity, 0.000001)
        assertEquals(0.0, dao.product("علبة")!!.quantity, 0.000001)
        assertEquals(1, dao.allOperations().size)
    }
}
