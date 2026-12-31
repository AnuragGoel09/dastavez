package com.anurag.dastavez.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "documents", indices = [Index(value = ["sha256"], unique = true)])
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val category: String,
    val type: String,
    val storedName: String,
    val mimeType: String,
    val sha256: String,
    val text: String,
    val vehicleNumber: String?,
    val expiryEpochDay: Long?,
    val favourite: Boolean = false,
    val addedAt: Long = System.currentTimeMillis(),
    /** The user picked this one from several copies. */
    @ColumnInfo(defaultValue = "0") val chosenAsMain: Boolean = false,
    /** The user said that this is not a copy of another document. */
    @ColumnInfo(defaultValue = "0") val standsAlone: Boolean = false,
)

/** What the app knows about a file on the phone. The file itself is never changed. */
@Entity(tableName = "found_files", indices = [Index(value = ["sha256"])])
data class FoundFileEntity(
    @PrimaryKey val path: String,
    val size: Long,
    val modified: Long,
    val sha256: String,
    val status: String,
    val title: String = "",
    val category: String = "",
    val type: String = "",
    val text: String = "",
    val vehicleNumber: String? = null,
    val expiryEpochDay: Long? = null,
    val foundAt: Long = System.currentTimeMillis(),
    /** A [com.anurag.dastavez.core.meaning.Confidence] name, or empty for files found by older versions. */
    @ColumnInfo(defaultValue = "") val confidence: String = "",
    /** The other possible type, when the rules and the model disagree. */
    @ColumnInfo(defaultValue = "") val alternative: String = "",
    /** Who recognized it: a Classification.Source name. */
    @ColumnInfo(defaultValue = "") val source: String = "",
) {
    companion object {
        const val SUGGESTED = "SUGGESTED" // The rules recognized it.
        const val UNSURE = "UNSURE" // A document, but of an unknown kind.
        const val SAVED = "SAVED"
        const val IGNORED = "IGNORED"
        const val DUPLICATE = "DUPLICATE"
        const val NOT_DOCUMENT = "NOT_DOCUMENT" // An ordinary photo.
    }
}

val FoundFileEntity.name: String get() = path.substringAfterLast('/')

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents ORDER BY favourite DESC, title COLLATE NOCASE")
    fun observeAll(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents")
    suspend fun getAll(): List<DocumentEntity>

    @Query("SELECT * FROM documents WHERE sha256 = :hash LIMIT 1")
    suspend fun findByHash(hash: String): DocumentEntity?

    @Insert
    suspend fun insert(document: DocumentEntity): Long

    @Update
    suspend fun update(document: DocumentEntity)

    @Delete
    suspend fun delete(document: DocumentEntity)
}

@Dao
interface FoundFileDao {
    /** For lists. The text is left out, because hundreds of files with their text would fill the memory. */
    @Query(
        "SELECT path, size, modified, sha256, status, title, category, type, '' AS text, vehicleNumber, expiryEpochDay, foundAt, " +
            "confidence, alternative, source FROM found_files WHERE status IN ('SUGGESTED', 'UNSURE') ORDER BY modified DESC",
    )
    fun observeWaiting(): Flow<List<FoundFileEntity>>

    @Query("SELECT * FROM found_files WHERE path = :path")
    suspend fun find(path: String): FoundFileEntity?

    @Query("SELECT path, size, modified FROM found_files")
    suspend fun stamps(): List<FoundStamp>

    @Query("SELECT * FROM found_files WHERE sha256 = :hash AND status != 'DUPLICATE' LIMIT 1")
    suspend fun findByHash(hash: String): FoundFileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(file: FoundFileEntity)

    @Query("UPDATE found_files SET status = :status WHERE path IN (:paths)")
    suspend fun setStatus(paths: List<String>, status: String)

    @Query("UPDATE found_files SET status = 'SAVED' WHERE sha256 = :hash")
    suspend fun markSaved(hash: String)

    /** Puts a file back in the list after an automatic save is undone. Weak confidence stops it being saved again. */
    @Query("UPDATE found_files SET status = 'SUGGESTED', confidence = 'WEAK' WHERE sha256 = :hash AND status = 'SAVED' AND category != ''")
    suspend fun reopen(hash: String)

    /** [words] must not hold % or _, which have a special meaning here. */
    @Query("SELECT path FROM found_files WHERE status IN ('SUGGESTED', 'UNSURE') AND text LIKE '%' || :words || '%'")
    suspend fun waitingWithText(words: String): List<String>

    @Query("SELECT path FROM found_files WHERE status = :status")
    suspend fun pathsWithStatus(status: String): List<String>

    @Query("DELETE FROM found_files WHERE path = :path")
    suspend fun delete(path: String)

    @Query("DELETE FROM found_files WHERE sha256 = :hash AND status = 'DUPLICATE'")
    suspend fun forgetDuplicates(hash: String)

    @Query("DELETE FROM found_files WHERE sha256 LIKE 'unreadable:%'")
    suspend fun forgetUnreadable()

    @Query("DELETE FROM found_files WHERE status = 'IGNORED'")
    suspend fun forgetIgnored()
}

data class FoundStamp(val path: String, val size: Long, val modified: Long)

@Database(entities = [DocumentEntity::class, FoundFileEntity::class], version = 3, exportSchema = false)
abstract class DastavezDatabase : RoomDatabase() {
    abstract fun documents(): DocumentDao
    abstract fun foundFiles(): FoundFileDao

    companion object {
        /** Keeps everything saved with versions 0.2 and 0.3. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `documents` ADD COLUMN `chosenAsMain` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `documents` ADD COLUMN `standsAlone` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `found_files` ADD COLUMN `confidence` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `found_files` ADD COLUMN `alternative` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `found_files` ADD COLUMN `source` TEXT NOT NULL DEFAULT ''")
            }
        }

        /** Keeps the documents saved with version 0.1. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `found_files` (`path` TEXT NOT NULL, `size` INTEGER NOT NULL, " +
                        "`modified` INTEGER NOT NULL, `sha256` TEXT NOT NULL, `status` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                        "`category` TEXT NOT NULL, `type` TEXT NOT NULL, `text` TEXT NOT NULL, `vehicleNumber` TEXT, " +
                        "`expiryEpochDay` INTEGER, `foundAt` INTEGER NOT NULL, PRIMARY KEY(`path`))",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_found_files_sha256` ON `found_files` (`sha256`)")
            }
        }
    }
}
