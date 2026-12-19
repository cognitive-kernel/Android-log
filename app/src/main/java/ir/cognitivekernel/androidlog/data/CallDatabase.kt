package ir.cognitivekernel.androidlog.data

import android.content.Context
import androidx.room.*

@Entity(tableName = "missed_calls", indices = [Index(value = ["callLogId"], unique = true)])
data class MissedCall(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val callLogId: Long,
    val ownerNumber: String,
    val callerNumber: String,
    val callerName: String?,
    val callTimeEpochMs: Long,
    val synced: Boolean = false
)

@Dao
interface MissedCallDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(call: MissedCall): Long
    @Query("SELECT * FROM missed_calls WHERE synced = 0 ORDER BY callTimeEpochMs LIMIT 200") suspend fun pending(): List<MissedCall>
    @Query("UPDATE missed_calls SET synced = 1 WHERE id IN (:ids)") suspend fun markSynced(ids: List<Long>)
    @Query("SELECT COUNT(*) FROM missed_calls") suspend fun count(): Int
}

@Database(entities = [MissedCall::class], version = 1, exportSchema = true)
abstract class CallDatabase : RoomDatabase() {
    abstract fun missedCallDao(): MissedCallDao
    companion object {
        @Volatile private var INSTANCE: CallDatabase? = null
        fun get(context: Context): CallDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(context.applicationContext, CallDatabase::class.java, "android-log.db").build().also { INSTANCE = it }
        }
    }
}
