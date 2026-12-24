package app.expenser.data

import app.cash.sqldelight.Transacter
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import net.zetetic.database.sqlcipher.SQLiteOpenHelper

/**
 * The driver of SQLDelight with its own transactions. That one takes a transaction that could not be ended, on a full phone,
 * for one that is still open, and everything the thread writes afterwards for a part of it, which nothing can undo.
 */
internal class DatabaseDriver(private val helper: SQLiteOpenHelper) : SqlDriver by AndroidSqliteDriver(helper) {
    private val open = ThreadLocal<Transaction>()

    override fun currentTransaction(): Transacter.Transaction? = open.get()

    override fun newTransaction(): QueryResult<Transacter.Transaction> {
        val outer = open.get()
        if (outer == null) helper.writableDatabase.beginTransactionNonExclusive()
        return QueryResult.Value(Transaction(outer).also(open::set))
    }

    private inner class Transaction(override val enclosingTransaction: Transaction?) : Transacter.Transaction() {
        override fun endTransaction(successful: Boolean): QueryResult<Unit> {
            open.set(enclosingTransaction)
            if (enclosingTransaction == null) {
                val database = helper.writableDatabase
                if (successful) database.setTransactionSuccessful()
                database.endTransaction()
            }
            return QueryResult.Unit
        }
    }
}
