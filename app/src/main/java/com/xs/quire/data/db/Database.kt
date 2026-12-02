package com.xs.quire.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val parentId: String?,
    val position: Int,
    val documentCount: Int,
)

@Entity(tableName = "docs", indices = [Index("folderId"), Index("location")])
data class DocEntity(
    @PrimaryKey val id: String,
    val title: String,
    /** Folder id, or null when the doc lives in a built-in location. */
    val folderId: String?,
    /** "folder", "unsorted", "daily_notes" or "templates". */
    val location: String,
    val createdAt: String?,
    /** Server lastModifiedAt the last time we listed documents. */
    val serverModifiedAt: String?,
    /** Server lastModifiedAt of the version our local copy is based on. Null = never downloaded. */
    val baseModifiedAt: String?,
    val preview: String = "",
    val hasLocalEdits: Boolean = false,
    /** Set when Craft changed the doc while we had unsent edits. */
    val conflict: Boolean = false,
    /** Last push error shown to the user, if any. */
    val syncError: String? = null,
    val lastOpenedAt: Long = 0,
    val localVersion: Long = 0,
)

@Entity(tableName = "search_text", indices = [Index("docId")])
data class SearchRow(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val docId: String,
    val blockId: String,
    /** Page (doc root or sub-page) that contains this block. */
    val pageId: String,
    val text: String,
    val lower: String,
    val isTitle: Boolean,
    val position: Int,
)

@Entity(tableName = "ops", indices = [Index("docId")])
data class OpEntity(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    val docId: String,
    /** update | insert | delete | upload | createDoc */
    val kind: String,
    /** Block id the op targets (for update/delete), or the temp id it creates. */
    val target: String,
    val payload: String,
    val createdAt: Long = System.currentTimeMillis(),
    val failedReason: String? = null,
)

@Entity(tableName = "backups", indices = [Index("docId")])
data class BackupEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val docId: String,
    val title: String,
    val createdAt: Long,
    /** Why it was saved: "before-sync", "conflict-local", "conflict-server". */
    val reason: String,
    val fileName: String,
)

data class SearchHit(
    val docId: String,
    val blockId: String,
    val pageId: String,
    val text: String,
    val isTitle: Boolean,
    val title: String,
)

@Dao
abstract class QuireDao {
    // Folders
    @Query("SELECT * FROM folders ORDER BY position")
    abstract fun foldersFlow(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders")
    abstract suspend fun folders(): List<FolderEntity>

    @Query("DELETE FROM folders")
    abstract suspend fun clearFolders()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertFolders(f: List<FolderEntity>)

    @Transaction
    open suspend fun replaceFolders(f: List<FolderEntity>) {
        clearFolders(); insertFolders(f)
    }

    // Docs
    @Query("SELECT * FROM docs ORDER BY serverModifiedAt DESC")
    abstract fun docsFlow(): Flow<List<DocEntity>>

    @Query("SELECT * FROM docs")
    abstract suspend fun docs(): List<DocEntity>

    @Query("SELECT * FROM docs WHERE id = :id")
    abstract suspend fun doc(id: String): DocEntity?

    @Query("SELECT * FROM docs WHERE id = :id")
    abstract fun docFlow(id: String): Flow<DocEntity?>

    @Upsert
    abstract suspend fun upsertDoc(d: DocEntity)

    @Query("DELETE FROM docs WHERE id = :id")
    abstract suspend fun deleteDoc(id: String)

    @Query("UPDATE docs SET lastOpenedAt = :t WHERE id = :id")
    abstract suspend fun markOpened(id: String, t: Long)

    @Query("UPDATE docs SET localVersion = localVersion + 1 WHERE id = :id")
    abstract suspend fun bumpVersion(id: String)

    // Search
    @Query("DELETE FROM search_text WHERE docId = :docId")
    abstract suspend fun clearSearch(docId: String)

    @Insert
    abstract suspend fun insertSearch(rows: List<SearchRow>)

    @Transaction
    open suspend fun replaceSearch(docId: String, rows: List<SearchRow>) {
        clearSearch(docId); insertSearch(rows)
    }

    @RawQuery
    abstract suspend fun search(q: SupportSQLiteQuery): List<SearchHit>

    // Ops
    @Insert
    abstract suspend fun insertOp(op: OpEntity): Long

    @Upsert
    abstract suspend fun upsertOp(op: OpEntity)

    @Query("SELECT * FROM ops WHERE docId = :docId ORDER BY seq")
    abstract suspend fun ops(docId: String): List<OpEntity>

    @Query("SELECT * FROM ops ORDER BY seq")
    abstract suspend fun allOps(): List<OpEntity>

    @Query("SELECT COUNT(*) FROM ops")
    abstract fun opCount(): Flow<Int>

    @Query("SELECT DISTINCT docId FROM ops")
    abstract suspend fun docsWithOps(): List<String>

    @Query("DELETE FROM ops WHERE seq = :seq")
    abstract suspend fun deleteOp(seq: Long)

    @Query("DELETE FROM ops WHERE docId = :docId")
    abstract suspend fun deleteOpsForDoc(docId: String)

    @Query("UPDATE ops SET docId = :newId WHERE docId = :oldId")
    abstract suspend fun renameOpsDoc(oldId: String, newId: String)

    // Backups
    @Insert
    abstract suspend fun insertBackup(b: BackupEntity): Long

    @Query("SELECT * FROM backups WHERE docId = :docId ORDER BY createdAt DESC")
    abstract fun backupsFlow(docId: String): Flow<List<BackupEntity>>

    @Query("SELECT * FROM backups ORDER BY createdAt DESC")
    abstract fun allBackupsFlow(): Flow<List<BackupEntity>>

    @Query("SELECT * FROM backups WHERE id = :id")
    abstract suspend fun backup(id: Long): BackupEntity?

    @Query("SELECT * FROM backups WHERE docId = :docId ORDER BY createdAt DESC")
    abstract suspend fun backups(docId: String): List<BackupEntity>

    @Query("DELETE FROM backups WHERE id = :id")
    abstract suspend fun deleteBackup(id: Long)
}

@Database(
    entities = [FolderEntity::class, DocEntity::class, SearchRow::class, OpEntity::class, BackupEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class QuireDb : RoomDatabase() {
    abstract fun dao(): QuireDao

    companion object {
        fun create(ctx: Context): QuireDb =
            Room.databaseBuilder(ctx, QuireDb::class.java, "quire.db").build()
    }
}
