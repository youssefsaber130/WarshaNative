package com.warsha.nativeapp.data

import androidx.room.withTransaction
import java.time.LocalDate

/** Business rules ported from the original Takaleef workflow. */
class TransactionRepository(private val db: WarshaDatabase) {
    private val dao = db.dao()
    private fun validateDate(date: String) {
        require(runCatching { LocalDate.parse(date) }.isSuccess) { "أدخل التاريخ بصيغة YYYY-MM-DD" }
    }

    suspend fun createMaterial(name: String, unit: String) {
        val clean = name.trim(); require(clean.isNotEmpty()) { "أدخل اسم الخامة" }
        require(dao.material(clean) == null) { "هذا الصنف مسجل بالفعل" }
        dao.putMaterial(MaterialEntity(clean, unit = unit.trim().ifBlank { "قطعة" }))
    }
    suspend fun createProduct(name: String) {
        val clean = name.trim(); require(clean.isNotEmpty()) { "أدخل اسم المنتج" }
        require(dao.product(clean) == null) { "هذا المنتج مسجل بالفعل" }
        dao.putProduct(ProductEntity(clean))
    }
    suspend fun createAccount(name: String, type: String, phone: String) {
        val clean = name.trim(); require(clean.isNotEmpty()) { "أدخل اسم الحساب" }
        require(type == "c" || type == "s")
        require(dao.account(clean) == null) { "هذا الحساب مسجل بالفعل" }
        dao.putAccount(AccountEntity(clean, type, phone.trim()))
    }

    suspend fun buyMaterial(account: String, material: String, quantity: Double, total: Double, paid: Double, date: String = LocalDate.now().toString()) = db.withTransaction {
        validateDate(date)
        require(quantity.isFinite() && quantity > 0 && total.isFinite() && total > 0 && paid.isFinite() && paid in 0.0..total)
        require(paid == total || account.isNotBlank()) { "اختر المورد لتسجيل المبلغ المتبقي" }
        val item = dao.material(material) ?: error("الخامة غير موجودة")
        if (account.isNotBlank()) {
            val supplier = dao.account(account) ?: error("حساب المورد غير موجود")
            require(supplier.type == "s") { "اختر حساب مورد" }
        }
        val nextQty = item.quantity + quantity
        val nextCost = (item.quantity * item.unitCost + total) / nextQty
        require(nextQty.isFinite() && nextCost.isFinite()) { "رصيد الخامة أو متوسط تكلفتها تجاوز النطاق المسموح" }
        dao.updateMaterialStock(material, nextQty, nextCost)
        val delta = -(total - paid)
        if (account.isNotBlank()) dao.changeBalance(account, delta)
        dao.addOperation(OperationEntity(kind="buy", date=date, name=material, accountName=account, quantity=quantity, total=total, paid=paid, balanceDelta=delta))
    }

    suspend fun returnMaterial(account: String, material: String, quantity: Double, value: Double, date: String = LocalDate.now().toString()) = db.withTransaction {
        validateDate(date)
        require(account.isNotBlank() && quantity.isFinite() && quantity > 0 && value.isFinite() && value > 0)
        val supplier = dao.account(account) ?: error("حساب المورد غير موجود")
        require(supplier.type == "s") { "اختر حساب مورد" }
        val item = dao.material(material) ?: error("الخامة غير موجودة")
        require(item.quantity >= quantity) { "الكمية غير متوفرة في المخزن" }
        val nextQty = item.quantity - quantity
        val nextCost = if (nextQty > 0) ((item.quantity * item.unitCost - value).coerceAtLeast(0.0) / nextQty) else item.unitCost
        dao.updateMaterialStock(material, nextQty, nextCost)
        dao.changeBalance(account, value)
        dao.addOperation(OperationEntity(kind="ret", date=date, name=material, accountName=account, quantity=quantity, total=value, balanceDelta=value))
    }

    suspend fun manufacture(product: String, quantity: Double, used: Map<String, Double>, labor: Double, utilities: Double, other: Double, date: String = LocalDate.now().toString()) = db.withTransaction {
        validateDate(date)
        require(quantity.isFinite() && quantity > 0 && used.isNotEmpty()) { "أدخل كمية الإنتاج والخامات المستخدمة" }
        require(labor.isFinite() && utilities.isFinite() && other.isFinite() && labor >= 0 && utilities >= 0 && other >= 0) { "التكاليف لا يمكن أن تكون سالبة" }
        var materialCost = 0.0
        val rows = mutableListOf<OperationMaterialEntity>()
        used.forEach { (name, amount) ->
            require(amount.isFinite() && amount > 0)
            val item = dao.material(name) ?: error("الخامة غير موجودة: $name")
            require(item.quantity + 1e-9 >= amount) { "الكمية المتاحة من الخامة لا تكفي: $name" }
            val cost = amount * item.unitCost
            materialCost += cost
            rows += OperationMaterialEntity(operationId=0, materialName=name, quantity=amount, totalCost=cost)
            dao.updateMaterialStock(name, (item.quantity - amount).coerceAtLeast(0.0), item.unitCost)
        }
        val totalCost = materialCost + labor + utilities + other
        require(totalCost.isFinite()) { "إجمالي تكلفة الإنتاج غير صالح" }
        val p = dao.product(product) ?: error("المنتج غير موجود")
        val nextQty = p.quantity + quantity
        val unitCost = (p.quantity * p.unitCost + totalCost) / nextQty
        require(nextQty.isFinite() && unitCost.isFinite()) { "رصيد المنتج أو متوسط تكلفته تجاوز النطاق المسموح" }
        dao.updateProductStock(product, nextQty, unitCost)
        val opId = dao.addOperation(OperationEntity(kind="make", date=date, name=product, quantity=quantity, total=totalCost, cost=totalCost))
        if (rows.isNotEmpty()) dao.addOperationMaterials(rows.map { it.copy(operationId=opId) })
    }

    suspend fun sellProduct(account: String, product: String, quantity: Double, total: Double, received: Double, date: String = LocalDate.now().toString()) = db.withTransaction {
        validateDate(date)
        require(quantity.isFinite() && quantity > 0 && total.isFinite() && total > 0 && received.isFinite() && received in 0.0..total)
        require(received == total || account.isNotBlank()) { "اختر العميل لتسجيل المبلغ المتبقي" }
        val item = dao.product(product) ?: error("المنتج غير موجود")
        if (account.isNotBlank()) {
            val customer = dao.account(account) ?: error("حساب العميل غير موجود")
            require(customer.type == "c") { "اختر حساب عميل" }
        }
        require(item.quantity >= quantity) { "الكمية غير متوفرة في المخزن" }
        val cost = quantity * item.unitCost
        require(cost.isFinite()) { "تكلفة البضاعة المباعة غير صالحة" }
        dao.updateProductStock(product, item.quantity - quantity, item.unitCost)
        val delta = total - received
        if (account.isNotBlank()) dao.changeBalance(account, delta)
        dao.addOperation(OperationEntity(kind="sell", date=date, name=product, accountName=account, quantity=quantity, total=total, paid=received, cost=cost, balanceDelta=delta))
    }

    suspend fun expense(title: String, amount: Double, date: String = LocalDate.now().toString()) {
        validateDate(date)
        require(title.isNotBlank() && amount.isFinite() && amount > 0)
        dao.addOperation(OperationEntity(kind="exp", date=date, name=title.trim(), total=amount))
    }

    /** in = collect from customer; out = pay supplier; opening receivable/payable adjust balances. */
    suspend fun accountMovement(account: String, amount: Double, action: String, date: String = LocalDate.now().toString()) = db.withTransaction {
        validateDate(date)
        require(account.isNotBlank() && amount.isFinite() && amount > 0)
        val a = dao.account(account) ?: error("الحساب غير موجود")
        val delta = when(action) {
            "in" -> -amount
            "out" -> amount
            "opening_in" -> amount
            "opening_out" -> -amount
            else -> error("نوع الحركة غير صحيح")
        }
        if (action == "in") require(a.type == "c") { "اختر حساب عميل للتحصيل" }
        if (action == "out") require(a.type == "s") { "اختر حساب مورد للسداد" }
        dao.changeBalance(account, delta)
        val actionLabel = when(action) { "in" -> "تحصيل مبلغ"; "out" -> "سداد مبلغ"; "opening_in" -> "رصيد افتتاحي لنا"; else -> "رصيد افتتاحي علينا" }
        dao.addOperation(OperationEntity(kind="debt", date=date, name=actionLabel, accountName=account, total=amount, paid=amount, balanceDelta=delta))
    }
}
