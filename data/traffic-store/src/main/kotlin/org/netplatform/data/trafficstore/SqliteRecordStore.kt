package org.netplatform.data.trafficstore

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import org.netplatform.core.monitoring.Attribution
import org.netplatform.core.monitoring.DnsRecord
import org.netplatform.core.monitoring.FlowRecord
import org.netplatform.core.monitoring.FlowResult
import org.netplatform.core.monitoring.RecordStore
import org.netplatform.core.monitoring.RetentionPolicy
import org.netplatform.core.monitoring.RuleKind

/**
 * Keeps traffic metadata in a private SQLite database on the device (not backed up, see the data
 * extraction rules). Writes come from the tunnel's threads, so they only go into a bounded queue;
 * one background thread writes them in batches. When the queue is full a record is dropped and
 * counted: losing a history row is better than slowing the tunnel.
 *
 * Only the fields of [FlowRecord] and [DnsRecord] are stored. There is no payload, no source
 * address, and no secret of any kind.
 */
class SqliteRecordStore(context: Context, name: String = "traffic-metadata.db") : RecordStore {
    private class Helper(context: Context, name: String) : SQLiteOpenHelper(context.applicationContext, name, null, VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE flows(id INTEGER PRIMARY KEY AUTOINCREMENT, protocol INTEGER NOT NULL, destination TEXT NOT NULL, " +
                    "port INTEGER NOT NULL, uid INTEGER, attribution TEXT NOT NULL, hostname TEXT, start_ms INTEGER NOT NULL, " +
                    "end_ms INTEGER NOT NULL, bytes_up INTEGER NOT NULL, bytes_down INTEGER NOT NULL, packets_up INTEGER NOT NULL, " +
                    "packets_down INTEGER NOT NULL, engine TEXT, rule TEXT NOT NULL, result TEXT NOT NULL)",
            )
            db.execSQL("CREATE INDEX flows_end ON flows(end_ms)")
            db.execSQL("CREATE INDEX flows_uid ON flows(uid)")
            db.execSQL(
                "CREATE TABLE dns(id INTEGER PRIMARY KEY AUTOINCREMENT, time_ms INTEGER NOT NULL, uid INTEGER, " +
                    "attribution TEXT NOT NULL, name TEXT NOT NULL, qtype INTEGER NOT NULL)",
            )
            db.execSQL("CREATE INDEX dns_time ON dns(time_ms)")
            db.execSQL("CREATE INDEX dns_uid ON dns(uid)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    private sealed interface Pending {
        data class Flow(val r: FlowRecord) : Pending
        data class Dns(val r: DnsRecord) : Pending
    }

    private val helper = Helper(context, name)
    private val queue = LinkedBlockingQueue<Pending>(QUEUE_SIZE)
    private val dropped = AtomicLong()
    private val inFlight = AtomicInteger()
    private val writerLock = Any()
    private var writer: Thread? = null

    /** Applied by the writer thread now and then, so the database stays bounded even if no screen is open. */
    @Volatile var retention: RetentionPolicy = RetentionPolicy()

    /** Records lost because the queue was full. */
    val droppedRecords: Long get() = dropped.get()

    override fun addFlow(record: FlowRecord) = enqueue(Pending.Flow(record))
    override fun addDns(record: DnsRecord) = enqueue(Pending.Dns(record))

    private fun enqueue(p: Pending) {
        inFlight.incrementAndGet()
        if (!queue.offer(p)) { inFlight.decrementAndGet(); dropped.incrementAndGet(); return }
        ensureWriter()
    }

    private fun ensureWriter() {
        synchronized(writerLock) {
            if (writer?.isAlive == true) return
            writer = Thread({ writeLoop() }, "traffic-store-writer").apply { isDaemon = true; start() }
        }
    }

    private fun writeLoop() {
        var lastRetention = 0L
        while (true) {
            val first = queue.poll(IDLE_EXIT_SECONDS, TimeUnit.SECONDS) ?: return // restarted when needed
            val batch = ArrayList<Pending>(64).also { it += first; queue.drainTo(it, 255) }
            try {
                val db = helper.writableDatabase
                db.beginTransaction()
                try {
                    for (p in batch) when (p) { is Pending.Flow -> insert(db, p.r); is Pending.Dns -> insert(db, p.r) }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
                val now = System.currentTimeMillis()
                if (now - lastRetention > RETENTION_EVERY_MILLIS) { lastRetention = now; applyRetention(now, retention) }
            } catch (_: RuntimeException) {
                dropped.addAndGet(batch.size.toLong()) // database full, locked or corrupt: nothing else to do here
            } finally {
                inFlight.addAndGet(-batch.size)
            }
        }
    }

    private fun insert(db: SQLiteDatabase, r: FlowRecord) {
        db.insert("flows", null, ContentValues().apply {
            put("protocol", r.protocol); put("destination", r.destination); put("port", r.destinationPort)
            put("uid", r.uid); put("attribution", r.attribution.name); put("hostname", r.hostname)
            put("start_ms", r.startMillis); put("end_ms", r.endMillis)
            put("bytes_up", r.bytesUp); put("bytes_down", r.bytesDown); put("packets_up", r.packetsUp); put("packets_down", r.packetsDown)
            put("engine", r.engineId); put("rule", r.rule.name); put("result", r.result.name)
        })
    }

    private fun insert(db: SQLiteDatabase, r: DnsRecord) {
        db.insert("dns", null, ContentValues().apply {
            put("time_ms", r.timeMillis); put("uid", r.uid); put("attribution", r.attribution.name)
            put("name", r.name); put("qtype", r.queryType)
        })
    }

    override fun flows(limit: Int): List<FlowRecord> = helper.readableDatabase.rawQuery(
        "SELECT protocol,destination,port,uid,attribution,hostname,start_ms,end_ms,bytes_up,bytes_down,packets_up,packets_down,engine,rule,result " +
            "FROM flows ORDER BY end_ms DESC, id DESC LIMIT ?", arrayOf(limit.coerceIn(0, MAX_READ).toString()),
    ).use { c ->
        buildList {
            while (c.moveToNext()) {
                add(
                    FlowRecord(
                        c.getInt(0), c.getString(1), c.getInt(2), if (c.isNull(3)) null else c.getInt(3),
                        enumOr(c.getString(4), Attribution.UNKNOWN), c.getString(5), c.getLong(6), c.getLong(7),
                        c.getLong(8), c.getLong(9), c.getLong(10), c.getLong(11), c.getString(12),
                        enumOr(c.getString(13), RuleKind.NONE), enumOr(c.getString(14), FlowResult.PARTIAL),
                    ),
                )
            }
        }
    }

    override fun dns(limit: Int): List<DnsRecord> = helper.readableDatabase.rawQuery(
        "SELECT time_ms,uid,attribution,name,qtype FROM dns ORDER BY time_ms DESC, id DESC LIMIT ?",
        arrayOf(limit.coerceIn(0, MAX_READ).toString()),
    ).use { c ->
        buildList {
            while (c.moveToNext()) {
                add(DnsRecord(c.getLong(0), if (c.isNull(1)) null else c.getInt(1), enumOr(c.getString(2), Attribution.UNKNOWN), c.getString(3), c.getInt(4)))
            }
        }
    }

    override fun flowCount(): Int = count("flows")
    override fun dnsCount(): Int = count("dns")

    private fun count(table: String): Int =
        helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM $table", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }

    override fun applyRetention(nowMillis: Long, policy: RetentionPolicy) {
        val db = helper.writableDatabase
        val cutoff = (nowMillis - policy.maxAgeMillis).toString()
        db.execSQL("DELETE FROM flows WHERE end_ms < ?", arrayOf(cutoff))
        db.execSQL("DELETE FROM dns WHERE time_ms < ?", arrayOf(cutoff))
        db.execSQL("DELETE FROM flows WHERE id <= (SELECT id FROM flows ORDER BY id DESC LIMIT 1 OFFSET ?)", arrayOf(policy.maxFlowRecords))
        db.execSQL("DELETE FROM dns WHERE id <= (SELECT id FROM dns ORDER BY id DESC LIMIT 1 OFFSET ?)", arrayOf(policy.maxDnsRecords))
    }

    override fun deleteAll() {
        inFlight.addAndGet(-queue.drainTo(ArrayList<Pending>()))
        val db = helper.writableDatabase
        db.execSQL("DELETE FROM flows")
        db.execSQL("DELETE FROM dns")
        db.execSQL("VACUUM") // so deleted rows do not stay in the file
    }

    override fun deleteForUid(uid: Int) {
        val db = helper.writableDatabase
        db.execSQL("DELETE FROM flows WHERE uid = ?", arrayOf(uid))
        db.execSQL("DELETE FROM dns WHERE uid = ?", arrayOf(uid))
    }

    /** Waits (up to [timeoutMillis]) until everything queued so far has been written. For tests and for export. */
    fun awaitIdle(timeoutMillis: Long = 5_000): Boolean {
        val end = System.currentTimeMillis() + timeoutMillis
        while (inFlight.get() > 0 && System.currentTimeMillis() < end) Thread.sleep(10)
        return inFlight.get() == 0
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: fallback

    companion object {
        private const val VERSION = 1
        private const val QUEUE_SIZE = 4000
        private const val MAX_READ = 20_000
        private const val IDLE_EXIT_SECONDS = 30L
        private const val RETENTION_EVERY_MILLIS = 60_000L
    }
}
