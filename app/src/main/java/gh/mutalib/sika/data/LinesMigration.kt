package gh.mutalib.sika.data

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * Schema 16 (PLAN A2, several accounts from one sender): the SIM a text came in on, which of its
 * sender's accounts a row is on, and the `lines` table. Every existing row stays on line 0, where one
 * account always was; the next inbox sweep fills in the SIM. The CREATE is Room's own from `16.json`.
 */
internal val MIGRATION_15_16 = object : Migration(15, 16) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `transactions` ADD COLUMN `simId` INTEGER")
        connection.execSQL("ALTER TABLE `transactions` ADD COLUMN `line` INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE `transactions` ADD COLUMN `lineBy` TEXT")
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `lines` (`chain` TEXT NOT NULL, `line` INTEGER NOT NULL, `name` TEXT, " +
                "`ticked` INTEGER NOT NULL, `state` TEXT NOT NULL, `sims` TEXT NOT NULL, PRIMARY KEY(`chain`, `line`))",
        )
    }
}
