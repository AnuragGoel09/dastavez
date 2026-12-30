package com.anurag.dastavez.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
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
)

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

@Database(entities = [DocumentEntity::class], version = 1, exportSchema = false)
abstract class DastavezDatabase : RoomDatabase() {
    abstract fun documents(): DocumentDao
}
