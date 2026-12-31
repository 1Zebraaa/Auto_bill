package com.autobill.app.data

import android.content.Context
import java.io.File
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.OffsetDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class RawLogStats(
    val entryCount: Int = 0,
    val sizeBytes: Long = 0L,
    val lastLoggedMillis: Long? = null
)

data class RawNotificationRecord(
    val tsIso: String,
    val postTimeMillis: Long,
    val pkg: String,
    val channelId: String?,
    val category: String?,
    val flags: Int,
    val isGroupSummary: Boolean,
    val notifId: Int,
    val tag: String?,
    val key: String,
    val locale: String,
    val title: String?,
    val titleBig: String?,
    val text: String?,
    val bigText: String?,
    val subText: String?,
    val summaryText: String?,
    val infoText: String?,
    val textLines: List<String>,
    val ticker: String?,
    val parserOutcome: String
) {
    internal fun toJson(): JSONObject = JSONObject()
        .put("tsIso", tsIso)
        .put("postTimeMillis", postTimeMillis)
        .put("pkg", pkg)
        .put("channelId", channelId ?: JSONObject.NULL)
        .put("category", category ?: JSONObject.NULL)
        .put("flags", flags)
        .put("isGroupSummary", isGroupSummary)
        .put("notifId", notifId)
        .put("tag", tag ?: JSONObject.NULL)
        .put("key", key)
        .put("locale", locale)
        .put("title", title ?: JSONObject.NULL)
        .put("titleBig", titleBig ?: JSONObject.NULL)
        .put("text", text ?: JSONObject.NULL)
        .put("bigText", bigText ?: JSONObject.NULL)
        .put("subText", subText ?: JSONObject.NULL)
        .put("summaryText", summaryText ?: JSONObject.NULL)
        .put("infoText", infoText ?: JSONObject.NULL)
        .put("textLines", JSONArray(textLines))
        .put("ticker", ticker ?: JSONObject.NULL)
        .put("parserOutcome", parserOutcome)
}

class RawNotificationLogger(private val context: Context) {
    private val file = File(context.filesDir, "logs/raw_notifications.jsonl")
    private val mutex = Mutex()
    private val mutableStats = MutableStateFlow(RawLogStats())
    val stats: StateFlow<RawLogStats> = mutableStats.asStateFlow()

    suspend fun append(record: RawNotificationRecord) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val previous = currentStats()
            if (previous.sizeBytes == 0L) file.parentFile!!.mkdirs()
            file.appendText(record.toJson().toString() + "\n", Charsets.UTF_8)
            var count = previous.entryCount + 1
            while (file.length() > MAX_BYTES && count > 1) {
                val drop = (count + 1) / 2
                dropOldest(drop)
                count -= drop
            }
            mutableStats.value = RawLogStats(
                count, file.length(), OffsetDateTime.parse(record.tsIso).toInstant().toEpochMilli()
            )
        }
    }

    suspend fun exportTo(outputStream: OutputStream): RawLogStats = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = currentStats()
            if (current.sizeBytes > 0L) file.inputStream().use { it.copyTo(outputStream) }
            outputStream.flush()
            mutableStats.value = current
            current
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        mutex.withLock {
            Files.deleteIfExists(file.toPath())
            mutableStats.value = RawLogStats()
        }
    }

    suspend fun refreshStats() = withContext(Dispatchers.IO) {
        mutex.withLock { mutableStats.value = readStats() }
    }

    private fun currentStats(): RawLogStats =
        if (file.length() == stats.value.sizeBytes) stats.value else readStats()

    private fun readStats(): RawLogStats {
        if (!file.exists()) return RawLogStats()
        var count = 0
        var last: String? = null
        file.forEachLine(Charsets.UTF_8) {
            count++
            last = it
        }
        val millis = last?.let { OffsetDateTime.parse(JSONObject(it).getString("tsIso")).toInstant().toEpochMilli() }
        return RawLogStats(count, file.length(), millis)
    }

    private fun dropOldest(count: Int) {
        val temp = File(file.parentFile, "raw_notifications.tmp")
        try {
            file.bufferedReader(Charsets.UTF_8).use { reader ->
                repeat(count) { reader.readLine() }
                temp.bufferedWriter(Charsets.UTF_8).use { reader.copyTo(it) }
            }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temp.toPath())
        }
    }

    private companion object {
        const val MAX_BYTES = 8L * 1024L * 1024L
    }
}
