package com.lograre.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.lograre.app.data.local.dao.TrackedAppDao
import com.lograre.app.data.local.dao.TrustedClockDao
import com.lograre.app.data.local.entity.TrackedAppEntity
import com.lograre.app.data.local.entity.TrustedClockStateEntity

@Database(
    entities = [
        TrackedAppEntity::class,
        TrustedClockStateEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class LograreDatabase : RoomDatabase() {

    abstract fun trackedAppDao(): TrackedAppDao

    abstract fun trustedClockDao(): TrustedClockDao

    companion object {
        private const val DATABASE_NAME = "lograre.db"

        const val MIGRATION_1_2_SQL =
            "ALTER TABLE tracked_apps ADD COLUMN mode TEXT NOT NULL DEFAULT 'PIN'"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(MIGRATION_1_2_SQL)
            }
        }

        fun create(context: Context): LograreDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                LograreDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
