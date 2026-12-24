package com.warsha.nativeapp.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface WarshaDao {
    @Query("SELECT * FROM materials ORDER BY name") fun materials(): Flow<List<MaterialEntity>>
    @Query("SELECT * FROM products ORDER BY name") fun products(): Flow<List<ProductEntity>>
    @Query("SELECT * FROM accounts ORDER BY name") fun accounts(): Flow<List<AccountEntity>>
    @Query("SELECT * FROM operations ORDER BY id DESC LIMIT 100") fun recentOperations(): Flow<List<OperationEntity>>
    @Query("SELECT * FROM operations ORDER BY id DESC") fun allOperationsFlow(): Flow<List<OperationEntity>>
    @Query("SELECT * FROM operations") suspend fun allOperations(): List<OperationEntity>
    @Query("SELECT * FROM operation_materials") suspend fun allOperationMaterials(): List<OperationMaterialEntity>
    @Query("SELECT * FROM materials") suspend fun allMaterials(): List<MaterialEntity>
    @Query("SELECT * FROM products") suspend fun allProducts(): List<ProductEntity>
    @Query("SELECT * FROM accounts") suspend fun allAccounts(): List<AccountEntity>
    @Query("SELECT * FROM materials WHERE name = :name LIMIT 1") suspend fun material(name: String): MaterialEntity?
    @Query("SELECT * FROM products WHERE name = :name LIMIT 1") suspend fun product(name: String): ProductEntity?
    @Query("SELECT * FROM accounts WHERE name = :name LIMIT 1") suspend fun account(name: String): AccountEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putMaterial(item: MaterialEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putProduct(item: ProductEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putAccount(item: AccountEntity)
    @Insert suspend fun addOperation(item: OperationEntity): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putOperation(item: OperationEntity): Long
    @Insert suspend fun addOperationMaterials(items: List<OperationMaterialEntity>)
    @Query("UPDATE materials SET quantity = :quantity, unitCost = :cost WHERE name = :name")
    suspend fun updateMaterialStock(name: String, quantity: Double, cost: Double)
    @Query("UPDATE products SET quantity = :quantity, unitCost = :cost WHERE name = :name")
    suspend fun updateProductStock(name: String, quantity: Double, cost: Double)
    @Query("UPDATE accounts SET balance = balance + :delta WHERE name = :name")
    suspend fun changeBalance(name: String, delta: Double)
    @Query("DELETE FROM materials") suspend fun clearMaterials()
    @Query("DELETE FROM products") suspend fun clearProducts()
    @Query("DELETE FROM accounts") suspend fun clearAccounts()
    @Query("DELETE FROM operations") suspend fun clearOperations()
    @Query("DELETE FROM operation_materials") suspend fun clearOperationMaterials()
}
