package com.zardov.pricer.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "items", indices = [Index(value = ["key"], unique = true)])
data class Item(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val key: String,
    val qty: Int,
    val unit: String = "м",
    val minPrice: Double = 3.0,
    val maxPrice: Double = 60000.0
)

@Entity(tableName = "suppliers", indices = [Index(value = ["email"], unique = true)])
data class Supplier(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val email: String,
    val country: String = "RU",     // RU — карточка ИП России, иначе Таджикистана
    val notes: String = "",
    val optScore: Int = -1,         // -1 — не оценивался
    @ColumnInfo(defaultValue = "''") val site: String = "",
    val sitePrice: Double? = null,   // руб/м, найдено на сайте при поиске
    @ColumnInfo(defaultValue = "''") val sitePriceNote: String = "",
    @ColumnInfo(defaultValue = "''") val sitePriceKey: String = ""
)

@Entity(tableName = "rfqs")
data class Rfq(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val supplierId: Long,
    val ipCountry: String,
    val sentAt: Long,
    val messageId: String = "",
    val status: String              // dry_run, sent, answered, needs_review, error
)

@Entity(tableName = "quotes", indices = [Index(value = ["rfqId", "itemId"], unique = true)])
data class Quote(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val rfqId: Long,
    val itemId: Long,
    val perM: Double,               // рубли за метр так, как указал поставщик (с НДС или без)
    val vatStatus: String,          // WITH, WITHOUT, UNKNOWN
    val vatRate: Double,
    val confident: Boolean,
    val confirmed: Boolean = false,
    val rawText: String,
    val lead: String = "",
    val note: String = "",
    val receivedAt: Long
)

@Entity(tableName = "replies", indices = [Index(value = ["uid"], unique = true)])
data class Reply(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val rfqId: Long,
    val uid: String,
    val subject: String,
    val receivedAt: Long,
    val parsed: Int,
    val body: String
)

@Entity(tableName = "rates")
data class RateRow(
    @PrimaryKey val day: String,
    val usd: Double,
    val rub: Double,
    val src: String
)

data class RfqRow(
    val id: Long,
    val supplierName: String,
    val email: String,
    val status: String,
    val sentAt: Long,
    val quoteCount: Int,
    val doubtCount: Int
)

data class QuoteRow(
    val id: Long,
    val rfqId: Long,
    val itemId: Long,
    val itemName: String,
    val supplierName: String,
    val ipCountry: String,
    val perM: Double,
    val vatStatus: String,
    val vatRate: Double,
    val confident: Boolean,
    val confirmed: Boolean,
    val rawText: String,
    val lead: String,
    val note: String
)

private const val QUOTE_ROW_SQL = """
    SELECT q.id AS id, q.rfqId AS rfqId, q.itemId AS itemId, i.name AS itemName, s.name AS supplierName, r.ipCountry AS ipCountry,
           q.perM AS perM, q.vatStatus AS vatStatus, q.vatRate AS vatRate, q.confident AS confident,
           q.confirmed AS confirmed, q.rawText AS rawText, q.lead AS lead, q.note AS note
    FROM quotes q
    JOIN items i ON i.id = q.itemId
    JOIN rfqs r ON r.id = q.rfqId
    JOIN suppliers s ON s.id = r.supplierId
"""

@Dao
interface ItemDao {
    @Query("SELECT * FROM items ORDER BY id")
    fun all(): Flow<List<Item>>

    @Query("SELECT * FROM items ORDER BY id")
    suspend fun allOnce(): List<Item>

    @Query("SELECT COUNT(*) FROM items")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<Item>)

    @Query("SELECT * FROM items WHERE `key` = :key LIMIT 1")
    suspend fun byKey(key: String): Item?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: Item): Long

    @Query("DELETE FROM items WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE items SET qty = :qty WHERE id = :id")
    suspend fun setQty(id: Long, qty: Int)
}

@Dao
interface SupplierDao {
    @Query("SELECT * FROM suppliers ORDER BY id DESC")
    fun all(): Flow<List<Supplier>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(s: Supplier): Long

    @Query("DELETE FROM suppliers WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM suppliers WHERE id NOT IN (SELECT supplierId FROM rfqs) ORDER BY id")
    suspend fun unsent(): List<Supplier>

    @Query("SELECT COUNT(*) FROM suppliers WHERE id NOT IN (SELECT supplierId FROM rfqs)")
    fun unsentCount(): Flow<Int>

    @Query("UPDATE suppliers SET country = :country WHERE id = :id")
    suspend fun setCountry(id: Long, country: String)

    @Query("SELECT * FROM suppliers WHERE id = :id")
    suspend fun byId(id: Long): Supplier?

    @Query("DELETE FROM suppliers WHERE email LIKE '%@demo.invalid'")
    suspend fun deleteDemo()
}

@Dao
interface RfqDao {
    @Insert
    suspend fun insert(r: Rfq): Long

    @Query("UPDATE rfqs SET status = :status WHERE id = :id")
    suspend fun setStatus(id: Long, status: String)

    @Query("UPDATE rfqs SET messageId = :mid WHERE id = :id")
    suspend fun setMessageId(id: Long, mid: String)

    @Query("SELECT * FROM rfqs WHERE id = :id")
    suspend fun byId(id: Long): Rfq?

    @Query("DELETE FROM rfqs WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT COUNT(*) FROM rfqs WHERE sentAt >= :since AND status IN ('sent','answered','needs_review')")
    suspend fun sentSince(since: Long): Int

    @Query(
        """SELECT r.id AS id, s.name AS supplierName, s.email AS email, r.status AS status, r.sentAt AS sentAt,
                  (SELECT COUNT(*) FROM quotes q WHERE q.rfqId = r.id) AS quoteCount,
                  (SELECT COUNT(*) FROM quotes q WHERE q.rfqId = r.id AND q.confirmed = 0
                       AND (q.confident = 0 OR q.vatStatus = 'UNKNOWN')) AS doubtCount
           FROM rfqs r JOIN suppliers s ON s.id = r.supplierId ORDER BY r.id DESC"""
    )
    fun rows(): Flow<List<RfqRow>>

    @Query("SELECT COUNT(*) FROM rfqs WHERE status = 'sent'")
    fun waitingCount(): Flow<Int>

    @Query("DELETE FROM rfqs WHERE supplierId IN (SELECT id FROM suppliers WHERE email LIKE '%@demo.invalid')")
    suspend fun deleteDemo()
}

@Dao
interface QuoteDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(q: Quote)

    @Query(QUOTE_ROW_SQL)
    fun allRows(): Flow<List<QuoteRow>>

    @Query("$QUOTE_ROW_SQL WHERE q.rfqId = :rfqId ORDER BY i.id")
    fun rowsForRfq(rfqId: Long): Flow<List<QuoteRow>>

    @Query("$QUOTE_ROW_SQL WHERE q.id = :id")
    suspend fun rowById(id: Long): QuoteRow?

    @Query(
        "UPDATE quotes SET perM = :perM, vatStatus = :vat, vatRate = :rate, confident = 1, confirmed = 1 WHERE id = :id"
    )
    suspend fun confirm(id: Long, perM: Double, vat: String, rate: Double)

    @Query("DELETE FROM quotes WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT COUNT(*) FROM quotes WHERE rfqId = :rfqId")
    suspend fun countForRfq(rfqId: Long): Int

    @Query("DELETE FROM quotes WHERE rfqId IN (SELECT r.id FROM rfqs r JOIN suppliers s ON s.id = r.supplierId WHERE s.email LIKE '%@demo.invalid')")
    suspend fun deleteDemo()
}

@Dao
interface ReplyDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(r: Reply): Long

    @Query("SELECT COUNT(*) FROM replies WHERE uid = :uid")
    suspend fun countUid(uid: String): Int
}

@Dao
interface RateDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(r: RateRow)

    @Query("SELECT * FROM rates ORDER BY day DESC LIMIT 1")
    suspend fun latest(): RateRow?

    @Query("SELECT * FROM rates ORDER BY day DESC LIMIT 1")
    fun latestFlow(): Flow<RateRow?>
}

val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE suppliers ADD COLUMN site TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE suppliers ADD COLUMN sitePrice REAL")
        db.execSQL("ALTER TABLE suppliers ADD COLUMN sitePriceNote TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE suppliers ADD COLUMN sitePriceKey TEXT NOT NULL DEFAULT ''")
    }
}

@Database(
    entities = [Item::class, Supplier::class, Rfq::class, Quote::class, Reply::class, RateRow::class],
    version = 2,
    exportSchema = false
)
abstract class AppDb : RoomDatabase() {
    abstract fun items(): ItemDao
    abstract fun suppliers(): SupplierDao
    abstract fun rfqs(): RfqDao
    abstract fun quotes(): QuoteDao
    abstract fun replies(): ReplyDao
    abstract fun rates(): RateDao

    companion object {
        @Volatile private var inst: AppDb? = null
        fun get(ctx: Context): AppDb = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(ctx.applicationContext, AppDb::class.java, "pricer.db")
                .addMigrations(MIGRATION_1_2)
                .fallbackToDestructiveMigration()
                .build().also { inst = it }
        }
    }
}
