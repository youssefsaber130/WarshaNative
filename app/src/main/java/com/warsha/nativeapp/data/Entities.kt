package com.warsha.nativeapp.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "materials")
data class MaterialEntity(
    @PrimaryKey val name: String,
    val quantity: Double = 0.0,
    val unitCost: Double = 0.0,
    val unit: String = "قطعة"
)

@Entity(tableName = "products")
data class ProductEntity(
    @PrimaryKey val name: String,
    val quantity: Double = 0.0,
    val unitCost: Double = 0.0
)

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey val name: String,
    val type: String,
    val phone: String = "",
    val balance: Double = 0.0
)

@Entity(tableName = "operations")
data class OperationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String,
    val date: String,
    val name: String,
    val accountName: String = "",
    val quantity: Double = 0.0,
    val total: Double = 0.0,
    val paid: Double? = null,
    val cost: Double = 0.0,
    val balanceDelta: Double = 0.0
)

@Entity(tableName = "operation_materials")
data class OperationMaterialEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val operationId: Long,
    val materialName: String,
    val quantity: Double,
    val totalCost: Double
)
