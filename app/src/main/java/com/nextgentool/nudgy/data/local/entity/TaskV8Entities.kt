package com.nextgentool.nudgy.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Sprint 1-1 — the MIGRATION_7_8 tables that survive (spec §4).
 * (Tags / task_tags / projects were removed in MIGRATION_17_18 —
 * the PO's 2026-12-13 full-removal decision.)
 *
 * Column order in each entity MUST match the CREATE TABLE statements in
 * MIGRATION_7_8 exactly — Room validates the migrated schema against
 * these entities on open, and a mismatch fails the app start.
 * No @Index declarations: the foreign-key cascades work without them at
 * this scale, and every index would need a matching CREATE INDEX in the
 * migration. (Revisit if a list ever grows past a few hundred rows.)
 */

/**
 * Saved filter + search setup (Feature 2). filterJson is a
 * SavedViewFilter document (see domain/model/SavedViewFilter.kt):
 * priority / status / groupOnly / text — every key optional, a
 * missing key means "no constraint". (Old rows may still carry
 * projectId / tagIds keys; the reader ignores them.)
 */
@Entity(tableName = "saved_views")
data class SavedViewEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val userId: String,
    val name: String,
    val filterJson: String,
    val createdAtEpochMillis: Long = System.currentTimeMillis()
)

/**
 * File attachment (Feature 10 — table only in S1-1; UI lands in S1-4).
 * The file lives in app-private storage; Room holds only its path.
 * Deleting the task removes the row (CASCADE); the file itself is
 * removed by the repository's delete path (S1-4).
 */
@Entity(
    tableName = "task_attachments",
    foreignKeys = [
        ForeignKey(
            entity = TaskEntity::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class TaskAttachmentEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val taskId: String,
    val userId: String,
    val fileName: String,
    val mimeType: String,
    val localPath: String,
    val sizeBytes: Long,
    val createdAtEpochMillis: Long = System.currentTimeMillis()
)

/**
 * Task template (Feature 13 — table only in S1-1; seeding + UI land in
 * S1-4). templateJson = the list of task drafts (title, estimate,
 * priority, subtask titles). Built-in templates are seeded on first run.
 */
@Entity(tableName = "task_templates")
data class TaskTemplateEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val userId: String,
    val name: String,
    val templateJson: String,
    val isBuiltIn: Boolean = false
)
