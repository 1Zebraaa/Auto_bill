package com.autobill.app.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(entities = [BillRecordEntity::class], version = 1, exportSchema = false)
abstract class AutoBillDatabase : RoomDatabase() {
    abstract fun billDao(): BillDao
}
