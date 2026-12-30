package com.astralnihal.financetracker

import android.content.Context
import androidx.room.*
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

val india = ZoneId.of("Asia/Kolkata")
fun today() = LocalDate.now(india)
fun LocalDate.startMillis() = atStartOfDay(india).toInstant().toEpochMilli()

fun paise(input: String): Long? {
    val value = input.trim()
    if (!Regex("""[0-9]+(?:\.[0-9]{0,2})?""").matches(value)) return null
    return runCatching { BigDecimal(value).movePointRight(2).longValueExact() }.getOrNull()
}

fun rupees(amount: Long) = BigDecimal.valueOf(amount, 2).toPlainString()

enum class Wallet(val label: String) { BANK("Indian Bank"), CASH("Cash") }
enum class Kind { INCOME, EXPENSE }
enum class Source { MANUAL, SMS, NOTIFICATION }

@Serializable
@Entity
data class Account(@PrimaryKey val id: Wallet, val openingBalancePaise: Long, val openingAt: Long)

@Serializable
@Entity
data class Category(
    @PrimaryKey val id: String,
    val name: String,
    val type: Kind,
    val excludeFromTotals: Boolean = false
)

private fun transferId(type: Kind) = "transfer_$type"
private val defaults = buildList {
    for (type in Kind.entries) {
        val names = when (type) {
            Kind.EXPENSE -> listOf("Food", "Travel", "Shopping", "Bills", "Health", "Other")
            Kind.INCOME -> listOf("Salary", "Interest", "Gift", "Refund", "Other")
        }
        names.forEach { add(Category("${type}_$it", it, type)) }
        add(Category(transferId(type), "Self transfer", type, true))
    }
}

@Serializable
@Entity(
    foreignKeys = [
        ForeignKey(Account::class, ["id"], ["accountId"]),
        ForeignKey(Category::class, ["id"], ["categoryId"])
    ],
    indices = [Index("accountId"), Index("categoryId"), Index("upiRef", unique = true),
        Index("transferKey", "type", unique = true)]
)
data class Entry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val accountId: Wallet,
    val type: Kind,
    val amountPaise: Long,
    val categoryId: String?,
    val timestamp: Long,
    val payee: String? = null,
    val note: String? = null,
    val source: Source = Source.MANUAL,
    val upiRef: String? = null,
    val needsReview: Boolean = false,
    val transferKey: String? = null
) {
    init {
        require(amountPaise > 0)
        require(needsReview || categoryId != null)
        require(upiRef == null || upiRef.matches(Regex("[0-9]{12}")))
    }
}

data class Balance(@Embedded val account: Account, val change: Long) {
    val current: Long get() = Math.addExact(account.openingBalancePaise, change)
}

private const val BALANCES = """SELECT a.*, COALESCE(SUM(CASE WHEN e.type='INCOME' THEN e.amountPaise
        ELSE -e.amountPaise END), 0) AS change FROM Account a
        LEFT JOIN Entry e ON a.id=e.accountId AND e.needsReview=0 AND e.timestamp>=a.openingAt
        GROUP BY a.id ORDER BY a.id"""

@Dao
abstract class Ledger {
    @Query("SELECT * FROM Account ORDER BY id")
    protected abstract suspend fun allAccounts(): List<Account>
    @Query("SELECT * FROM Category ORDER BY id")
    protected abstract suspend fun allCategories(): List<Category>
    @Query("SELECT * FROM Entry ORDER BY timestamp, id")
    protected abstract suspend fun allEntries(): List<Entry>
    @Query("SELECT * FROM SmsDraft ORDER BY timestamp, rowid")
    protected abstract suspend fun allDrafts(): List<SmsDraft>
    @Query("SELECT * FROM SeenSms ORDER BY token")
    protected abstract suspend fun allSeen(): List<SeenSms>
    @Query("DELETE FROM Category")
    protected abstract suspend fun clearCategories()
    @Query("DELETE FROM SmsSettings")
    protected abstract suspend fun clearSettings()
    @Insert protected abstract suspend fun restoreSeen(rows: List<SeenSms>)
    @Insert protected abstract suspend fun restoreDrafts(rows: List<SmsDraft>)

    @Transaction
    open suspend fun exportData() = LedgerData(allAccounts(), allCategories(), allEntries(),
        currentSettings(), allDrafts(), allSeen())

    @Transaction
    open suspend fun restore(data: LedgerData, expected: LedgerData) {
        data.validate()
        // An incoming SMS or another edit during the preview must not be lost.
        if (exportData() != expected) throw LedgerChanged()
        clearEntries()
        clearDrafts()
        clearSettings()
        clearSeen()
        clearCategories()
        save(data.accounts)
        seed(data.categories)
        insert(data.entries)
        data.settings?.let { saveSettings(it) }
        restoreSeen(data.seen)
        restoreDrafts(data.pending)
        verifyBalances()
        check(exportData() == data)
    }

    @Query("SELECT * FROM SmsSettings WHERE id=1")
    abstract fun settings(): Flow<SmsSettings?>
    @Query("SELECT * FROM SmsSettings WHERE id=1")
    abstract suspend fun currentSettings(): SmsSettings?
    @Upsert abstract suspend fun saveSettings(value: SmsSettings)
    @Query("SELECT * FROM SmsDraft ORDER BY timestamp, rowid")
    abstract fun drafts(): Flow<List<SmsDraft>>
    @Query("SELECT * FROM SmsDraft WHERE token=:token")
    protected abstract suspend fun draft(token: String): SmsDraft?
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun markSeen(seen: SeenSms): Long
    @Insert protected abstract suspend fun enqueue(draft: SmsDraft)
    @Query("SELECT EXISTS(SELECT 1 FROM Entry WHERE upiRef=:ref)")
    protected abstract suspend fun hasReference(ref: String): Boolean
    @Query("DELETE FROM SmsDraft WHERE token=:token")
    abstract suspend fun dismiss(token: String): Int
    @Query("DELETE FROM SmsDraft")
    protected abstract suspend fun clearDrafts()
    @Query("DELETE FROM SeenSms")
    protected abstract suspend fun clearSeen()

    @Transaction
    open suspend fun receive(sender: String, body: String, receivedAt: Long, expected: SmsSettings): Boolean {
        if (!expected.enabled || currentSettings() != expected) return false
        val start = account(Wallet.BANK)?.openingAt ?: return false
        if (receivedAt < start) return false
        val result = IndianBankSms(expected.suffix, start).parse(sender, body, receivedAt)
        val item = SmsDraft.from(result, body) ?: return false
        if (item.ref != null && hasReference(item.ref)) return false
        if (markSeen(SeenSms(item.token)) == -1L) return false
        enqueue(item)
        return true
    }

    @Transaction
    open suspend fun confirm(token: String, entry: Entry) {
        val pending = requireNotNull(draft(token))
        require(entry.id == 0L && entry.source == Source.SMS && entry.accountId == Wallet.BANK)
        require(!entry.needsReview && entry.upiRef == pending.ref)
        record(entry)
        require(dismiss(token) == 1)
    }

    @Query(BALANCES)
    abstract fun balances(): Flow<List<Balance>>

    @Query(BALANCES)
    protected abstract suspend fun snapshot(): List<Balance>

    // Check inside the write transaction so an overflow rolls back both accounts.
    private suspend fun verifyBalances() {
        snapshot().forEach { Math.addExact(it.account.openingBalancePaise, it.change) }
    }

    @Query("SELECT * FROM Category ORDER BY type, name")
    abstract fun categories(): Flow<List<Category>>

    // Show a transfer only once, from the source account.
    @Query("""SELECT * FROM Entry WHERE needsReview=0 AND (transferKey IS NULL OR type='EXPENSE')
        ORDER BY timestamp DESC, id DESC""")
    abstract fun history(): Flow<List<Entry>>

    @Query("DELETE FROM Entry")
    protected abstract suspend fun clearEntries()

    @Transaction
    open suspend fun restart(bank: Long, cash: Long, date: LocalDate) {
        clearEntries()
        clearDrafts()
        clearSeen()
        configure(bank, cash, date)
    }

    @Query("""SELECT e.* FROM Entry e JOIN Category c ON e.categoryId=c.id
        JOIN Account a ON a.id=e.accountId WHERE c.excludeFromTotals=0 AND e.needsReview=0
        AND e.timestamp>=a.openingAt AND e.timestamp>=:start AND e.timestamp<:end""")
    abstract suspend fun reportEntries(start: Long, end: Long): List<Entry>

    @Upsert protected abstract suspend fun save(accounts: List<Account>)
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun seed(categories: List<Category>)
    @Insert protected abstract suspend fun insert(entries: List<Entry>)
    @Query("SELECT MIN(timestamp) FROM (SELECT timestamp FROM Entry UNION ALL SELECT timestamp FROM SmsDraft)")
    protected abstract suspend fun earliestEntry(): Long?
    @Query("SELECT * FROM Account WHERE id=:id")
    protected abstract suspend fun account(id: Wallet): Account?
    @Query("SELECT * FROM Category WHERE id=:id")
    protected abstract suspend fun category(id: String): Category?

    @Transaction
    open suspend fun configure(bank: Long, cash: Long, date: LocalDate) {
        require(bank >= 0 && cash >= 0 && date <= today())
        val start = date.startMillis()
        require(start <= (earliestEntry() ?: Long.MAX_VALUE)) {
            "Choose a date on or before your first transaction."
        }
        seed(defaults)
        save(listOf(Account(Wallet.BANK, bank, start), Account(Wallet.CASH, cash, start)))
        verifyBalances()
    }

    private suspend fun validate(entry: Entry) {
        require(entry.transferKey == null)
        require(entry.timestamp >= requireNotNull(account(entry.accountId)).openingAt)
        entry.categoryId?.let {
            val c = requireNotNull(category(it))
            require(c.type == entry.type && !c.excludeFromTotals)
        }
    }

    @Transaction
    open suspend fun record(entry: Entry) {
        validate(entry)
        insert(listOf(entry))
        verifyBalances()
    }

    @Query("SELECT * FROM Entry WHERE id=:id")
    protected abstract suspend fun find(id: Long): Entry?
    @Update protected abstract suspend fun update(entry: Entry)
    @Delete protected abstract suspend fun delete(entry: Entry)

    @Transaction
    open suspend fun edit(entry: Entry) {
        val original = requireNotNull(find(entry.id))
        require(entry.source == original.source && original.upiRef == entry.upiRef)
        require(original.source != Source.SMS || entry.accountId == Wallet.BANK)
        require(original.transferKey == entry.transferKey && !entry.needsReview)
        val key = original.transferKey
        if (key == null) {
            validate(entry)
            update(entry)
        } else {
            require(original.type == Kind.EXPENSE && entry.type == Kind.EXPENSE)
            require(removePair(key) == 2)
            insertTransfer(entry.accountId, entry.accountId.other(), entry.amountPaise, entry.timestamp, key)
        }
        verifyBalances()
    }

    @Transaction
    open suspend fun remove(id: Long) {
        val entry = requireNotNull(find(id))
        if (entry.transferKey == null) delete(entry) else require(removePair(entry.transferKey) == 2)
        verifyBalances()
    }

    @Transaction
    open suspend fun transfer(from: Wallet, to: Wallet, amount: Long, time: Long): String {
        require(from != to)
        val key = UUID.randomUUID().toString()
        insertTransfer(from, to, amount, time, key)
        verifyBalances()
        return key
    }

    private suspend fun insertTransfer(from: Wallet, to: Wallet, amount: Long, time: Long, key: String) {
        fun leg(wallet: Wallet, kind: Kind) = Entry(
            accountId = wallet, type = kind, amountPaise = amount, timestamp = time,
            categoryId = transferId(kind), transferKey = key
        )
        for (id in listOf(from, to)) require(time >= requireNotNull(account(id)).openingAt)
        insert(listOf(leg(from, Kind.EXPENSE), leg(to, Kind.INCOME)))
    }

    @Query("DELETE FROM Entry WHERE transferKey=:key")
    protected abstract suspend fun removePair(key: String): Int

    @Transaction
    open suspend fun undoTransfer(key: String): Int {
        val count = removePair(key)
        verifyBalances()
        return count
    }
}

@Database(entities = [Account::class, Category::class, Entry::class, SmsSettings::class,
    SeenSms::class, SmsDraft::class], version = 2, autoMigrations = [AutoMigration(from = 1, to = 2)])
abstract class FinanceDb : RoomDatabase() {
    abstract fun ledger(): Ledger

    companion object {
        @Volatile private var instance: FinanceDb? = null
        fun open(context: Context): FinanceDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, FinanceDb::class.java, "finance.db")
                .build().also { instance = it }
        }
    }
}
