package com.lograre.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.lograre.app.data.local.dao.OpenAttemptDao
import com.lograre.app.data.local.dao.TrackedAppDao
import com.lograre.app.data.local.dao.TrustedClockDao
import com.lograre.app.data.local.entity.OpenAttemptEntity
import com.lograre.app.data.local.entity.TrackedAppEntity
import com.lograre.app.data.local.entity.TrustedClockStateEntity

@Database(
    entities = [
        TrackedAppEntity::class,
        TrustedClockStateEntity::class,
        OpenAttemptEntity::class
    ],
    version = 3,
    exportSchema = true
)
abstract class LograreDatabase : RoomDatabase() {

    abstract fun trackedAppDao(): TrackedAppDao

    abstract fun trustedClockDao(): TrustedClockDao

    abstract fun openAttemptDao(): OpenAttemptDao

    companion object {
        private const val DATABASE_NAME = "lograre.db"

        const val MIGRATION_1_2_SQL =
            "ALTER TABLE tracked_apps ADD COLUMN mode TEXT NOT NULL DEFAULT 'PIN'"

        const val MIGRATION_2_3_CREATE_TABLE_SQL =
            "CREATE TABLE IF NOT EXISTS `open_attempts` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`packageName` TEXT NOT NULL, " +
                "`attemptTimestampUtcMillis` INTEGER NOT NULL)"

        const val MIGRATION_2_3_CREATE_INDEX_SQL =
            "CREATE INDEX IF NOT EXISTS `index_open_attempts_packageName_attemptTimestampUtcMillis` " +
                "ON `open_attempts` (`packageName`, `attemptTimestampUtcMillis`)"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(MIGRATION_1_2_SQL)
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(MIGRATION_2_3_CREATE_TABLE_SQL)
                db.execSQL(MIGRATION_2_3_CREATE_INDEX_SQL)
            }
        }

        fun create(context: Context): LograreDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                LograreDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
    }
}
