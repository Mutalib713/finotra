package gh.mutalib.sika.data

import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * Every upgrade of the ledger's shape, oldest first.
 *
 * ⚠ **Hand-written, each one, and never "drop and recreate".** Labels, notes and answers exist nowhere
 * but in this file on his phone: the SMS inbox can rebuild the payments, not what he said about them.
 */
internal object Migrations {

    /**
     * Version 1 to 2: a per-transaction note.
     *
     * ⚠ **`ADD COLUMN` and nothing else.** SQLite adds the column to the existing table
     * in place, so every row, every label, every cash-out answer and every reconciliation
     * result survives untouched. The alternative Room offers - drop and recreate - would
     * destroy the one dataset that cannot be rebuilt from the SMS inbox.
     *
     * The column is nullable with no default, which is what makes it safe: existing rows
     * get NULL, meaning "no note", which is exactly true of every row written before this
     * column existed.
     */
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE transactions ADD COLUMN note TEXT")
        }
    }

    /**
     * Version 2 to 3: a category can be put away instead of deleted.
     *
     * ⚠ **`NOT NULL DEFAULT 0` is what makes this safe on existing rows.** Every category
     * already on the phone becomes `isHidden = 0`, meaning "in use", which is exactly what
     * was true of all of them before the column existed. A nullable column would have
     * matched the note migration's shape but been wrong here: "unknown" is not a state a
     * category can be in, and every read would need to decide what null meant.
     *
     * Same `ALTER TABLE` guarantee as 1→2 — SQLite adds the column in place, so no
     * transaction, label, note or reconciliation result is touched.
     */
    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                "ALTER TABLE categories ADD COLUMN isHidden INTEGER NOT NULL DEFAULT 0",
            )
        }
    }

    /**
     * Version 3 to 4: an explanation for money that never got a message.
     *
     * Nullable with no default, like the note column in 1 to 2 and for the same reason:
     * every existing row gets NULL, which means "unexplained", which is exactly true of
     * every gap recorded before there was any way to explain one.
     */
    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE transactions ADD COLUMN gapNote TEXT")
        }
    }

    /**
     * Gaps can now carry an amount and a category.
     *
     * ⚠ **Two columns, both nullable, no backfill.** `gapAmount` fills itself in on the
     * next reconciliation pass, which runs on every sweep, so existing rows repair
     * themselves within one launch. Backfilling here would mean running the reconciler
     * inside a migration — on the main thread, mid-upgrade, with no way to report a
     * failure. Leaving them null is the honest state: not yet computed.
     */
    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE transactions ADD COLUMN gapAmount INTEGER")
            connection.execSQL("ALTER TABLE transactions ADD COLUMN gapCategory TEXT")
        }
    }

    /**
     * Version 5 to 6: semesters become a named list instead of one anonymous stretch.
     *
     * ⚠ **`CREATE TABLE`, so nothing existing is touched at all** — this migration cannot
     * lose a transaction because it never mentions that table.
     *
     * ⚠ **The two SharedPreferences keys it replaces are NOT read here, and are not
     * deleted either.** A migration runs inside the database and has no business reaching
     * into a preferences file; the bridge that turns an old single term into the first row
     * of this table lives in `Terms.ensureSeeded`, where it can run on a background thread
     * and be tested. Leaving the old keys in place also means an install that rolls back to
     * v1.0.1 still finds its semester dates where it left them.
     *
     * ⚠ **No index on `startDay` despite every read ordering by it.** A student has single
     * digits of these. An index would be larger than the table.
     */
    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS terms (
                    id INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL,
                    startDay INTEGER NOT NULL,
                    endExclusiveDay INTEGER NOT NULL
                )
                """.trimIndent(),
            )
        }
    }

    /**
     * Version 6 to 7: money-in labels (PLAN I1, 2026-12-06).
     *
     * Three changes, in one transaction (Room runs a migration inside one):
     *
     * 1. **`categories.forMoneyIn`**, `ADD COLUMN` with a default of 0, so every existing
     *    category stays a spending one. The unique index moves from `name` to
     *    `(forMoneyIn, name)`, because both lists have an "Other".
     * 2. **`rules` gains `direction` and becomes keyed on `(counterparty, direction)`.**
     *    SQLite cannot change a primary key in place, so the table is rebuilt: copy every
     *    rule across as `OUT`, drop the old table, rename. Every rule before this was
     *    taught on a payment, so `OUT` is what each of them always meant.
     * 3. **Spending categories put on money IN by automation are cleared.** Mutalib's
     *    answer, 2026-12-06: on his phone 8 of 45 incoming rows carried one (3 Airtime and
     *    4 Other from rules taught on payments, 1 "Sent home" from a keyword guess); he set
     *    none of them. ⚠ Only `AUTO_RULE` and `AUTO_KEYWORD` are cleared. A label a human
     *    chose is never erased by an upgrade, even one that looks wrong.
     */
    val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                "ALTER TABLE categories ADD COLUMN forMoneyIn INTEGER NOT NULL DEFAULT 0",
            )
            connection.execSQL("DROP INDEX IF EXISTS index_categories_name")
            connection.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS index_categories_forMoneyIn_name " +
                    "ON categories (forMoneyIn, name)",
            )
            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS rules_new (
                    counterparty TEXT NOT NULL,
                    label TEXT NOT NULL,
                    createdAt INTEGER NOT NULL,
                    direction TEXT NOT NULL,
                    PRIMARY KEY(counterparty, direction)
                )
                """.trimIndent(),
            )
            connection.execSQL(
                "INSERT INTO rules_new (counterparty, label, createdAt, direction) " +
                    "SELECT counterparty, label, createdAt, 'OUT' FROM rules",
            )
            connection.execSQL("DROP TABLE rules")
            connection.execSQL("ALTER TABLE rules_new RENAME TO rules")
            connection.execSQL(
                "UPDATE transactions SET label = NULL, labelSource = 'NONE' " +
                    "WHERE direction = 'IN' AND labelSource IN ('AUTO_RULE', 'AUTO_KEYWORD')",
            )
        }
    }

    /**
     * Version 7 to 8: items — what a payment bought, and splitting one payment (PLAN S1,
     * 2026-12-07).
     *
     * ⚠ **`CREATE TABLE` and an index, and nothing else.** No existing table is touched, so
     * this migration cannot lose a transaction, a label, a note or a rule: it never mentions
     * them. Every payment on the phone comes out of it unsplit — no rows in `items` — which
     * is exactly what each of them was.
     *
     * Existing notes need no copying either: the note column IS the first item's name from
     * now on (his pick, 2026-12-07), so "laptop repair" under Other is already an item name.
     *
     * ⚠ The SQL is copied from Room's own exported `8.json`, so the table Room validates
     * after the upgrade is the table this creates — column for column, `NOT NULL` for
     * `NOT NULL`. A mismatch would crash the app on open, on the one phone that matters.
     */
    val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `items` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`transactionId` INTEGER NOT NULL, " +
                    "`position` INTEGER NOT NULL, " +
                    "`name` TEXT, " +
                    "`label` TEXT NOT NULL, " +
                    "`amount` INTEGER NOT NULL)",
            )
            connection.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_items_transactionId` ON `items` (`transactionId`)",
            )
        }
    }

    /**
     * Version 8 to 9: budgets (PLAN B1, 2026-12-07).
     *
     * Two changes, neither of which touches a transaction, a label, a rule or an item:
     *
     * 1. **`categories.monthlyLimit`**, `ADD COLUMN`, nullable with no default. Every category
     *    on the phone comes out with no limit, which is exactly what each of them had.
     * 2. **A new `budget_alerts` table**, empty: no alert has ever been sent, so there is
     *    nothing to record.
     *
     * ⚠ The SQL is copied from Room's own exported `9.json`, like 7 → 8, so the table Room
     * validates after the upgrade is the one this creates. A mismatch would crash the app on
     * open — on his phone, which is on schema 8 since 2026-12-07.
     */
    val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `categories` ADD COLUMN `monthlyLimit` INTEGER")
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `budget_alerts` (" +
                    "`month` TEXT NOT NULL, " +
                    "`category` TEXT NOT NULL, " +
                    "`level` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`month`, `category`, `level`))",
            )
        }
    }

    /**
     * Version 9 to 10: physical cash, typed by hand (PLAN C1, 2026-12-08).
     *
     * ⚠ **Two `CREATE TABLE`s and their indexes, and nothing else.** No existing table is
     * touched, so this migration cannot lose a transaction, a label, a rule, an item or a
     * limit: it never mentions them. Both new tables start empty — no cash has ever been
     * typed and no starting amount set — which is exactly true of every phone before C1.
     *
     * ⚠ Cash is NOT a column on `transactions`. That table is MTN's record (txId, rawBody
     * and the SMS timestamp are all required there), and everything MoMo-only reads it; see
     * [CashEntryEntity] for the whole reason.
     *
     * ⚠ The SQL is copied from Room's own exported `10.json`, like 7 → 8 and 8 → 9, so the
     * tables Room validates after the upgrade are the ones this creates.
     */
    val MIGRATION_9_10 = object : Migration(9, 10) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `cash_entries` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`uid` TEXT NOT NULL, " +
                    "`occurredAt` INTEGER NOT NULL, " +
                    "`direction` TEXT NOT NULL, " +
                    "`amount` INTEGER NOT NULL, " +
                    "`label` TEXT, " +
                    "`note` TEXT, " +
                    "`createdAt` INTEGER NOT NULL)",
            )
            connection.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_cash_entries_uid` ON `cash_entries` (`uid`)",
            )
            connection.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_cash_entries_occurredAt` ON `cash_entries` (`occurredAt`)",
            )
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `cash_start` (" +
                    "`id` INTEGER NOT NULL, " +
                    "`amount` INTEGER NOT NULL, " +
                    "`setAt` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`id`))",
            )
        }
    }

    /**
     * Version 10 to 11: savings goals, typed by hand (PLAN G1, 2026-12-08).
     *
     * ⚠ **Two `CREATE TABLE`s and their indexes, and nothing else.** No existing table is
     * touched, so this migration cannot lose a transaction, a label, a rule, an item, a
     * limit or a cash entry: it never mentions them. Both new tables start empty — no goal
     * has ever been typed — which is exactly true of every phone before G1.
     *
     * ⚠ The SQL is copied from Room's own exported `11.json`, like the three before it, so
     * the tables Room validates after the upgrade are the ones this creates.
     */
    val MIGRATION_10_11 = object : Migration(10, 11) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `goals` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`uid` TEXT NOT NULL, " +
                    "`name` TEXT NOT NULL, " +
                    "`target` INTEGER NOT NULL, " +
                    "`targetDay` INTEGER, " +
                    "`createdAt` INTEGER NOT NULL, " +
                    "`reachedAt` INTEGER, " +
                    "`archivedAt` INTEGER)",
            )
            connection.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_goals_uid` ON `goals` (`uid`)",
            )
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `goal_moves` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`uid` TEXT NOT NULL, " +
                    "`goalId` INTEGER NOT NULL, " +
                    "`occurredAt` INTEGER NOT NULL, " +
                    "`direction` TEXT NOT NULL, " +
                    "`amount` INTEGER NOT NULL, " +
                    "`note` TEXT, " +
                    "`createdAt` INTEGER NOT NULL)",
            )
            connection.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_goal_moves_uid` ON `goal_moves` (`uid`)",
            )
            connection.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_goal_moves_goalId` ON `goal_moves` (`goalId`)",
            )
        }
    }

    /**
     * Version 11 to 12: who owes whom (PLAN D1, 2026-12-15).
     *
     * ⚠ **One `CREATE TABLE` and its indexes, and nothing else.** No existing table is
     * touched, so this migration cannot lose a transaction, a label, a rule, an item, a limit,
     * a cash entry or a goal: it never mentions them. The new table starts empty — nothing has
     * ever been marked as lent or borrowed — which is exactly true of every phone before D1.
     *
     * ⚠ A debt line links to a MoMo payment by MTN's `txId`, not by the row's local id, so
     * there is no column on `transactions` to add and no foreign key to break.
     *
     * ⚠ The SQL is copied from Room's own exported `12.json`, like the four before it, so the
     * table Room validates after the upgrade is the one this creates.
     */
    val MIGRATION_11_12 = object : Migration(11, 12) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `debts` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`uid` TEXT NOT NULL, " +
                    "`person` TEXT NOT NULL, " +
                    "`kind` TEXT NOT NULL, " +
                    "`amount` INTEGER NOT NULL, " +
                    "`occurredAt` INTEGER NOT NULL, " +
                    "`txId` TEXT, " +
                    "`note` TEXT, " +
                    "`createdAt` INTEGER NOT NULL)",
            )
            connection.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_debts_uid` ON `debts` (`uid`)",
            )
            connection.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_debts_txId` ON `debts` (`txId`)",
            )
        }
    }

    /**
     * Version 12 to 13: which wallet a row belongs to (PLAN W2-1, 2026-12-18).
     *
     * In plain words: three new columns on `transactions`, added in place. Every row already
     * on the phone comes out MTN — the only sender Sika had ever read — with no sender and
     * no account recorded.
     *
     * ⚠ **`ADD COLUMN` three times and nothing else.** No row is rewritten, no key changes:
     * an MTN row's `txId` stays MTN's bare id (see `Wallet.dedupeKey`), so every split item,
     * debt line and backup that points at one by `txId` still finds it. The unique index on
     * `txId` is untouched; other wallets' keys carry their wallet's name in front, which is
     * what scopes them (Sacred Rule 4).
     *
     * ⚠ `wallet` is `NOT NULL DEFAULT 'MTN'`, matching the entity's `defaultValue`, so the
     * table Room validates after the upgrade is the one this creates. The SQL is the same
     * as Room's own exported `13.json`.
     */
    val MIGRATION_12_13 = object : Migration(12, 13) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                "ALTER TABLE `transactions` ADD COLUMN `wallet` TEXT NOT NULL DEFAULT 'MTN'",
            )
            connection.execSQL("ALTER TABLE `transactions` ADD COLUMN `sender` TEXT")
            connection.execSQL("ALTER TABLE `transactions` ADD COLUMN `account` TEXT")
        }
    }

    /**
     * Schema 14 (PLAN W2-4 and W2-5): three columns on `transactions`, nothing rewritten.
     *  - `countAnyway`: he tapped "Count it" on a bank debit whose balance didn't move.
     *  - `moveWith`: the txId of the other half of a "Moved between my wallets" pair.
     *  - `moveUndone`: he undid a match on this row, so it is never matched again.
     * Every existing row gets the "nothing decided yet" value: 0, NULL, 0.
     */
    val MIGRATION_13_14 = object : Migration(13, 14) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                "ALTER TABLE `transactions` ADD COLUMN `countAnyway` INTEGER NOT NULL DEFAULT 0",
            )
            connection.execSQL("ALTER TABLE `transactions` ADD COLUMN `moveWith` TEXT")
            connection.execSQL(
                "ALTER TABLE `transactions` ADD COLUMN `moveUndone` INTEGER NOT NULL DEFAULT 0",
            )
        }
    }

    /**
     * Schema 15 (PLAN W2-7 and W2-8): two columns on `transactions` and two new tables.
     *  - `readCheck`: how far an automatic reading is trusted (NULL on every existing row:
     *    they were all read by a hand-written reader).
     *  - `directionFlipped`: the balance chain turned an automatic reading round.
     *  - `senders`: what "Find my accounts" found and what he ticked — names and counts only.
     *  - `templates`: wordings learned from "Fix this reading".
     * Nothing existing is rewritten. The CREATE statements are Room's own from `15.json`.
     */
    val MIGRATION_14_15 = object : Migration(14, 15) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `transactions` ADD COLUMN `readCheck` TEXT")
            connection.execSQL(
                "ALTER TABLE `transactions` ADD COLUMN `directionFlipped` INTEGER NOT NULL DEFAULT 0",
            )
            connection.execSQL(SENDERS_SQL)
            connection.execSQL(TEMPLATES_SQL)
            connection.execSQL(TEMPLATES_UID_SQL)
            connection.execSQL(TEMPLATES_SENDER_SQL)
        }
    }

    private const val SENDERS_SQL =
        "CREATE TABLE IF NOT EXISTS `senders` (`key` TEXT NOT NULL, `address` TEXT NOT NULL, " +
            "`status` TEXT NOT NULL, `possible` INTEGER NOT NULL, `total` INTEGER NOT NULL, " +
            "`ticked` INTEGER NOT NULL, `kind` TEXT, `displayName` TEXT, `firstSeenAt` INTEGER NOT NULL, " +
            "`lastScanAt` INTEGER NOT NULL, PRIMARY KEY(`key`))"
    private const val TEMPLATES_SQL =
        "CREATE TABLE IF NOT EXISTS `templates` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`uid` TEXT NOT NULL, `senderKey` TEXT NOT NULL, `pattern` TEXT NOT NULL, `direction` TEXT NOT NULL, " +
            "`fixedWho` TEXT, `fixedFee` INTEGER, `fixedTax` INTEGER, `enabled` INTEGER NOT NULL DEFAULT 1, " +
            "`createdAt` INTEGER NOT NULL)"
    private const val TEMPLATES_UID_SQL =
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_templates_uid` ON `templates` (`uid`)"
    private const val TEMPLATES_SENDER_SQL =
        "CREATE INDEX IF NOT EXISTS `index_templates_senderKey` ON `templates` (`senderKey`)"

    val ALL = arrayOf<Migration>(
        MIGRATION_1_2,
        MIGRATION_2_3,
        MIGRATION_3_4,
        MIGRATION_4_5,
        MIGRATION_5_6,
        MIGRATION_6_7,
        MIGRATION_7_8,
        MIGRATION_8_9,
        MIGRATION_9_10,
        MIGRATION_10_11,
        MIGRATION_11_12,
        MIGRATION_12_13,
        MIGRATION_13_14,
        MIGRATION_14_15,
        MIGRATION_15_16,
    )
}
