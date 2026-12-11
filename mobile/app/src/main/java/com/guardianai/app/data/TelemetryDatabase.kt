package com.guardianai.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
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
}

@Database(
    entities = [LocalUsageEvent::class, UsageSnapshot::class],
    version = 1,
    exportSchema = false,
)
abstract class TelemetryDatabase : RoomDatabase() {
    abstract fun telemetryDao(): TelemetryDao

    companion object {
        fun create(context: Context, passphrase: ByteArray): TelemetryDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                TelemetryDatabase::class.java,
                "guardian_telemetry.db",
            )
                .openHelperFactory(SupportFactory(passphrase))
                .build()
    }
}
