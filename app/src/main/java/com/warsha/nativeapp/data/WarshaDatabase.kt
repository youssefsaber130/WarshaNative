package com.warsha.nativeapp.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [MaterialEntity::class, ProductEntity::class, AccountEntity::class,
        OperationEntity::class, OperationMaterialEntity::class],
    version = 1,
    exportSchema = true
)
abstract class WarshaDatabase : RoomDatabase() {
    abstract fun dao(): WarshaDao
    companion object {
        @Volatile private var INSTANCE: WarshaDatabase? = null
        fun get(context: Context): WarshaDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(
                context.applicationContext, WarshaDatabase::class.java, "warsha-native.db"
            ).build().also { INSTANCE = it }
        }
    }
}
