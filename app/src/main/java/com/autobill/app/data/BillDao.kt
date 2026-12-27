package com.autobill.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BillDao {
    @Query("SELECT * FROM bill_records ORDER BY txnTimeMillis DESC, id DESC")
    fun observeAll(): Flow<List<BillRecordEntity>>

    @Query("SELECT * FROM bill_records WHERE id = :id")
    fun observeById(id: Long): Flow<BillRecordEntity?>

    @Query("SELECT * FROM bill_records WHERE id = :id")
    suspend fun getById(id: Long): BillRecordEntity?

    @Query("""
        SELECT * FROM bill_records
        WHERE txnTimeMillis >= :startMillis AND txnTimeMillis < :endMillis
        ORDER BY txnTimeMillis DESC, id DESC
    """)
    suspend fun getInRange(startMillis: Long, endMillis: Long): List<BillRecordEntity>

    @Query("SELECT * FROM bill_records WHERE platformTxnId = :platformTxnId LIMIT 1")
    suspend fun findByPlatformTxnId(platformTxnId: String): BillRecordEntity?

    @Query("""
        SELECT * FROM bill_records
        WHERE channel = :channel AND amountCents = :amountCents AND direction = :direction
          AND txnTimeMillis BETWEEN :startMillis AND :endMillis
        ORDER BY txnTimeMillis DESC, id DESC
    """)
    suspend fun findInWindow(
        channel: String,
        amountCents: Long,
        direction: String,
        startMillis: Long,
        endMillis: Long
    ): List<BillRecordEntity>

    @Query("""
        SELECT * FROM bill_records
        WHERE amountCents = :amountCents AND direction = :direction AND status != 'IGNORED'
          AND txnTimeMillis BETWEEN :startMillis AND :endMillis
        ORDER BY txnTimeMillis DESC, id DESC
    """)
    suspend fun findAcrossChannels(
        amountCents: Long,
        direction: String,
        startMillis: Long,
        endMillis: Long
    ): List<BillRecordEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM bill_records WHERE notifKeyHash = :hash)")
    suspend fun hasNotification(hash: String): Boolean

    @Insert
    suspend fun insert(record: BillRecordEntity): Long

    @Update
    suspend fun update(record: BillRecordEntity)

    @Query("DELETE FROM bill_records WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("""
        UPDATE bill_records
        SET purpose = :purpose, status = :status, sourceFlags = :sourceFlags, updatedAtMillis = :updatedAt
        WHERE id = :id
    """)
    suspend fun updatePurpose(id: Long, purpose: String, status: String, sourceFlags: String, updatedAt: Long)
}
