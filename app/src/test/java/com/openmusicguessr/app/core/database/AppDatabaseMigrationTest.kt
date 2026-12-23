package com.openmusicguessr.app.core.database

import androidx.sqlite.db.SupportSQLiteDatabase
import io.mockk.mockk
import io.mockk.verify
import org.junit.Test

class AppDatabaseMigrationTest {

    @Test
    fun `migration 1 to 2 creates the offline download table and index`() {
        val database = mockk<SupportSQLiteDatabase>(relaxed = true)

        AppDatabase.MIGRATION_1_2.migrate(database)

        verify {
            database.execSQL(
                match { sql ->
                    sql.contains("CREATE TABLE IF NOT EXISTS `offline_downloads`") &&
                        sql.contains("PRIMARY KEY(`sku`, `cardNumber`)") &&
                        sql.contains("`contentUri` TEXT NOT NULL") &&
                        sql.contains("`quality` TEXT NOT NULL")
                },
            )
        }
        verify {
            database.execSQL(
                match { sql ->
                    sql.contains("CREATE INDEX IF NOT EXISTS `index_offline_downloads_sku`")
                },
            )
        }
    }
}
