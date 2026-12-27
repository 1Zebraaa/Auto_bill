package com.autobill.app.data

import androidx.room.withTransaction
import com.autobill.app.notification.ParsedNotificationEvent
import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.math.abs

private val walletChannels = setOf(BillChannel.WECHAT, BillChannel.ALIPAY)
private val walletMerchant = Regex("支付宝|财付通|微信|网联")

class BillRepository(private val database: AutoBillDatabase) {
    private val dao = database.billDao()
    val records = dao.observeAll()

    fun observeById(id: Long) = dao.observeById(id)
    suspend fun getById(id: Long) = dao.getById(id)
    suspend fun getInRange(startMillis: Long, endMillis: Long) = dao.getInRange(startMillis, endMillis)
    suspend fun insert(record: BillRecordEntity) = dao.insert(record)
    suspend fun update(record: BillRecordEntity) = dao.update(record)
    suspend fun deleteById(id: Long) = dao.deleteById(id)

    suspend fun recordFromNotification(
        parsed: ParsedNotificationEvent,
        postTimeMillis: Long,
        notifKey: String
    ): BillRecordEntity? = database.withTransaction {
        // 同一通知槽位可用于多次支付，不能只按 key 或相近金额去重。
        val identity = "$notifKey|$postTimeMillis|${parsed.channel}|${parsed.direction}|${parsed.amountCents}"
        val hash = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray())
            .joinToString("") { "%02x".format(it) }
        if (dao.hasNotification(hash)) return@withTransaction null

        val now = System.currentTimeMillis()
        val nearby = dao.findAcrossChannels(
            parsed.amountCents, parsed.direction.name, postTimeMillis - 120_000L, postTimeMillis + 120_000L
        )
        if (parsed.channel == BillChannel.CMB && nearby.any { it.channelEnum in walletChannels }) {
            return@withTransaction null
        }
        if (parsed.channel in walletChannels) {
            val bank = nearby.filter {
                it.channelEnum == BillChannel.CMB && walletMerchant.containsMatchIn(it.merchant)
            }.minByOrNull { abs(it.txnTimeMillis - postTimeMillis) }
            if (bank != null) {
                dao.update(bank.copy(channel = parsed.channel.name, notifKeyHash = hash, updatedAtMillis = now))
                return@withTransaction null
            }
        }
        val record = BillRecordEntity(
            uuid = UUID.randomUUID().toString(),
            channel = parsed.channel.name,
            direction = parsed.direction.name,
            amountCents = parsed.amountCents,
            merchant = parsed.merchantHint,
            status = BillStatus.PENDING.name,
            txnTimeMillis = postTimeMillis,
            timeSource = TimeSource.NOTIFICATION_POSTED.name,
            notificationPostedMillis = postTimeMillis,
            notifKeyHash = hash,
            sourceFlags = "NOTIFICATION",
            createdAtMillis = now,
            updatedAtMillis = now
        )
        record.copy(id = dao.insert(record))
    }

    suspend fun applyQuickReplyPurpose(recordId: Long, purpose: String): BillRecordEntity? {
        val value = purpose.trim()
        if (value.isEmpty()) return null
        return database.withTransaction {
            val record = dao.getById(recordId) ?: return@withTransaction null
            if (record.statusEnum == BillStatus.IGNORED) return@withTransaction null
            val updated = record.copy(
                purpose = value,
                status = BillStatus.COMPLETED.name,
                sourceFlags = record.sourceFlags.withSource("REMOTE_INPUT"),
                updatedAtMillis = System.currentTimeMillis()
            )
            dao.updatePurpose(recordId, value, updated.status, updated.sourceFlags, updated.updatedAtMillis)
            updated
        }
    }

    suspend fun markIgnored(recordId: Long) = changeStatus(recordId, BillStatus.IGNORED)
    suspend fun restoreToPending(recordId: Long) = changeStatus(recordId, BillStatus.PENDING)

    private suspend fun changeStatus(recordId: Long, status: BillStatus) = database.withTransaction {
        val record = dao.getById(recordId) ?: return@withTransaction
        dao.update(record.copy(status = status.name, updatedAtMillis = System.currentTimeMillis()))
    }

    suspend fun saveManualRecord(
        channel: BillChannel = BillChannel.MANUAL,
        direction: BillDirection = BillDirection.EXPENSE,
        amountCents: Long,
        merchant: String = "",
        purpose: String = "",
        txnTimeMillis: Long = System.currentTimeMillis(),
        recordId: Long? = null,
        status: BillStatus = statusFor(purpose),
        platformTxnId: String? = null,
        timeSource: TimeSource = TimeSource.TRANSACTION_ACTUAL
    ): BillRecordEntity = database.withTransaction {
        val old = recordId?.let { requireNotNull(dao.getById(it)) }
        val now = System.currentTimeMillis()
        val record = BillRecordEntity(
            id = old?.id ?: 0,
            uuid = old?.uuid ?: UUID.randomUUID().toString(),
            channel = channel.name,
            direction = direction.name,
            amountCents = amountCents,
            currency = old?.currency ?: "CNY",
            merchant = merchant.trim(),
            purpose = purpose.trim(),
            status = status.name,
            txnTimeMillis = txnTimeMillis,
            timeSource = timeSource.name,
            notificationPostedMillis = old?.notificationPostedMillis,
            importedMillis = old?.importedMillis,
            platformTxnId = platformTxnId ?: old?.platformTxnId,
            notifKeyHash = old?.notifKeyHash,
            ocrAmountCents = old?.ocrAmountCents,
            ocrConflictNote = old?.ocrConflictNote?.takeIf { old.ocrAmountCents != amountCents },
            relatedRecordId = old?.relatedRecordId,
            sourceFlags = old?.sourceFlags.orEmpty().withSource("MANUAL"),
            createdAtMillis = old?.createdAtMillis ?: now,
            updatedAtMillis = now
        )
        save(record)
    }

    suspend fun saveOrMergeOcrReceipt(
        channel: BillChannel,
        direction: BillDirection,
        amountCents: Long?,
        merchant: String = "",
        purpose: String = "",
        txnTimeMillis: Long? = null,
        platformTxnId: String? = null,
        recordId: Long? = null,
        importedMillis: Long = System.currentTimeMillis(),
        status: BillStatus = statusFor(purpose)
    ): BillRecordEntity = database.withTransaction {
        val txnId = platformTxnId?.trim()?.takeIf { it.isNotEmpty() }
        val old = recordId?.let { requireNotNull(dao.getById(it)) }
            ?: txnId?.let { dao.findByPlatformTxnId(it) }
            ?: if (txnTimeMillis != null && amountCents != null) {
                dao.findInWindow(
                    channel.name, amountCents, direction.name,
                    txnTimeMillis - 120_000L, txnTimeMillis + 120_000L
                ).filter {
                    it.platformTxnId == null && it.notificationPostedMillis != null &&
                        it.statusEnum != BillStatus.IGNORED
                }.singleOrNull()
            } else null

        val now = System.currentTimeMillis()
        if (old == null) {
            return@withTransaction save(
                BillRecordEntity(
                    uuid = UUID.randomUUID().toString(),
                    channel = channel.name,
                    direction = direction.name,
                    amountCents = requireNotNull(amountCents),
                    merchant = merchant.trim(),
                    purpose = purpose.trim(),
                    status = status.name,
                    txnTimeMillis = txnTimeMillis ?: importedMillis,
                    timeSource = if (txnTimeMillis == null) TimeSource.IMPORT_TIME.name
                        else TimeSource.TRANSACTION_ACTUAL.name,
                    importedMillis = importedMillis,
                    platformTxnId = txnId,
                    ocrAmountCents = amountCents,
                    sourceFlags = "OCR",
                    createdAtMillis = now,
                    updatedAtMillis = now
                )
            )
        }

        val mergedPurpose = old.purpose.ifBlank { purpose.trim() }
        val ocrAmount = amountCents ?: old.ocrAmountCents
        val conflict = ocrAmount != null && ocrAmount != old.amountCents
        val mergedStatus = when {
            old.statusEnum == BillStatus.IGNORED -> BillStatus.IGNORED
            mergedPurpose.isNotBlank() -> BillStatus.COMPLETED
            old.statusEnum == BillStatus.CANDIDATE -> status
            else -> old.statusEnum
        }
        save(
            old.copy(
                merchant = old.merchant.ifBlank { merchant.trim() },
                purpose = mergedPurpose,
                status = mergedStatus.name,
                txnTimeMillis = txnTimeMillis ?: old.txnTimeMillis,
                timeSource = if (txnTimeMillis != null) TimeSource.TRANSACTION_ACTUAL.name else old.timeSource,
                importedMillis = importedMillis,
                platformTxnId = old.platformTxnId ?: txnId,
                ocrAmountCents = ocrAmount,
                ocrConflictNote = if (conflict) "截图金额与原账单不一致，已保留原金额" else null,
                sourceFlags = old.sourceFlags.withSource("OCR"),
                updatedAtMillis = now
            )
        )
    }

    suspend fun getYesterdaySummary(): BillSummaryStats {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val start = today.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = today.atStartOfDay(zone).toInstant().toEpochMilli()
        return computeSummary(dao.getInRange(start, end))
    }

    private suspend fun save(record: BillRecordEntity): BillRecordEntity {
        if (record.id == 0L) return record.copy(id = dao.insert(record))
        dao.update(record)
        return record
    }
}

private fun statusFor(purpose: String) =
    if (purpose.isBlank()) BillStatus.PENDING else BillStatus.COMPLETED

private fun String.withSource(source: String): String =
    (split(',') + source).filter { it.isNotEmpty() }.distinct().joinToString(",")
