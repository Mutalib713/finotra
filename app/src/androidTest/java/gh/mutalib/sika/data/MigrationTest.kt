package gh.mutalib.sika.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The migration, tested against real SQLite.
 *
 * ⚠ **This suite cannot be run casually on Mutalib's phone.** `connectedDebugAndroidTest`
 * uninstalls the app when it finishes — standard AGP behaviour — and the uninstall takes the
 * ledger with it. His labels are the one thing that cannot be rebuilt from the SMS inbox, so
 * this runs on a fresh device, or after the database has been exported.
 *
 * The 1 → 2 migration was therefore verified on 2026-09-01 by the route that actually
 * matters: upgrading the installed app in place, over his real 148 rows. Before: 148 rows,
 * 5 labels, `user_version` 1, no `note` column. After: 148 rows, 5 labels, `user_version` 2,
 * `note` present. That is the real scenario, and it is safe precisely because the database
 * builder has no `fallbackToDestructiveMigration` — a broken migration fails to open rather
 * than quietly wiping anything.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        SikaDatabase::class.java,
    )

    /**
     * The property that matters: a row written under version 1 still exists, with every
     * field intact, after the upgrade — and it gains a null note rather than losing anything.
     */
    @Test
    fun addingTheNoteColumnKeepsEveryRowAndEveryLabel() {
        helper.createDatabase(TEST_DB, 1).use { db ->
            db.execSQL(
                """
                INSERT INTO transactions
                  (id, txId, occurredAt, direction, shape, amount, fee, tax, counterparty,
                   reference, balanceAfter, label, labelSource, rawBody, parsedOk, reconciled)
                VALUES
                  (1, 'tx-1', 1000, 'OUT', 'PAYMENT_FOR', 1500, 50, NULL, 'WAAKYE JOINT',
                   NULL, 9000, 'Food', 'MANUAL', 'raw body', 1, 'OK')
                """.trimIndent(),
            )
        }

        val db = helper.runMigrationsAndValidate(TEST_DB, 2, true, Migrations.MIGRATION_1_2)

        db.query("SELECT txId, label, labelSource, amount, fee, note FROM transactions").use { c ->
            assertTrue("the row must survive the migration", c.moveToFirst())
            assertEquals("tx-1", c.getString(0))
            assertEquals("Food", c.getString(1))
            assertEquals("MANUAL", c.getString(2))
            assertEquals(1500L, c.getLong(3))
            assertEquals(50L, c.getLong(4))
            // A row written before the column existed genuinely has no note, and null is the
            // honest way to say so.
            assertTrue("an old row has no note", c.isNull(5))
            assertEquals("exactly one row, not a duplicate", false, c.moveToNext())
        }
    }

    /**
     * PLAN I1, 6 → 7: rules gain a direction, categories a list, and spending labels that
     * automation put on money IN are cleared — while a label a human chose is kept.
     */
    @Test
    fun moneyInLabelsUpgradeKeepsRulesAndHumanLabels() {
        helper.createDatabase(TEST_DB_7, 6).use { db ->
            fun tx(id: Int, dir: String, shape: String, who: String, label: String?, source: String) =
                db.execSQL(
                    "INSERT INTO transactions (id, txId, occurredAt, direction, shape, amount, fee, " +
                        "counterparty, label, labelSource, rawBody, parsedOk, reconciled) VALUES " +
                        "($id, 'tx-$id', $id, '$dir', '$shape', 100, 0, '$who', " +
                        (label?.let { "'$it'" } ?: "NULL") + ", '$source', 'raw', 1, 'OK')",
                )
            tx(1, "OUT", "PAYMENT_MADE", "KWAME", "Airtime", "MANUAL")
            tx(2, "IN", "PAYMENT_RECEIVED", "KWAME", "Airtime", "AUTO_RULE") // the bug
            tx(3, "IN", "PAYMENT_RECEIVED", "AMA", "Sent home", "AUTO_KEYWORD") // the bug
            tx(4, "IN", "PAYMENT_RECEIVED", "KOFI", "Other", "MANUAL") // a human's: kept
            db.execSQL("INSERT INTO rules (counterparty, label, createdAt) VALUES ('KWAME', 'Airtime', 5)")
            db.execSQL(
                "INSERT INTO categories (name, sortOrder, isDefault, isProtected, isHidden) " +
                    "VALUES ('Other', 99, 1, 1, 0)",
            )
        }

        val db = helper.runMigrationsAndValidate(TEST_DB_7, 7, true, Migrations.MIGRATION_6_7)

        db.query("SELECT id, label, labelSource FROM transactions ORDER BY id").use { c ->
            val got = buildList { while (c.moveToNext()) add(Triple(c.getInt(0), c.getString(1), c.getString(2))) }
            assertEquals(
                listOf(
                    Triple(1, "Airtime", "MANUAL"),
                    Triple(2, null, "NONE"),
                    Triple(3, null, "NONE"),
                    Triple(4, "Other", "MANUAL"),
                ),
                got,
            )
        }
        db.query("SELECT counterparty, label, createdAt, direction FROM rules").use { c ->
            assertTrue("the rule must survive the rebuild", c.moveToFirst())
            assertEquals("KWAME", c.getString(0))
            assertEquals("Airtime", c.getString(1))
            assertEquals(5L, c.getLong(2))
            assertEquals("every old rule was taught on a payment", "OUT", c.getString(3))
            assertEquals(false, c.moveToNext())
        }
        // Both lists may now hold an "Other".
        db.execSQL(
            "INSERT INTO categories (name, sortOrder, isDefault, isProtected, isHidden, forMoneyIn) " +
                "VALUES ('Other', 99, 1, 1, 0, 1)",
        )
        db.query("SELECT COUNT(*) FROM categories WHERE name = 'Other'").use { c ->
            c.moveToFirst()
            assertEquals(2, c.getInt(0))
        }
    }

    /**
     * PLAN S1, 7 → 8: an `items` table appears, and nothing that was there changes. Every
     * payment comes out unsplit, its label, its note (now the first item's name), its rule and
     * its category exactly as they went in. Room validates the new table against `8.json`.
     */
    @Test
    fun itemsUpgradeTouchesNothingThatWasThere() {
        helper.createDatabase(TEST_DB_8, 7).use { db ->
            db.execSQL(
                "INSERT INTO transactions (id, txId, occurredAt, direction, shape, amount, fee, tax, " +
                    "counterparty, label, labelSource, note, rawBody, parsedOk, reconciled) VALUES " +
                    "(1, 'tx-1', 1000, 'OUT', 'PAYMENT_MADE', 3000, 30, 15, 'SHOPRITE', 'Food', " +
                    "'MANUAL', 'Rice', 'raw', 1, 'OK')",
            )
            db.execSQL(
                "INSERT INTO rules (counterparty, label, createdAt, direction) VALUES ('SHOPRITE', 'Food', 5, 'OUT')",
            )
            db.execSQL(
                "INSERT INTO categories (name, sortOrder, isDefault, isProtected, isHidden, forMoneyIn) " +
                    "VALUES ('Food', 0, 1, 0, 0, 0)",
            )
        }

        val db = helper.runMigrationsAndValidate(TEST_DB_8, 8, true, Migrations.MIGRATION_7_8)

        db.query("SELECT txId, amount, fee, tax, label, labelSource, note FROM transactions").use { c ->
            assertTrue("the payment must survive", c.moveToFirst())
            assertEquals("tx-1", c.getString(0))
            assertEquals(3000L, c.getLong(1))
            assertEquals(30L, c.getLong(2))
            assertEquals(15L, c.getLong(3))
            assertEquals("Food", c.getString(4))
            assertEquals("MANUAL", c.getString(5))
            assertEquals("the note is now the first item's name", "Rice", c.getString(6))
            assertEquals(false, c.moveToNext())
        }
        db.query("SELECT COUNT(*) FROM items").use { c ->
            c.moveToFirst()
            assertEquals("every payment comes out unsplit", 0, c.getInt(0))
        }
        db.query("SELECT COUNT(*) FROM rules").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM categories").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }

        // And the new table takes an item.
        db.execSQL(
            "INSERT INTO items (transactionId, position, name, label, amount) VALUES (1, 1, 'Trotro', 'Transport', 1000)",
        )
        db.query("SELECT name, label, amount FROM items").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Trotro", c.getString(0))
            assertEquals("Transport", c.getString(1))
            assertEquals(1000L, c.getLong(2))
        }
    }

    /**
     * PLAN B1, 8 → 9: categories gain a nullable `monthlyLimit` and an empty `budget_alerts`
     * table appears. Every category comes out with no limit; no transaction, item or rule moves.
     */
    @Test
    fun budgetsUpgradeAddsNoLimitsAndTouchesNothingElse() {
        helper.createDatabase(TEST_DB_9, 8).use { db ->
            db.execSQL(
                "INSERT INTO transactions (id, txId, occurredAt, direction, shape, amount, fee, tax, " +
                    "counterparty, label, labelSource, note, rawBody, parsedOk, reconciled) VALUES " +
                    "(1, 'tx-1', 1000, 'OUT', 'PAYMENT_MADE', 3000, 30, 15, 'SHOPRITE', 'Food', " +
                    "'MANUAL', 'Rice', 'raw', 1, 'OK')",
            )
            db.execSQL(
                "INSERT INTO items (transactionId, position, name, label, amount) VALUES (1, 1, 'Trotro', 'Transport', 1000)",
            )
            db.execSQL(
                "INSERT INTO categories (name, sortOrder, isDefault, isProtected, isHidden, forMoneyIn) " +
                    "VALUES ('Food', 0, 1, 0, 0, 0)",
            )
        }

        val db = helper.runMigrationsAndValidate(TEST_DB_9, 9, true, Migrations.MIGRATION_8_9)

        db.query("SELECT name, monthlyLimit FROM categories").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Food", c.getString(0))
            assertTrue("no category has a limit until he sets one", c.isNull(1))
        }
        db.query("SELECT txId, amount, label, note FROM transactions").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("tx-1", c.getString(0))
            assertEquals(3000L, c.getLong(1))
            assertEquals("Food", c.getString(2))
            assertEquals("Rice", c.getString(3))
        }
        db.query("SELECT COUNT(*) FROM items").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM budget_alerts").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }

        // The key is the three columns together: the same crossing cannot be recorded twice.
        db.execSQL("INSERT INTO budget_alerts (month, category, level) VALUES ('2026-12', 'Food', 80)")
        db.execSQL("INSERT OR IGNORE INTO budget_alerts (month, category, level) VALUES ('2026-12', 'Food', 80)")
        db.execSQL("INSERT INTO budget_alerts (month, category, level) VALUES ('2026-12', 'Food', 100)")
        db.query("SELECT COUNT(*) FROM budget_alerts").use { c -> c.moveToFirst(); assertEquals(2, c.getInt(0)) }
    }

    /**
     * PLAN C1, 9 → 10: two new, empty tables for typed cash. Nothing that was there moves — the
     * transactions table is not touched at all, because cash never goes in it.
     */
    @Test
    fun cashUpgradeAddsEmptyCashTablesAndTouchesNothingElse() {
        helper.createDatabase(TEST_DB_10, 9).use { db ->
            db.execSQL(
                "INSERT INTO transactions (id, txId, occurredAt, direction, shape, amount, fee, tax, " +
                    "counterparty, label, labelSource, note, rawBody, parsedOk, reconciled) VALUES " +
                    "(1, 'tx-1', 1000, 'OUT', 'PAYMENT_MADE', 3000, 30, 15, 'SHOPRITE', 'Food', " +
                    "'MANUAL', 'Rice', 'raw', 1, 'OK')",
            )
            db.execSQL(
                "INSERT INTO categories (name, sortOrder, isDefault, isProtected, isHidden, forMoneyIn, monthlyLimit) " +
                    "VALUES ('Food', 0, 1, 0, 0, 0, 30000)",
            )
        }

        val db = helper.runMigrationsAndValidate(TEST_DB_10, 10, true, Migrations.MIGRATION_9_10)

        db.query("SELECT txId, amount, label, note FROM transactions").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("tx-1", c.getString(0))
            assertEquals(3000L, c.getLong(1))
            assertEquals("Food", c.getString(2))
            assertEquals("Rice", c.getString(3))
        }
        db.query("SELECT monthlyLimit FROM categories").use { c -> c.moveToFirst(); assertEquals(30000L, c.getLong(0)) }
        db.query("SELECT COUNT(*) FROM cash_entries").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM cash_start").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }

        // The uid is unique: restoring the same backup twice cannot add an entry twice.
        db.execSQL(
            "INSERT INTO cash_entries (uid, occurredAt, direction, amount, label, note, createdAt) " +
                "VALUES ('u1', 2000, 'OUT', 500, 'Food', 'Kenkey', 2000)",
        )
        db.execSQL(
            "INSERT OR IGNORE INTO cash_entries (uid, occurredAt, direction, amount, label, note, createdAt) " +
                "VALUES ('u1', 2000, 'OUT', 500, 'Food', 'Kenkey', 2000)",
        )
        db.query("SELECT COUNT(*) FROM cash_entries").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
    }

    /**
     * PLAN G1, 10 → 11: two new, empty tables for savings goals. Nothing that was there moves —
     * no MoMo row, no cash entry — because a goal is not money moving.
     */
    @Test
    fun goalsUpgradeAddsEmptyGoalTablesAndTouchesNothingElse() {
        helper.createDatabase(TEST_DB_11, 10).use { db ->
            db.execSQL(
                "INSERT INTO transactions (id, txId, occurredAt, direction, shape, amount, fee, tax, " +
                    "counterparty, label, labelSource, note, rawBody, parsedOk, reconciled) VALUES " +
                    "(1, 'tx-1', 1000, 'OUT', 'PAYMENT_MADE', 3000, 30, 15, 'SHOPRITE', 'Food', " +
                    "'MANUAL', 'Rice', 'raw', 1, 'OK')",
            )
            db.execSQL(
                "INSERT INTO cash_entries (uid, occurredAt, direction, amount, label, note, createdAt) " +
                    "VALUES ('c1', 2000, 'OUT', 500, 'Food', 'Kenkey', 2000)",
            )
            db.execSQL("INSERT INTO cash_start (id, amount, setAt) VALUES (1, 4000, 1)")
        }

        val db = helper.runMigrationsAndValidate(TEST_DB_11, 11, true, Migrations.MIGRATION_10_11)

        db.query("SELECT txId, amount, label, note FROM transactions").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("tx-1", c.getString(0))
            assertEquals(3000L, c.getLong(1))
            assertEquals("Food", c.getString(2))
            assertEquals("Rice", c.getString(3))
        }
        db.query("SELECT amount FROM cash_entries").use { c -> c.moveToFirst(); assertEquals(500L, c.getLong(0)) }
        db.query("SELECT amount FROM cash_start").use { c -> c.moveToFirst(); assertEquals(4000L, c.getLong(0)) }
        db.query("SELECT COUNT(*) FROM goals").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }
        db.query("SELECT COUNT(*) FROM goal_moves").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }

        // Both uids are unique: restoring the same backup twice cannot add a goal or an amount twice.
        db.execSQL("INSERT INTO goals (uid, name, target, createdAt) VALUES ('g1', 'Laptop', 100000, 1)")
        db.execSQL("INSERT OR IGNORE INTO goals (uid, name, target, createdAt) VALUES ('g1', 'Laptop', 100000, 1)")
        db.query("SELECT COUNT(*) FROM goals").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
        db.execSQL(
            "INSERT INTO goal_moves (uid, goalId, occurredAt, direction, amount, createdAt) " +
                "VALUES ('m1', 1, 2000, 'IN', 500, 2000)",
        )
        db.execSQL(
            "INSERT OR IGNORE INTO goal_moves (uid, goalId, occurredAt, direction, amount, createdAt) " +
                "VALUES ('m1', 1, 2000, 'IN', 500, 2000)",
        )
        db.query("SELECT COUNT(*) FROM goal_moves").use { c -> c.moveToFirst(); assertEquals(1, c.getInt(0)) }
    }

    /**
     * PLAN D1: 11 → 12 only adds the empty `debts` table. Every transaction, cash entry and goal
     * comes through untouched, and the uid stays unique so a restore can't add a line twice.
     */
    @Test
    fun debtsUpgradeAddsAnEmptyTableAndTouchesNothingElse() {
        helper.createDatabase(TEST_DB_12, 11).use { db ->
            db.execSQL(
                "INSERT INTO transactions (id, txId, occurredAt, direction, shape, amount, fee, tax, " +
                    "counterparty, label, labelSource, note, rawBody, parsedOk, reconciled) VALUES " +
                    "(1, 'tx-1', 1000, 'OUT', 'PAYMENT_MADE', 12000, 75, 0, 'KWAME CHOP BAR', 'Food', " +
                    "'MANUAL', 'Shared lunch', 'raw', 1, 'OK')",
            )
            db.execSQL(
                "INSERT INTO cash_entries (uid, occurredAt, direction, amount, label, note, createdAt) " +
                    "VALUES ('c1', 2000, 'OUT', 500, 'Food', 'Kenkey', 2000)",
            )
            db.execSQL("INSERT INTO goals (uid, name, target, createdAt) VALUES ('g1', 'Laptop', 100000, 1)")
        }

        val db = helper.runMigrationsAndValidate(TEST_DB_12, 12, true, Migrations.MIGRATION_11_12)

        db.query("SELECT txId, amount, label, note FROM transactions").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("tx-1", c.getString(0))
            assertEquals(12000L, c.getLong(1))
            assertEquals("Food", c.getString(2))
            assertEquals("Shared lunch", c.getString(3))
        }
        db.query("SELECT amount FROM cash_entries").use { c -> c.moveToFirst(); assertEquals(500L, c.getLong(0)) }
        db.query("SELECT name FROM goals").use { c -> c.moveToFirst(); assertEquals("Laptop", c.getString(0)) }
        db.query("SELECT COUNT(*) FROM debts").use { c -> c.moveToFirst(); assertEquals(0, c.getInt(0)) }

        // Linked by MTN's txId, and the uid is unique: a second restore of the same line adds nothing.
        db.execSQL(
            "INSERT INTO debts (uid, person, kind, amount, occurredAt, txId, createdAt) " +
                "VALUES ('d1', 'Ama', 'LENT', 4000, 1000, 'tx-1', 1000)",
        )
        db.execSQL(
            "INSERT OR IGNORE INTO debts (uid, person, kind, amount, occurredAt, txId, createdAt) " +
                "VALUES ('d1', 'Ama', 'LENT', 4000, 1000, 'tx-1', 1000)",
        )
        db.query("SELECT COUNT(*), txId FROM debts").use { c ->
            c.moveToFirst()
            assertEquals(1, c.getInt(0))
            assertEquals("tx-1", c.getString(1))
        }
    }

    /**
     * PLAN W2-1: 12 → 13 adds `wallet`, `sender` and `account` to `transactions`. Every existing
     * row comes out MTN with no sender or account, keeps its key, label and debt link, and the
     * unique key still refuses a second copy — while a Telecel key beside it is a different row.
     */
    @Test
    fun walletUpgradeMakesEveryRowMtnAndKeepsEveryKey() {
        helper.createDatabase(TEST_DB_13, 12).use { db ->
            db.execSQL(
                "INSERT INTO transactions (id, txId, occurredAt, direction, shape, amount, fee, tax, " +
                    "counterparty, balanceAfter, label, labelSource, note, rawBody, parsedOk, reconciled) VALUES " +
                    "(1, '90000000104', 1000, 'OUT', 'PAYMENT_MADE', 500, 50, 0, 'bbb', 20245, 'Food', " +
                    "'MANUAL', 'Rice', 'raw', 1, 'OK')",
            )
            db.execSQL(
                "INSERT INTO transactions (id, txId, occurredAt, direction, shape, amount, fee, " +
                    "counterparty, rawBody, parsedOk, reconciled, labelSource) VALUES " +
                    "(2, 'unparsed:2000:42', 2000, 'OUT', 'PAYMENT_MADE', 0, 0, '', 'queued', 0, 'UNCHECKED', 'NONE')",
            )
            db.execSQL(
                "INSERT INTO debts (uid, person, kind, amount, occurredAt, txId, createdAt) " +
                    "VALUES ('d1', 'Ama', 'LENT', 200, 1000, '90000000104', 1000)",
            )
        }

        val db = helper.runMigrationsAndValidate(TEST_DB_13, 13, true, Migrations.MIGRATION_12_13)

        db.query("SELECT txId, wallet, sender, account, label, note, amount FROM transactions ORDER BY id").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("the key is untouched", "90000000104", c.getString(0))
            assertEquals("MTN", c.getString(1))
            assertTrue("no sender was recorded before 13", c.isNull(2))
            assertTrue(c.isNull(3))
            assertEquals("Food", c.getString(4))
            assertEquals("Rice", c.getString(5))
            assertEquals(500L, c.getLong(6))
            assertTrue(c.moveToNext())
            assertEquals("unparsed:2000:42", c.getString(0))
            assertEquals("a queued text is MTN's too", "MTN", c.getString(1))
        }
        db.query("SELECT txId FROM debts").use { c -> c.moveToFirst(); assertEquals("90000000104", c.getString(0)) }

        // Rule 4: the same MTN key again is refused; a Telecel key is a row of its own.
        db.execSQL(
            "INSERT OR IGNORE INTO transactions (txId, occurredAt, direction, shape, amount, fee, " +
                "counterparty, rawBody, parsedOk, reconciled, labelSource) VALUES " +
                "('90000000104', 3000, 'OUT', 'PAYMENT_MADE', 500, 50, 'bbb', 'raw', 1, 'UNCHECKED', 'NONE')",
        )
        db.execSQL(
            "INSERT OR IGNORE INTO transactions (txId, occurredAt, direction, shape, amount, fee, " +
                "counterparty, rawBody, parsedOk, reconciled, labelSource, wallet, sender) VALUES " +
                "('TELECEL:90000000104', 3000, 'OUT', 'TELECEL_BUNDLE', 300, 0, 'Telecel bundle', 'raw', 1, " +
                "'UNCHECKED', 'NONE', 'TELECEL', 'T-CASH')",
        )
        db.query("SELECT COUNT(*), SUM(wallet = 'TELECEL') FROM transactions").use { c ->
            c.moveToFirst()
            assertEquals(3, c.getInt(0))
            assertEquals(1, c.getInt(1))
        }
    }

    /**
     * PLAN W2-4 / W2-5: 13 → 14 adds `countAnyway`, `moveWith` and `moveUndone`. Every existing
     * row comes out "nothing decided": not counted anyway, in no pair, never undone — and keeps
     * its wallet, account, key and label.
     */
    @Test
    fun countAndMoveUpgradeDecidesNothingAndKeepsEveryRow() {
        helper.createDatabase(TEST_DB_14, 13).use { db ->
            db.execSQL(
                "INSERT INTO transactions (id, txId, occurredAt, direction, shape, amount, fee, " +
                    "counterparty, balanceAfter, label, labelSource, rawBody, parsedOk, reconciled, wallet, sender, account) " +
                    "VALUES (1, 'GCB:XXXX0001|2026-12-01 10:00|debited|2400|-870|ESERVICE', 1766000000000, 'OUT', 'GCB_DEBITED', " +
                    "2400, 0, 'ESERVICE', -870, 'Data', 'MANUAL', 'raw', 1, 'OK', 'GCB', 'GCB Bank', 'XXXX0001')",
            )
        }

        val db = helper.runMigrationsAndValidate(TEST_DB_14, 14, true, Migrations.MIGRATION_13_14)

        db.query("SELECT countAnyway, moveWith, moveUndone, wallet, account, label, balanceAfter FROM transactions").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(0, c.getInt(0))
            assertTrue(c.isNull(1))
            assertEquals(0, c.getInt(2))
            assertEquals("GCB", c.getString(3))
            assertEquals("XXXX0001", c.getString(4))
            assertEquals("Data", c.getString(5))
            assertEquals(-870L, c.getLong(6))
        }
        // A verdict stored by name: the new UNMOVED fits the same column.
        db.execSQL("UPDATE transactions SET reconciled = 'UNMOVED', countAnyway = 1 WHERE id = 1")
        db.query("SELECT reconciled, countAnyway FROM transactions").use { c ->
            c.moveToFirst()
            assertEquals("UNMOVED", c.getString(0))
            assertEquals(1, c.getInt(1))
        }
    }

    /**
     * PLAN W2-7 / W2-8: 14 → 15 adds `readCheck`, `directionFlipped` and the `senders` and
     * `templates` tables. Every existing row was read by a hand-written reader, so it comes out
     * with no read-check (trusted as before), not flipped, and otherwise untouched.
     */
    @Test
    fun automaticReaderUpgradeLeavesHandReadRowsTrusted() {
        helper.createDatabase(TEST_DB_15, 14).use { db ->
            db.execSQL(
                "INSERT INTO transactions (id, txId, occurredAt, direction, shape, amount, fee, " +
                    "counterparty, balanceAfter, label, labelSource, rawBody, parsedOk, reconciled, wallet, sender, account, " +
                    "countAnyway, moveUndone) " +
                    "VALUES (1, 'TELECEL:QX00001234', 1766000000000, 'IN', 'TELECEL_RECEIVED', " +
                    "1429, 0, 'SAMPLE PERSON', 4717, 'Work', 'MANUAL', 'raw', 1, 'OK', 'TELECEL', 'T-CASH', NULL, 0, 0)",
            )
        }

        val db = helper.runMigrationsAndValidate(TEST_DB_15, 15, true, Migrations.MIGRATION_14_15)

        db.query("SELECT readCheck, directionFlipped, txId, label, balanceAfter FROM transactions").use { c ->
            assertTrue(c.moveToFirst())
            assertTrue(c.isNull(0))
            assertEquals(0, c.getInt(1))
            assertEquals("TELECEL:QX00001234", c.getString(2))
            assertEquals("Work", c.getString(3))
            assertEquals(4717L, c.getLong(4))
        }
        // The new tables exist and take a row each.
        db.execSQL(
            "INSERT INTO senders (`key`, address, status, possible, total, ticked, firstSeenAt, lastScanAt) " +
                "VALUES ('samplebank', 'SampleBank', 'AUTO_READ', 7, 9, 1, 1766000000000, 1766000000000)",
        )
        db.execSQL(
            "INSERT INTO templates (uid, senderKey, pattern, direction, createdAt) " +
                "VALUES ('u1', 'samplebank', 'Sent ⟦amount⟧ Bal ⟦balance⟧', 'OUT', 1766000000000)",
        )
        db.query("SELECT (SELECT COUNT(*) FROM senders WHERE ticked = 1), (SELECT enabled FROM templates)").use { c ->
            c.moveToFirst()
            assertEquals(1, c.getInt(0))
            assertEquals(1, c.getInt(1))
        }
    }

    /**
     * PLAN A2: 15 → 16 adds where a text came in and which account it is on. Everyone has one account per sender
     * until Finotra sees otherwise, so every row comes out on line 0 with nothing else about it changed.
     */
    @Test
    fun severalAccountsUpgradeLeavesEveryRowOnItsOneAccount() {
        helper.createDatabase(TEST_DB_16, 15).use { db ->
            db.execSQL(
                "INSERT INTO transactions (id, txId, occurredAt, direction, shape, amount, fee, " +
                    "counterparty, balanceAfter, label, labelSource, rawBody, parsedOk, reconciled, wallet, sender, " +
                    "countAnyway, moveUndone, directionFlipped) " +
                    "VALUES (1, '90000000001', 1766000000000, 'OUT', 'PAYMENT_MADE', " +
                    "1000, 50, 'SAMPLE SHOP', 9000, 'Food', 'MANUAL', 'raw', 1, 'OK', 'MTN', 'MobileMoney', 0, 0, 0)",
            )
        }

        val db = helper.runMigrationsAndValidate(TEST_DB_16, 16, true, MIGRATION_15_16)

        db.query("SELECT simId, line, lineBy, txId, label, balanceAfter, reconciled FROM transactions").use { c ->
            assertTrue(c.moveToFirst())
            assertTrue(c.isNull(0))
            assertEquals(0, c.getInt(1))
            assertTrue(c.isNull(2))
            assertEquals("90000000001", c.getString(3))
            assertEquals("Food", c.getString(4))
            assertEquals(9000L, c.getLong(5))
            assertEquals("OK", c.getString(6))
        }
        db.query("SELECT COUNT(*) FROM `lines`").use { c ->
            c.moveToFirst()
            assertEquals("nobody has two accounts until Finotra sees two", 0, c.getInt(0))
        }
        db.execSQL("INSERT INTO `lines` (chain, line, name, ticked, state, sims) VALUES ('MTN', 1, 'Sample line', 1, 'KEPT', '2')")
    }

    private companion object {
        const val TEST_DB = "migration-test.db"
        const val TEST_DB_16 = "migration-test-16.db"
        const val TEST_DB_15 = "migration-test-15.db"
        const val TEST_DB_14 = "migration-test-14.db"
        const val TEST_DB_13 = "migration-test-13.db"
        const val TEST_DB_12 = "migration-test-12.db"
        const val TEST_DB_7 = "migration-test-7.db"
        const val TEST_DB_8 = "migration-test-8.db"
        const val TEST_DB_9 = "migration-test-9.db"
        const val TEST_DB_10 = "migration-test-10.db"
        const val TEST_DB_11 = "migration-test-11.db"
    }
}
