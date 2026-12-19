package ir.cognitivekernel.androidlog.data

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Entity(tableName = "missed_calls", indices = [Index(value = ["callLogId"], unique = true)])
data class MissedCall(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val callLogId: Long,
    val ownerNumber: String,
    val callerNumber: String,
    val callerName: String?,
    val callTimeEpochMs: Long,
    val synced: Boolean = false,
    val direction: String = "INCOMING",
    val status: String = "MISSED"
)

@Dao
interface MissedCallDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(call: MissedCall): Long
    @Query("SELECT * FROM missed_calls WHERE synced = 0 ORDER BY callTimeEpochMs LIMIT 200") suspend fun pending(): List<MissedCall>
    @Query("UPDATE missed_calls SET synced = 1 WHERE id IN (:ids)") suspend fun markSynced(ids: List<Long>)
    @Query("SELECT COUNT(*) FROM missed_calls") suspend fun count(): Int
    @Query("SELECT COUNT(*) FROM missed_calls WHERE synced = 0") suspend fun countPending(): Int
    @Query("SELECT COUNT(*) FROM missed_calls WHERE synced = 1") suspend fun countSynced(): Int
}

@Database(entities = [MissedCall::class], version = 2, exportSchema = true)
abstract class CallDatabase : RoomDatabase() {
    abstract fun missedCallDao(): MissedCallDao

    companion object {
        @Volatile private var INSTANCE: CallDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE missed_calls ADD COLUMN direction TEXT NOT NULL DEFAULT 'INCOMING'")
                db.execSQL("ALTER TABLE missed_calls ADD COLUMN status TEXT NOT NULL DEFAULT 'MISSED'")
            }
        }

        fun get(context: Context): CallDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(
                context.applicationContext, CallDatabase::class.java, "android-log.db"
            ).addMigrations(MIGRATION_1_2).build().also { INSTANCE = it }
        }
    }
}
