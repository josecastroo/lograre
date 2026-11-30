package com.lograre.app.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import com.lograre.app.data.local.entity.TrackedAppEntity
import com.lograre.app.data.local.entity.toDomain
import com.lograre.app.domain.model.AppLimitMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class DatabaseMigrationTest {

    @Test
    fun `MIGRATION_1_2 targets version 1 to 2 and adds mode column defaulting to PIN`() {
        val executedSql = mutableListOf<String>()
        val dbProxy = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                executedSql.add(args[0] as String)
            }
            null
        } as SupportSQLiteDatabase

        assertEquals(1, LograreDatabase.MIGRATION_1_2.startVersion)
        assertEquals(2, LograreDatabase.MIGRATION_1_2.endVersion)

        LograreDatabase.MIGRATION_1_2.migrate(dbProxy)

        assertEquals(listOf(LograreDatabase.MIGRATION_1_2_SQL), executedSql)
        assertTrue(LograreDatabase.MIGRATION_1_2_SQL.contains("ALTER TABLE tracked_apps"))
        assertTrue(LograreDatabase.MIGRATION_1_2_SQL.contains("DEFAULT 'PIN'"))
    }

    @Test
    fun `MIGRATION_2_3 targets version 2 to 3 and creates open_attempts table and index`() {
        val executedSql = mutableListOf<String>()
        val dbProxy = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                executedSql.add(args[0] as String)
            }
            null
        } as SupportSQLiteDatabase

        assertEquals(2, LograreDatabase.MIGRATION_2_3.startVersion)
        assertEquals(3, LograreDatabase.MIGRATION_2_3.endVersion)

        LograreDatabase.MIGRATION_2_3.migrate(dbProxy)

        assertEquals(
            listOf(
                LograreDatabase.MIGRATION_2_3_CREATE_TABLE_SQL,
                LograreDatabase.MIGRATION_2_3_CREATE_INDEX_SQL
            ),
            executedSql
        )
        assertTrue(LograreDatabase.MIGRATION_2_3_CREATE_TABLE_SQL.contains("open_attempts"))
    }

    @Test
    fun `legacy rows and unknown storage values default safely to PIN mode`() {
        val entity = TrackedAppEntity(
            packageName = "com.instagram.android",
            dailyLimitMinutes = 30
        )
        assertEquals(AppLimitMode.PIN.storageValue, entity.mode)
        assertEquals(AppLimitMode.PIN, entity.toDomain().mode)

        assertEquals(AppLimitMode.PIN, AppLimitMode.fromStorageValue("PIN"))
        assertEquals(AppLimitMode.PAUSE_ON_EXPIRY, AppLimitMode.fromStorageValue("PAUSE_ON_EXPIRY"))
        assertEquals(AppLimitMode.PAUSE_ON_OPEN, AppLimitMode.fromStorageValue("PAUSE_ON_OPEN"))
        assertEquals(AppLimitMode.PIN, AppLimitMode.fromStorageValue(null))
        assertEquals(AppLimitMode.PIN, AppLimitMode.fromStorageValue("UNKNOWN_MODE"))
    }
}
