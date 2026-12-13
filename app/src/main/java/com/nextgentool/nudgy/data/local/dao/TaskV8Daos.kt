package com.nextgentool.nudgy.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.nextgentool.nudgy.data.local.entity.SavedViewEntity
import com.nextgentool.nudgy.data.local.entity.TaskAttachmentEntity
import com.nextgentool.nudgy.data.local.entity.TaskTemplateEntity
import kotlinx.coroutines.flow.Flow

/**
 * Sprint 1-1 — DAOs for the surviving MIGRATION_7_8 tables (spec §4;
 * tag/project DAOs went with their tables in MIGRATION_17_18).
 * Every query is scoped by userId: views, attachments and templates
 * are per-user data, and a shared device must never leak one user's
 * rows into another's list.
 */
@Dao
interface SavedViewDao {
    @Query("SELECT * FROM saved_views WHERE userId = :userId ORDER BY createdAtEpochMillis ASC")
    fun getSavedViewsFlow(userId: String): Flow<List<SavedViewEntity>>

    @Query("SELECT * FROM saved_views WHERE userId = :userId ORDER BY createdAtEpochMillis ASC")
    suspend fun getSavedViewsOnce(userId: String): List<SavedViewEntity>

    @Query("SELECT * FROM saved_views WHERE id = :id AND userId = :userId LIMIT 1")
    suspend fun getSavedViewById(userId: String, id: String): SavedViewEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSavedView(view: SavedViewEntity)

    @Query("DELETE FROM saved_views WHERE id = :id AND userId = :userId")
    suspend fun deleteSavedViewById(userId: String, id: String)
}

/** One task's attachment count (task-row paperclip marker). */
data class AttachmentCount(
    val taskId: String,
    val count: Int
)

@Dao
interface TaskAttachmentDao {
    @Query("SELECT * FROM task_attachments WHERE taskId = :taskId ORDER BY createdAtEpochMillis ASC")
    fun getAttachmentsForTaskFlow(taskId: String): Flow<List<TaskAttachmentEntity>>

    /**
     * Attachment counts for every task of [userId] that has files
     * (tasks with none are absent — callers default to 0). Joins
     * through `tasks` on purpose: a guest→sign-in flip reassigns
     * task rows but not `task_attachments.userId`, so scoping by the
     * attachment row's own userId would go stale; the task's userId
     * is the live one.
     */
    @Query(
        "SELECT a.taskId AS taskId, COUNT(*) AS count " +
            "FROM task_attachments a INNER JOIN tasks t ON t.id = a.taskId " +
            "WHERE t.userId = :userId GROUP BY a.taskId"
    )
    fun observeAttachmentCounts(userId: String): Flow<List<AttachmentCount>>

    @Query("SELECT * FROM task_attachments WHERE taskId = :taskId ORDER BY createdAtEpochMillis ASC")
    suspend fun getAttachmentsForTaskOnce(taskId: String): List<TaskAttachmentEntity>

    @Query("SELECT * FROM task_attachments WHERE id = :id LIMIT 1")
    suspend fun getAttachmentById(id: String): TaskAttachmentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAttachment(attachment: TaskAttachmentEntity)

    @Query("DELETE FROM task_attachments WHERE id = :id")
    suspend fun deleteAttachmentById(id: String)

    @Query("DELETE FROM task_attachments WHERE taskId = :taskId")
    suspend fun deleteAttachmentsForTask(taskId: String)
}

@Dao
interface TaskTemplateDao {
    @Query("SELECT * FROM task_templates WHERE userId = :userId ORDER BY name COLLATE NOCASE ASC")
    fun getTemplatesFlow(userId: String): Flow<List<TaskTemplateEntity>>

    @Query("SELECT * FROM task_templates WHERE id = :id AND userId = :userId LIMIT 1")
    suspend fun getTemplateById(userId: String, id: String): TaskTemplateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTemplate(template: TaskTemplateEntity)

    @Query("DELETE FROM task_templates WHERE id = :id AND userId = :userId")
    suspend fun deleteTemplateById(userId: String, id: String)
}
