package com.warsha.nativeapp.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Reads the legacy `warsha1` JSON structure exported by the original web app.
 * Import is replace-all and must be explicitly confirmed by the user.
 */
object LegacyJson {
    data class Snapshot(
        val materials: List<MaterialEntity>,
        val products: List<ProductEntity>,
        val accounts: List<AccountEntity>,
        val operations: List<OperationEntity>,
        val operationMaterials: List<OperationMaterialEntity> = emptyList()
    )

    fun parse(json: String): Snapshot {
        val root = JSONObject(json)
        require(root.optJSONObject("m") != null && root.optJSONObject("p") != null &&
            root.optJSONObject("d") != null && root.optJSONArray("ops") != null) {
            "الملف لا يحتوي على بنية نسخة تكاليف الصحيحة"
        }
        require(root.optJSONObject("c") == null || root.opt("c") is JSONObject) {
            "بيانات الحسابات داخل النسخة غير صالحة"
        }
        fun stock(key: String): List<Pair<String, DoubleArray>> {
            val obj = root.optJSONObject(key) ?: JSONObject()
            val out = mutableListOf<Pair<String, DoubleArray>>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val name = keys.next()
                require(name.isNotBlank()) { "يوجد صنف باسم فارغ داخل النسخة" }
                val item = obj.optJSONObject(name) ?: error("بيانات الصنف غير صالحة: $name")
                out += name to doubleArrayOf(item.optDouble("q", Double.NaN), item.optDouble("c", Double.NaN))
            }
            return out
        }
        val materials = stock("m").map { (n, v) ->
            val unit = root.optJSONObject("m")?.optJSONObject(n)?.optString("u", "قطعة") ?: "قطعة"
            MaterialEntity(n, v[0], v[1], unit)
        }
        val products = stock("p").map { (n, v) -> ProductEntity(n, v[0], v[1]) }
        val debts = root.optJSONObject("d") ?: JSONObject()
        val contacts = root.optJSONObject("c") ?: JSONObject()
        val accounts = mutableMapOf<String, AccountEntity>()
        val dk = debts.keys()
        while (dk.hasNext()) {
            val n = dk.next()
            require(n.isNotBlank()) { "يوجد حساب باسم فارغ داخل النسخة" }
            val balance = debts.optDouble(n, Double.NaN)
            require(balance.isFinite()) { "رصيد الحساب غير صالح: $n" }
            val c = contacts.optJSONObject(n) ?: JSONObject()
            accounts[n] = AccountEntity(n, c.optString("type", if (balance > 0) "c" else "s"),
                c.optString("phone", ""), balance)
        }
        val ck = contacts.keys()
        while (ck.hasNext()) {
            val n = ck.next()
            require(n.isNotBlank()) { "يوجد حساب باسم فارغ داخل النسخة" }
            if (!accounts.containsKey(n)) {
                val c = contacts.optJSONObject(n) ?: JSONObject()
                accounts[n] = AccountEntity(n, c.optString("type", "c"), c.optString("phone", ""), 0.0)
            }
        }
        val opsArray = root.optJSONArray("ops") ?: JSONArray()
        val ops = (0 until opsArray.length()).map { i ->
            val o = opsArray.getJSONObject(i)
            OperationEntity(
                id = o.optLong("id", i + 1L), kind = o.optString("k"), date = o.optString("date"),
                name = o.optString("n"), accountName = o.optString("who"),
                quantity = o.optDouble("q"), total = o.optDouble("t"),
                paid = if (o.has("paid") && !o.isNull("paid")) o.optDouble("paid") else null,
                cost = o.optDouble("cost"), balanceDelta = o.optDouble("v")
            )
        }
        val usedArray = root.optJSONArray("opMaterials") ?: JSONArray()
        val usedRows = (0 until usedArray.length()).map { i ->
            val row = usedArray.getJSONObject(i)
            OperationMaterialEntity(
                id = row.optLong("id", 0L), operationId = row.optLong("operationId"),
                materialName = row.optString("materialName"), quantity = row.optDouble("quantity"),
                totalCost = row.optDouble("totalCost")
            )
        }
        return Snapshot(materials, products, accounts.values.toList(), ops, usedRows)
    }
}
