package gh.mutalib.sika.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

/**
 * The ledger. One file, in Sika's private folder, that no other app can open.
 *
 * **`exportSchema = true`, from version 1.** PROFILE.md § 7 requires a migration for every
 * schema change, and a migration needs the previous schema on disk to migrate *from*.
 * Turning this on later is too late — the version-1 shape would already be unrecorded.
 * The JSON lands in `app/schemas/` and is committed.
 */
@Database(
    entities = [
        TransactionEntity::class,
        RuleEntity::class,
        CategoryEntity::class,
        TermEntity::class,
        ItemEntity::class,
        BudgetAlertEntity::class,
        CashEntryEntity::class,
        CashStartEntity::class,
        GoalEntity::class,
        GoalMoveEntity::class,
        DebtEntity::class,
        SenderEntity::class,
        TemplateEntity::class,
        LineEntity::class,
    ],
    version = 16,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class SikaDatabase : RoomDatabase() {

    abstract fun transactions(): TransactionDao
    abstract fun rules(): RuleDao
    abstract fun categories(): CategoryDao
    abstract fun terms(): TermDao
    abstract fun items(): ItemDao
    abstract fun budgetAlerts(): BudgetAlertDao
    abstract fun cash(): CashDao
    abstract fun goals(): GoalDao
    abstract fun debts(): DebtDao
    abstract fun senders(): SenderDao
    abstract fun templates(): TemplateDao
    abstract fun lines(): LineDao

    companion object {
        const val NAME = "sika.db"

        @Volatile private var instance: SikaDatabase? = null

        fun get(context: Context): SikaDatabase =
            instance ?: synchronized(this) {
                instance ?: build(context.applicationContext).also { instance = it }
            }

        /**
         * Guarantees the category table is usable, whoever asks first.
         *
         * ⚠ **This exists because onboarding runs BEFORE the first sweep.** Seeding used to
         * live only in `Sweeper`, which fires once the flow is finished — so the onboarding
         * screen that asks *"which of these do you spend on?"* would have opened on an empty
         * table for every brand-new install. It reads the live table, so there was nothing to
         * show and nothing to switch off. Found on the device 2026-09-03.
         *
         * Seeds an empty table, tops up a populated one, and is safe to call repeatedly.
         */
        /**
         * @param deleted lower-case names of starters deleted on purpose ([StarterPrefs]), which
         * the top-up must not bring back.
         */
        suspend fun ensureCategories(dao: CategoryDao, deleted: Set<String> = emptySet()) {
            if (dao.count() == 0) dao.insertAll(SEED_CATEGORIES + SEED_MONEY_IN)
            else topUpDefaults(dao, deleted)
        }

        /**
         * Adds any default category a phone does not have yet, and removes nothing.
         *
         * ⚠ **This exists because changing [SEED_CATEGORIES] does nothing to a phone that is
         * already running.** Seeding fires once, when the table is empty, so Mutalib's own
         * install would never have seen Utility bills or Groceries — he would have been shown
         * an onboarding screen listing the very categories he asked to replace.
         *
         * ⚠ **Add-only, deliberately.** The three he dropped — Rent, Printing, Sent home —
         * stay on any phone that already has them. Deleting a category that might hold
         * transactions is the thing he ruled out on 2026-09-01, and "it looks unused right
         * now" is not the same as "nothing points at it". They can be switched off on the
         * onboarding screen or put away in Settings, both of which are reversible.
         *
         * ⚠ Matched case-insensitively, so a hand-made "groceries" is not duplicated by a
         * seeded "Groceries".
         */
        suspend fun topUpDefaults(dao: CategoryDao, deleted: Set<String> = emptySet()) {
            val all = dao.all()
            // ⚠ Each list is checked against itself (PLAN I1): spending already has an
            // "Other", and that must not stop the money-in "Other" from being added.
            val have = all.map { starterKey(it.forMoneyIn, it.name) }.toSet()
            // ⚠ A starter missing because it was DELETED stays missing (review S9). Before
            // this, deleting Printing lasted until the next launch.
            val missing = (SEED_CATEGORIES + SEED_MONEY_IN).filter {
                starterKey(it.forMoneyIn, it.name) !in have &&
                    starterKey(it.forMoneyIn, it.name) !in deleted
            }
            if (missing.isEmpty()) return
            val next = (all.maxOfOrNull { it.sortOrder.takeIf { o -> o < 99 } ?: 0 } ?: 0) + 1
            dao.insertAll(
                missing.mapIndexed { i, c ->
                    // "Other" keeps its place at the end of its list.
                    c.copy(id = 0, sortOrder = if (c.isProtected) c.sortOrder else next + i)
                },
            )
        }

        /**
         * How a starter is remembered in [StarterPrefs]: a spending name as it always was, a
         * money-in name with an `in:` prefix, so deleting the money-in "Other"… cannot also
         * be read as deleting the spending one.
         */
        fun starterKey(forMoneyIn: Boolean, name: String): String =
            (if (forMoneyIn) "in:" else "") + name.trim().lowercase()

        private fun build(context: Context): SikaDatabase =
            Room.databaseBuilder(context, SikaDatabase::class.java, NAME)
                .addMigrations(*Migrations.ALL)
                // ⚠ **No `fallbackToDestructiveMigration()`.** It is the usual shortcut and
                // it means "if the schema changed, delete everything and start over" — on a
                // ledger whose whole value is months of history, and whose labels are the
                // one thing that cannot be rebuilt from the SMS inbox. If a future version
                // bumps the schema without a migration, this must fail loudly at build time
                // rather than wipe the user's data at runtime.
                .build()

        /**
         * The starters, seeded on first run. `Other` is last and protected.
         *
         * ⚠ **Mutalib's list, 2026-09-03**: Rent and Sent home came out; Utility bills and
         * Groceries went in. Groceries was in this comment but never in the code until
         * 2026-12-06, and Printing had stayed in the code though the comment said it came out
         * (review S9). His answer that day: keep Printing AND add Groceries.
         *
         * ⚠ **Changing this does NOT change a phone that already exists.** Seeding runs once,
         * on first launch, so anyone already carrying Rent or Printing keeps them — and
         * `categoryColor`/`categoryIcon` still know how to draw all three, deliberately. A
         * default list is what a new install starts with, not a list of what is allowed.
         */
        val SEED_CATEGORIES = listOf(
            "Food", "Transport", "Data", "Airtime", "Groceries", "Provisions", "Printing",
            "Utility bills",
        ).mapIndexed { i, name ->
            CategoryEntity(name = name, sortOrder = i, isDefault = true)
        } + CategoryEntity(
            name = "Other",
            sortOrder = 99,
            isDefault = true,
            isProtected = true,
        )

        /**
         * The money-in starters (PLAN I1). Mutalib picked the idea of the list on 2026-12-06;
         * the names are mine, and he can rename by adding his own and putting these away.
         * Seeded whether or not the switch is on, so turning it on never meets an empty list.
         */
        val SEED_MONEY_IN = listOf("Allowance", "From family", "Refund", "Work").mapIndexed { i, name ->
            CategoryEntity(name = name, sortOrder = i, isDefault = true, forMoneyIn = true)
        } + CategoryEntity(
            name = "Other",
            sortOrder = 99,
            isDefault = true,
            isProtected = true,
            forMoneyIn = true,
        )
    }
}
