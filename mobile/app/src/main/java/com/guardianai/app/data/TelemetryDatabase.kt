package com.guardianai.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.Index
import androidx.room.migration.Migration
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import net.sqlcipher.database.SupportFactory

@Entity(
    tableName = "usage_events",
    indices = [Index(value = ["packageName", "dayKey"], unique = true)],
)
data class LocalUsageEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val appName: String,
    val packageName: String,
    val category: String,
    val durationMins: Int,
    val launchCount: Int? = null,
    val recordedAt: Long,
    val dayKey: String,
    val synced: Boolean = false,
)

@Entity(tableName = "daily_device_stats")
data class DailyDeviceStatEntity(
    @PrimaryKey val dayKey: String,
    val unlockCount: Int,
    val updatedAt: Long,
)

@Entity(tableName = "usage_snapshots", primaryKeys = ["packageName", "dayKey"])
data class UsageSnapshot(
    val packageName: String,
    val dayKey: String,
    val cumulativeTimeMs: Long,
    val uploaded: Boolean = false,
)

@Entity(tableName = "cached_policies", primaryKeys = ["childUserId", "packageName"])
data class CachedPolicyEntity(
    val childUserId: Int,
    val packageName: String,
    val appName: String,
    val timeLimitMins: Int?,
    val isBlocked: Boolean,
    val updatedAt: String,
)

@Entity(tableName = "cached_family_rules")
data class CachedFamilyRulesEntity(
    @PrimaryKey val childUserId: Int,
    val schedulesJson: String,
    val smartExceptionsJson: String,
    val instantLocked: Boolean,
    val ageGroup: String,
    val updatedAt: Long,
)

@Dao
interface TelemetryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyEvent(event: LocalUsageEvent)

    @Query("SELECT * FROM usage_events WHERE dayKey = :dayKey ORDER BY durationMins DESC")
    fun observeDailyEvents(dayKey: String): Flow<List<LocalUsageEvent>>

    @Query("SELECT * FROM usage_events WHERE dayKey = :dayKey")
    suspend fun eventsForDay(dayKey: String): List<LocalUsageEvent>

    @Upsert
    suspend fun saveDailyDeviceStat(stat: DailyDeviceStatEntity)

    @Query("SELECT * FROM daily_device_stats WHERE dayKey = :dayKey")
    suspend fun dailyDeviceStatForDay(dayKey: String): DailyDeviceStatEntity?

    @Query("SELECT * FROM daily_device_stats WHERE dayKey = :dayKey")
    fun observeDailyDeviceStat(dayKey: String): Flow<DailyDeviceStatEntity?>

    @Query("DELETE FROM usage_events WHERE packageName = :packageName AND dayKey = :dayKey")
    suspend fun deleteDailyEvent(packageName: String, dayKey: String)

    @Query("SELECT * FROM usage_snapshots WHERE dayKey = :dayKey")
    suspend fun snapshotsForDay(dayKey: String): List<UsageSnapshot>

    @Query("DELETE FROM usage_snapshots WHERE packageName = :packageName AND dayKey = :dayKey")
    suspend fun deleteSnapshot(packageName: String, dayKey: String)

    @Query("SELECT * FROM usage_events WHERE synced = 0 ORDER BY recordedAt ASC LIMIT :limit")
    suspend fun pendingEvents(limit: Int): List<LocalUsageEvent>

    @Query("UPDATE usage_events SET synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)

    @Upsert
    suspend fun saveSnapshot(snapshot: UsageSnapshot)

    @Query(
        "UPDATE usage_snapshots SET uploaded = 1 " +
            "WHERE packageName = :packageName AND dayKey = :dayKey",
    )
    suspend fun markSnapshotUploaded(packageName: String, dayKey: String)

    @Query("SELECT * FROM cached_policies WHERE childUserId = :childUserId ORDER BY appName")
    fun observePolicies(childUserId: Int): Flow<List<CachedPolicyEntity>>

    @Query("SELECT * FROM cached_policies WHERE childUserId = :childUserId ORDER BY packageName")
    suspend fun policiesForChild(childUserId: Int): List<CachedPolicyEntity>

    @Query(
        "SELECT * FROM cached_policies " +
            "WHERE childUserId = :childUserId AND packageName = :packageName",
    )
    suspend fun getPolicy(childUserId: Int, packageName: String): CachedPolicyEntity?

    @Query(
        "SELECT * FROM cached_policies WHERE childUserId = :childUserId AND " +
            "(isBlocked = 1 OR timeLimitMins IS NOT NULL) ORDER BY appName",
    )
    suspend fun activePolicies(childUserId: Int): List<CachedPolicyEntity>

    @Upsert
    suspend fun savePolicies(policies: List<CachedPolicyEntity>)

    @Query("DELETE FROM cached_policies WHERE childUserId = :childUserId")
    suspend fun deletePolicies(childUserId: Int)

    @Query("SELECT * FROM cached_family_rules WHERE childUserId = :childUserId")
    suspend fun getFamilyRules(childUserId: Int): CachedFamilyRulesEntity?

    @Query("SELECT * FROM cached_family_rules WHERE childUserId = :childUserId")
    fun observeFamilyRules(childUserId: Int): Flow<CachedFamilyRulesEntity?>

    @Upsert
    suspend fun saveFamilyRules(rules: CachedFamilyRulesEntity)

    @Transaction
    suspend fun replacePolicies(childUserId: Int, policies: List<CachedPolicyEntity>) {
        deletePolicies(childUserId)
        if (policies.isNotEmpty()) savePolicies(policies)
    }
}

@Database(
    entities = [
        LocalUsageEvent::class,
        UsageSnapshot::class,
        CachedPolicyEntity::class,
        CachedFamilyRulesEntity::class,
        DailyDeviceStatEntity::class,
    ],
    version = 6,
    exportSchema = false,
)
abstract class TelemetryDatabase : RoomDatabase() {
    abstract fun telemetryDao(): TelemetryDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS cached_policies (" +
                        "childUserId INTEGER NOT NULL, " +
                        "packageName TEXT NOT NULL, " +
                        "appName TEXT NOT NULL, " +
                        "timeLimitMins INTEGER, " +
                        "isBlocked INTEGER NOT NULL, " +
                        "updatedAt TEXT NOT NULL, " +
                        "PRIMARY KEY(childUserId, packageName))",
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE usage_events_daily (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "appName TEXT NOT NULL, " +
                        "packageName TEXT NOT NULL, " +
                        "category TEXT NOT NULL, " +
                        "durationMins INTEGER NOT NULL, " +
                        "recordedAt INTEGER NOT NULL, " +
                        "dayKey TEXT NOT NULL, " +
                        "synced INTEGER NOT NULL)",
                )
                database.execSQL(
                    "INSERT INTO usage_events_daily " +
                        "(id, appName, packageName, category, durationMins, recordedAt, dayKey, synced) " +
                        "SELECT MIN(id), MAX(appName), packageName, MAX(category), " +
                        "SUM(durationMins), MAX(recordedAt), " +
                        "date(recordedAt / 1000, 'unixepoch', 'localtime'), " +
                        "CASE WHEN date(recordedAt / 1000, 'unixepoch', 'localtime') = " +
                        "date('now', 'localtime') THEN 0 ELSE 1 END " +
                        "FROM usage_events " +
                        "GROUP BY packageName, date(recordedAt / 1000, 'unixepoch', 'localtime')",
                )
                database.execSQL("DROP TABLE usage_events")
                database.execSQL("ALTER TABLE usage_events_daily RENAME TO usage_events")
                database.execSQL(
                    "CREATE UNIQUE INDEX index_usage_events_packageName_dayKey " +
                        "ON usage_events(packageName, dayKey)",
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "ALTER TABLE usage_snapshots ADD COLUMN uploaded INTEGER NOT NULL DEFAULT 0",
                )
                database.execSQL(
                    "UPDATE usage_snapshots SET uploaded = 1 WHERE EXISTS (" +
                        "SELECT 1 FROM usage_events " +
                        "WHERE usage_events.packageName = usage_snapshots.packageName " +
                        "AND usage_events.dayKey = usage_snapshots.dayKey " +
                        "AND usage_events.synced = 1)",
                )
            }

        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS cached_family_rules (" +
                        "childUserId INTEGER NOT NULL, " +
                        "schedulesJson TEXT NOT NULL, " +
                        "smartExceptionsJson TEXT NOT NULL, " +
                        "instantLocked INTEGER NOT NULL, " +
                        "ageGroup TEXT NOT NULL, " +
                        "updatedAt INTEGER NOT NULL, " +
                        "PRIMARY KEY(childUserId))",
                )
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE usage_events ADD COLUMN launchCount INTEGER")
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS daily_device_stats (" +
                        "dayKey TEXT NOT NULL, " +
                        "unlockCount INTEGER NOT NULL, " +
                        "updatedAt INTEGER NOT NULL, " +
                        "PRIMARY KEY(dayKey))",
                )
            }
        }

        fun create(context: Context, passphrase: ByteArray): TelemetryDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                TelemetryDatabase::class.java,
                "guardian_telemetry.db",
            )
                .openHelperFactory(SupportFactory(passphrase))
                .addMigrations(MIGRATION_1_2)
                .addMigrations(MIGRATION_2_3)
                .addMigrations(MIGRATION_3_4)
                .addMigrations(MIGRATION_4_5)
                .addMigrations(MIGRATION_5_6)
                .build()
    }
}
