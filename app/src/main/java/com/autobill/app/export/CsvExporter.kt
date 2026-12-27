package com.autobill.app.export

import com.autobill.app.data.BillRecordEntity
import com.autobill.app.data.BillSummaryStats
import com.autobill.app.data.computeSummary
import com.autobill.app.data.formatYuan
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object CsvExporter {
    private const val HEADER = "uuid,date,time,time_source,channel,direction,amount_yuan,amount_cents," +
        "currency,merchant,purpose,status,platform_txn_id,ocr_conflict,source_flags,notification_posted_at,updated_at"
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm:ss")

    fun exportToOutputStream(records: List<BillRecordEntity>, outputStream: OutputStream): BillSummaryStats {
        val zone = ZoneId.systemDefault()
        val timestamp = DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(zone)
        val writer = outputStream.bufferedWriter(Charsets.UTF_8)
        writer.write("\uFEFF$HEADER\r\n")
        for (record in records) {
            val transaction = Instant.ofEpochMilli(record.txnTimeMillis).atZone(zone)
            val row = listOf(
                record.uuid,
                transaction.toLocalDate().toString(),
                transaction.format(timeFormat),
                record.timeSource,
                record.channel,
                record.direction,
                formatYuan(record.amountCents),
                record.amountCents.toString(),
                record.currency,
                record.merchant,
                record.purpose,
                record.status,
                record.platformTxnId.orEmpty(),
                record.ocrConflictNote.orEmpty(),
                record.sourceFlags,
                record.notificationPostedMillis?.let { timestamp.format(Instant.ofEpochMilli(it)) }.orEmpty(),
                timestamp.format(Instant.ofEpochMilli(record.updatedAtMillis))
            )
            writer.write(row.joinToString(",", transform = ::escape))
            writer.write("\r\n")
        }
        writer.flush()
        return computeSummary(records)
    }

    private fun escape(value: String): String {
        if (value.none { it == ',' || it == '"' || it == '\r' || it == '\n' }) return value
        return "\"" + value.replace("\"", "\"\"") + "\""
    }
}
