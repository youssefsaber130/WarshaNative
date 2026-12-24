package com.warsha.nativeapp.data

import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject

/** Legacy-compatible, manually portable JSON backup. */
object BackupJson {
    suspend fun export(dao: WarshaDao): String {
        val materials = JSONObject()
        dao.allMaterials().forEach {
            materials.put(it.name, JSONObject().put("q", it.quantity).put("c", it.unitCost).put("u", it.unit))
        }
        val products = JSONObject()
        dao.allProducts().forEach {
            products.put(it.name, JSONObject().put("q", it.quantity).put("c", it.unitCost))
        }
        val debts = JSONObject()
        val contacts = JSONObject()
        dao.allAccounts().forEach {
            debts.put(it.name, it.balance)
            contacts.put(it.name, JSONObject().put("type", it.type).put("phone", it.phone))
        }
        val operations = JSONArray()
        dao.allOperations().sortedBy { it.id }.forEach {
            val row = JSONObject()
                .put("id", it.id).put("k", it.kind).put("date", it.date).put("n", it.name)
                .put("who", it.accountName).put("q", it.quantity).put("t", it.total)
                .put("cost", it.cost).put("v", it.balanceDelta)
            if (it.paid != null) row.put("paid", it.paid)
            operations.put(row)
        }
        val usedRows = JSONArray()
        dao.allOperationMaterials().forEach { row ->
            usedRows.put(JSONObject().put("id", row.id).put("operationId", row.operationId)
                .put("materialName", row.materialName).put("quantity", row.quantity).put("totalCost", row.totalCost))
        }
        return JSONObject()
            .put("backupFormat", "warsha-native")
            .put("backupVersion", 1)
            .put("createdAt", System.currentTimeMillis())
            .put("m", materials).put("p", products).put("d", debts)
            .put("c", contacts).put("ops", operations).put("opMaterials", usedRows).toString(2)
    }

    /** Explicit destructive reset, matching the original app's password-reset behavior. */
    suspend fun clearAll(db: WarshaDatabase) {
        val dao = db.dao()
        db.withTransaction {
            dao.clearOperationMaterials()
            dao.clearOperations()
            dao.clearMaterials()
            dao.clearProducts()
            dao.clearAccounts()
        }
    }

    /** Replace-all restore is atomic: SQLite rolls the entire transaction back on any error. */
    suspend fun restore(db: WarshaDatabase, snapshot: LegacyJson.Snapshot) {
        require(snapshot.materials.all { it.name.isNotBlank() && it.quantity.isFinite() && it.quantity >= 0 && it.unitCost.isFinite() && it.unitCost >= 0 })
        require(snapshot.products.all { it.name.isNotBlank() && it.quantity.isFinite() && it.quantity >= 0 && it.unitCost.isFinite() && it.unitCost >= 0 })
        require(snapshot.accounts.all { it.name.isNotBlank() && it.balance.isFinite() && it.type in setOf("c", "s") })
        val operationIds = snapshot.operations.map { it.id }
        require(operationIds.all { it > 0 } && operationIds.distinct().size == operationIds.size) { "معرفات العمليات في النسخة غير صالحة" }
        require(snapshot.operations.all {
            it.kind in setOf("buy", "ret", "make", "sell", "exp", "debt") &&
            runCatching { java.time.LocalDate.parse(it.date) }.isSuccess &&
            it.quantity.isFinite() && it.quantity >= 0 && it.total.isFinite() && it.total >= 0 &&
            it.cost.isFinite() && it.cost >= 0 && it.balanceDelta.isFinite() &&
            (it.paid == null || (it.paid.isFinite() && it.paid >= 0 && it.paid <= it.total))
        }) { "بعض العمليات داخل النسخة غير صالحة" }
        require(snapshot.operationMaterials.all {
            it.operationId in operationIds && it.materialName.isNotBlank() &&
            it.quantity.isFinite() && it.quantity > 0 && it.totalCost.isFinite() && it.totalCost >= 0
        }) { "تفاصيل خامات التصنيع في النسخة غير صالحة" }
        val dao = db.dao()
        db.withTransaction {
            dao.clearOperationMaterials()
            dao.clearOperations()
            dao.clearMaterials()
            dao.clearProducts()
            dao.clearAccounts()
            snapshot.materials.forEach { dao.putMaterial(it) }
            snapshot.products.forEach { dao.putProduct(it) }
            snapshot.accounts.forEach { dao.putAccount(it) }
            snapshot.operations.forEach { dao.putOperation(it) }
            if (snapshot.operationMaterials.isNotEmpty()) dao.addOperationMaterials(snapshot.operationMaterials.map { it.copy(id = 0) })
        }
    }
}
