package ar.edu.dai.robotmonitor.local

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
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "robots")
data class RobotEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sector: String,
    val battery: Int,
    val status: String,
    val updatedAt: Long
)

/**
 * Fila única que registra la última consulta HTTP exitosa.
 * Permite distinguir, incluso tras la muerte del proceso, "nunca se obtuvo la flota"
 * (tabla de robots vacía sin sincronización) de "flota vacía confirmada" (tabla vacía con sincronización).
 */
@Entity(tableName = "sync_info")
data class SyncInfoEntity(
    @PrimaryKey val id: Int = SINGLE_ROW,
    val lastSuccessAt: Long
) {
    companion object { const val SINGLE_ROW = 0 }
}

@Dao
abstract class RobotDao {
    @Query("SELECT * FROM robots ORDER BY id")
    abstract fun observarTodos(): Flow<List<RobotEntity>>

    @Query("SELECT * FROM sync_info WHERE id = 0")
    abstract fun observarSync(): Flow<SyncInfoEntity?>

    @Query("DELETE FROM robots")
    protected abstract suspend fun eliminarTodos()

    @Insert(onConflict = OnConflictStrategy.ABORT)
    protected abstract suspend fun insertarTodos(robots: List<RobotEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun guardarSync(info: SyncInfoEntity)

    /**
     * Reemplazo atómico de la representación completa de la flota.
     * Si cualquier paso falla (por ejemplo IDs duplicados con ABORT), se revierte todo
     * y se conserva la última información válida.
     */
    @Transaction
    open suspend fun reemplazarFlota(robots: List<RobotEntity>, syncAt: Long) {
        eliminarTodos()
        insertarTodos(robots)
        guardarSync(SyncInfoEntity(lastSuccessAt = syncAt))
    }
}

@Database(entities = [RobotEntity::class, SyncInfoEntity::class], version = 2, exportSchema = false)
abstract class RobotDatabase : RoomDatabase() {
    abstract fun robotDao(): RobotDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `sync_info` (`id` INTEGER NOT NULL, " +
                        "`lastSuccessAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
            }
        }

        @Volatile private var instance: RobotDatabase? = null
        fun get(context: Context): RobotDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext,
                RobotDatabase::class.java, "robots.db")
                .addMigrations(MIGRATION_1_2)
                .build().also { instance = it }
        }
    }
}
