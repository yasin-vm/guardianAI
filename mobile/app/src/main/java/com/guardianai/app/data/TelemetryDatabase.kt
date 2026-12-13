package com.guardianai.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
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

@Entity(tableName = "usage_events")
data class LocalUsageEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val appName: String,
    val packageName: String,
    val category: String,
    val durationMins: Int,
    val recordedAt: Long,
    val synced: Boolean = false,
)

@Entity(tableName = "usage_snapshots", primaryKeys = ["packageName", "dayKey"])
data class UsageSnapshot(
    val packageName: String,
    val dayKey: String,
    val cumulativeTimeMs: Long,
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

@Dao
interface TelemetryDao {
    @Insert
    suspend fun insertEvent(event: LocalUsageEvent)

    @Query("SELECT * FROM usage_events ORDER BY recordedAt DESC LIMIT 100")
    fun observeRecentEvents(): Flow<List<LocalUsageEvent>>

    @Query("SELECT * FROM usage_events WHERE synced = 0 ORDER BY recordedAt ASC LIMIT :limit")
    suspend fun pendingEvents(limit: Int): List<LocalUsageEvent>

    @Query("UPDATE usage_events SET synced = 1 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<Long>)

    @Query(
        "SELECT * FROM usage_snapshots " +
            "WHERE packageName = :packageName AND dayKey = :dayKey",
    )
    suspend fun getSnapshot(packageName: String, dayKey: String): UsageSnapshot?

    @Upsert
    suspend fun saveSnapshot(snapshot: UsageSnapshot)

    @Query("SELECT * FROM cached_policies WHERE childUserId = :childUserId ORDER BY appName")
    fun observePolicies(childUserId: Int): Flow<List<CachedPolicyEntity>>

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

    @Transaction
    suspend fun replacePolicies(childUserId: Int, policies: List<CachedPolicyEntity>) {
        deletePolicies(childUserId)
        if (policies.isNotEmpty()) savePolicies(policies)
    }
}

@Database(
    entities = [LocalUsageEvent::class, UsageSnapshot::class, CachedPolicyEntity::class],
    version = 2,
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

        fun create(context: Context, passphrase: ByteArray): TelemetryDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                TelemetryDatabase::class.java,
                "guardian_telemetry.db",
            )
                .openHelperFactory(SupportFactory(passphrase))
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
