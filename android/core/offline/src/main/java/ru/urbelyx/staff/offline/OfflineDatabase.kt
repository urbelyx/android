package ru.urbelyx.staff.offline

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import ru.urbelyx.staff.network.FieldWork
import ru.urbelyx.staff.network.WorkerApplication

@Entity(tableName = "worker_profile")
data class WorkerProfileEntity(
    @PrimaryKey val profileKey: String,
    val baseUrl: String,
    val login: String,
    val displayName: String,
    val updatedAt: Long,
)

@Entity(primaryKeys = ["profileKey", "applicationId"], tableName = "worker_application_cache")
data class WorkerApplicationCacheEntity(
    val profileKey: String,
    val applicationId: Long,
    val publicNumber: String,
    val topic: String,
    val priority: String,
    val status: String,
    val address: String,
    val description: String,
    val dueAt: String,
    val departmentName: String,
    val departmentPhone: String,
    val completionReportState: String,
    val completionResult: String,
    val createdAt: String,
    val updatedAt: String,
    val cachedAt: Long,
    val assignmentState: String = "ACTIVE",
    /** Задача электромонтёру (JSON FieldWork), чтобы карточка без сети показывала, что сделать. */
    val fieldWorkJson: String? = null,
    /** Причина возврата отчёта: видна и без сети (в подвале). */
    val completionReviewNote: String? = null,
)

@Entity(primaryKeys = ["profileKey", "applicationId"], tableName = "worker_draft")
data class WorkerDraftEntity(
    val profileKey: String,
    val applicationId: Long,
    val progressText: String,
    val completionText: String,
    val revision: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "worker_attachment",
    indices = [Index(value = ["profileKey", "applicationId"]), Index(value = ["operationId"], unique = true)],
)
data class WorkerAttachmentEntity(
    @PrimaryKey val attachmentId: String,
    val profileKey: String,
    val applicationId: Long,
    val encryptedPath: String,
    val mimeType: String,
    val sha256: String,
    val byteCount: Long,
    val state: String,
    val remoteId: Long?,
    val operationId: String?,
    val error: String?,
    val createdAt: Long,
)

@Entity(
    tableName = "worker_outbox",
    indices = [Index("profileKey", "createdAt"), Index("profileKey", "applicationId", "createdAt")],
)
data class WorkerOutboxEntity(
    @PrimaryKey val operationId: String,
    val profileKey: String,
    val applicationId: Long,
    val kind: String,
    val payload: String,
    val expectedStatus: String,
    val attachmentId: String?,
    val state: String,
    val createdAt: Long,
    val attempts: Int,
    val error: String?,
)

@Entity(primaryKeys = ["operationId", "dependsOnOperationId"], tableName = "worker_outbox_dependency")
data class WorkerOutboxDependencyEntity(val operationId: String, val dependsOnOperationId: String)

@Entity(tableName = "offline_metadata")
data class OfflineMetadataEntity(@PrimaryKey val key: String, val value: String)

/**
 * Последний загруженный список сотрудника (очередь подразделения с фильтром, список подразделений): показывается сразу
 * при открытии, пока свежий грузится. В той же базе SQLCipher, что и очередь исполнителя; при выходе удаляется.
 */
@Entity(primaryKeys = ["profileKey", "scope"], tableName = "staff_list_cache")
data class StaffListCacheEntity(val profileKey: String, val scope: String, val json: String, val savedAt: Long)

/** One unresolved staff assignment, stored inside the same SQLCipher database as the worker outbox. */
/**
 * Ответ «Да / Нет» на подсказку ИИ-инженера, ждущий отправки (Core docs/ai-suggestions.md). Один на подсказку.
 * Исходы «устарела» и «уже решено» конечные: строка просто убирается.
 */
@Entity(primaryKeys = ["profileKey", "suggestionId"], tableName = "staff_pending_ai_decision")
data class PendingAiDecisionEntity(
    val profileKey: String,
    val suggestionId: Long,
    val applicationId: Long,
    val accept: Boolean,
    val createdAt: Long,
)

/**
 * Команда раздела модуля Core (например «Исполнители»: отсутствие, передача заявок, специальности), ждущая отправки.
 * Хранит метод, путь и тело запроса с ключом повтора; сервер по ключу не выполнит её дважды. Отказ сервера
 * остаётся с понятной причиной, пока сотрудник не уберёт строку.
 */
@Entity(tableName = "staff_pending_command", indices = [Index("profileKey", "createdAt")])
data class PendingStaffCommandEntity(
    @PrimaryKey val operationId: String,
    val profileKey: String,
    val method: String,
    val path: String,
    val body: String,
    val label: String,
    val createdAt: Long,
    val error: String? = null,
)

@Entity(primaryKeys = ["profileKey", "applicationId"], tableName = "staff_pending_assignment")
data class PendingStaffAssignmentEntity(
    val profileKey: String,
    val applicationId: Long,
    val assigneeUserId: Long,
    val operationId: String,
    val createdAt: Long,
    /** Set when Core refused the command (for example, already assigned by someone else); kept visible until cleared. */
    val error: String? = null,
)

/** Durable, profile-scoped decision key for an unresolved AD completion review. */
@Entity(primaryKeys = ["profileKey", "applicationId"], tableName = "staff_pending_completion_review")
data class PendingCompletionReviewEntity(
    val profileKey: String,
    val applicationId: Long,
    val reportId: Long,
    val decision: String,
    val note: String,
    val operationId: String,
    val createdAt: Long,
    val error: String?,
)

@Dao
abstract class OfflineDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun saveStaffList(entry: StaffListCacheEntity)

    @Query("SELECT * FROM staff_list_cache WHERE profileKey = :profileKey AND scope = :scope LIMIT 1")
    abstract suspend fun staffList(profileKey: String, scope: String): StaffListCacheEntity?

    @Query("DELETE FROM staff_list_cache WHERE profileKey = :profileKey")
    abstract suspend fun clearStaffLists(profileKey: String)

    @Query("DELETE FROM staff_list_cache")
    abstract suspend fun clearAllStaffLists()

    @Query("DELETE FROM staff_list_cache WHERE profileKey = :profileKey AND scope = :scope")
    abstract suspend fun deleteStaffList(profileKey: String, scope: String)

    @Query("DELETE FROM staff_list_cache WHERE profileKey = :profileKey AND scope LIKE 'card:%' AND savedAt < :before")
    abstract suspend fun deleteOldStaffCards(profileKey: String, before: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun saveProfile(profile: WorkerProfileEntity)

    @Query("SELECT * FROM worker_profile WHERE profileKey = :key LIMIT 1")
    abstract suspend fun profile(key: String): WorkerProfileEntity?

    @Query("SELECT * FROM worker_profile")
    abstract suspend fun allProfiles(): List<WorkerProfileEntity>

    @Query("SELECT * FROM worker_profile WHERE baseUrl = :baseUrl ORDER BY updatedAt DESC LIMIT 1")
    abstract suspend fun latestProfileForServer(baseUrl: String): WorkerProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun saveApplications(applications: List<WorkerApplicationCacheEntity>)

    @Query("UPDATE worker_application_cache SET assignmentState = 'STALE' WHERE profileKey = :profileKey AND assignmentState != 'REVOKED'")
    abstract suspend fun markApplicationsStale(profileKey: String)

    @Transaction
    open suspend fun reconcileApplications(profileKey: String, applications: List<WorkerApplicationCacheEntity>) {
        markApplicationsStale(profileKey)
        saveApplications(applications.map { it.copy(assignmentState = "ACTIVE") })
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun saveApplication(application: WorkerApplicationCacheEntity)

    @Query("UPDATE worker_application_cache SET assignmentState = 'REVOKED' WHERE profileKey = :profileKey AND applicationId = :applicationId")
    abstract suspend fun markApplicationRevoked(profileKey: String, applicationId: Long)

    /** Отчёт, его фото и запись о ходе работ не останавливаем: бывший исполнитель отправляет их по прежнему назначению, решает ядро. */
    @Query("UPDATE worker_outbox SET state = 'RECONCILE_REQUIRED', error = 'Доступ к заявке отозван; локальный результат сохранён' WHERE profileKey = :profileKey AND applicationId = :applicationId AND state IN ('PENDING', 'UNKNOWN', 'SENDING') AND NOT (kind IN ('COMPLETE', 'PHOTO', 'PROGRESS') AND payload != '')")
    abstract suspend fun reconcileApplicationOperations(profileKey: String, applicationId: Long)

    @Transaction
    open suspend fun markApplicationRevokedAndReconcile(profileKey: String, applicationId: Long) {
        markApplicationRevoked(profileKey, applicationId)
        reconcileApplicationOperations(profileKey, applicationId)
    }

    @Query("SELECT * FROM worker_application_cache WHERE profileKey = :profileKey AND applicationId = :applicationId LIMIT 1")
    abstract suspend fun application(profileKey: String, applicationId: Long): WorkerApplicationCacheEntity?

    @Query("SELECT * FROM worker_application_cache WHERE profileKey = :profileKey AND applicationId = :applicationId LIMIT 1")
    abstract fun observeApplication(profileKey: String, applicationId: Long): Flow<WorkerApplicationCacheEntity?>

    @Query("SELECT * FROM worker_application_cache WHERE profileKey = :profileKey ORDER BY cachedAt DESC")
    abstract fun applications(profileKey: String): Flow<List<WorkerApplicationCacheEntity>>

    @Query("SELECT DISTINCT profileKey FROM worker_application_cache")
    abstract suspend fun cachedProfiles(): List<String>

    @Query("SELECT * FROM worker_application_cache WHERE profileKey = :profileKey ORDER BY cachedAt DESC")
    abstract suspend fun cachedApplications(profileKey: String): List<WorkerApplicationCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun saveDraft(draft: WorkerDraftEntity)

    @Query("SELECT * FROM worker_draft WHERE profileKey = :profileKey AND applicationId = :applicationId LIMIT 1")
    abstract suspend fun draft(profileKey: String, applicationId: Long): WorkerDraftEntity?

    @Query("SELECT * FROM worker_attachment WHERE profileKey = :profileKey AND applicationId = :applicationId ORDER BY createdAt")
    abstract fun attachments(profileKey: String, applicationId: Long): Flow<List<WorkerAttachmentEntity>>

    @Query("SELECT * FROM worker_attachment WHERE profileKey = :profileKey AND applicationId = :applicationId ORDER BY createdAt")
    abstract suspend fun draftAttachments(profileKey: String, applicationId: Long): List<WorkerAttachmentEntity>

    @Query("SELECT * FROM worker_attachment WHERE attachmentId = :id LIMIT 1")
    abstract suspend fun attachment(id: String): WorkerAttachmentEntity?

    @Query("SELECT * FROM worker_attachment WHERE state = 'PREPARING' ORDER BY createdAt")
    abstract suspend fun preparingAttachments(): List<WorkerAttachmentEntity>

    @Query("UPDATE worker_attachment SET encryptedPath = :path, sha256 = :sha256, byteCount = :byteCount, state = :state, error = :error WHERE attachmentId = :attachmentId")
    abstract suspend fun finishAttachmentImport(attachmentId: String, path: String, sha256: String, byteCount: Long, state: String, error: String?)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    abstract suspend fun insertAttachment(attachment: WorkerAttachmentEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    abstract suspend fun insertOperation(operation: WorkerOutboxEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    abstract suspend fun insertDependencies(dependencies: List<WorkerOutboxDependencyEntity>)

    @Query("SELECT * FROM worker_application_cache")
    abstract suspend fun allApplications(): List<WorkerApplicationCacheEntity>

    @Query("SELECT * FROM worker_draft")
    abstract suspend fun allDrafts(): List<WorkerDraftEntity>

    @Query("SELECT * FROM worker_attachment")
    abstract suspend fun allAttachments(): List<WorkerAttachmentEntity>

    @Query("SELECT * FROM worker_outbox")
    abstract suspend fun allOperations(): List<WorkerOutboxEntity>

    @Query("SELECT * FROM worker_outbox_dependency")
    abstract suspend fun allDependencies(): List<WorkerOutboxDependencyEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun saveProfiles(profiles: List<WorkerProfileEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun saveDrafts(drafts: List<WorkerDraftEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun saveMetadata(metadata: OfflineMetadataEntity)

    @Query("SELECT value FROM offline_metadata WHERE `key` = :key LIMIT 1")
    abstract suspend fun metadata(key: String): String?

    @Query("DELETE FROM offline_metadata WHERE `key` = :key")
    abstract suspend fun deleteMetadata(key: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertPendingStaffAssignment(operation: PendingStaffAssignmentEntity): Long

    @Query("SELECT * FROM staff_pending_assignment WHERE profileKey = :profileKey AND applicationId = :applicationId LIMIT 1")
    abstract suspend fun pendingStaffAssignment(profileKey: String, applicationId: Long): PendingStaffAssignmentEntity?

    @Query("DELETE FROM staff_pending_assignment WHERE profileKey = :profileKey AND applicationId = :applicationId AND operationId = :operationId")
    abstract suspend fun clearPendingStaffAssignment(profileKey: String, applicationId: Long, operationId: String): Int

    @Query("SELECT * FROM staff_pending_assignment WHERE profileKey = :profileKey ORDER BY createdAt")
    abstract suspend fun pendingStaffAssignments(profileKey: String): List<PendingStaffAssignmentEntity>

    @Query("UPDATE staff_pending_assignment SET error = :error WHERE profileKey = :profileKey AND applicationId = :applicationId AND operationId = :operationId")
    abstract suspend fun updatePendingStaffAssignmentError(profileKey: String, applicationId: Long, operationId: String, error: String?)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertPendingStaffCommand(command: PendingStaffCommandEntity): Long

    @Query("SELECT * FROM staff_pending_command WHERE profileKey = :profileKey ORDER BY createdAt")
    abstract suspend fun pendingStaffCommands(profileKey: String): List<PendingStaffCommandEntity>

    @Query("SELECT * FROM staff_pending_command WHERE profileKey = :profileKey ORDER BY createdAt")
    abstract fun observePendingStaffCommands(profileKey: String): Flow<List<PendingStaffCommandEntity>>

    @Query("DELETE FROM staff_pending_command WHERE operationId = :operationId")
    abstract suspend fun clearPendingStaffCommand(operationId: String): Int

    @Query("UPDATE staff_pending_command SET body = :body WHERE operationId = :operationId")
    abstract suspend fun updatePendingStaffCommandBody(operationId: String, body: String)

    @Query("UPDATE staff_pending_command SET error = :error WHERE operationId = :operationId")
    abstract suspend fun updatePendingStaffCommandError(operationId: String, error: String?)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertPendingAiDecision(decision: PendingAiDecisionEntity): Long

    @Query("SELECT * FROM staff_pending_ai_decision WHERE profileKey = :profileKey ORDER BY createdAt")
    abstract suspend fun pendingAiDecisions(profileKey: String): List<PendingAiDecisionEntity>

    @Query("SELECT * FROM staff_pending_ai_decision WHERE profileKey = :profileKey ORDER BY createdAt")
    abstract fun observePendingAiDecisions(profileKey: String): Flow<List<PendingAiDecisionEntity>>

    @Query("DELETE FROM staff_pending_ai_decision WHERE profileKey = :profileKey AND suggestionId = :suggestionId")
    abstract suspend fun clearPendingAiDecision(profileKey: String, suggestionId: Long): Int

    @Query("SELECT * FROM staff_pending_assignment WHERE profileKey = :profileKey ORDER BY createdAt")
    abstract fun observePendingStaffAssignments(profileKey: String): Flow<List<PendingStaffAssignmentEntity>>

    @Query("SELECT * FROM staff_pending_completion_review WHERE profileKey = :profileKey ORDER BY createdAt")
    abstract fun observePendingCompletionReviews(profileKey: String): Flow<List<PendingCompletionReviewEntity>>

    @Query("SELECT * FROM worker_outbox WHERE profileKey = :profileKey AND state != 'ACKED' ORDER BY createdAt")
    abstract fun observeUnsentWorkerOperations(profileKey: String): Flow<List<WorkerOutboxEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertPendingCompletionReview(operation: PendingCompletionReviewEntity): Long

    @Query("SELECT * FROM staff_pending_completion_review WHERE profileKey = :profileKey AND applicationId = :applicationId LIMIT 1")
    abstract suspend fun pendingCompletionReview(profileKey: String, applicationId: Long): PendingCompletionReviewEntity?

    @Query("SELECT * FROM staff_pending_completion_review WHERE profileKey = :profileKey ORDER BY createdAt")
    abstract suspend fun pendingCompletionReviews(profileKey: String): List<PendingCompletionReviewEntity>

    @Query("DELETE FROM staff_pending_completion_review WHERE profileKey = :profileKey AND applicationId = :applicationId AND operationId = :operationId")
    abstract suspend fun clearPendingCompletionReview(profileKey: String, applicationId: Long, operationId: String): Int

    @Query("UPDATE staff_pending_completion_review SET error = :error WHERE profileKey = :profileKey AND applicationId = :applicationId AND operationId = :operationId")
    abstract suspend fun updatePendingCompletionReviewError(profileKey: String, applicationId: Long, operationId: String, error: String?)

    @Transaction
    open suspend fun beginPendingStaffAssignment(operation: PendingStaffAssignmentEntity): PendingStaffAssignmentEntity {
        insertPendingStaffAssignment(operation)
        return checkNotNull(pendingStaffAssignment(operation.profileKey, operation.applicationId))
    }

    @Transaction
    open suspend fun beginPendingCompletionReview(operation: PendingCompletionReviewEntity): PendingCompletionReviewEntity {
        insertPendingCompletionReview(operation)
        val existing = checkNotNull(pendingCompletionReview(operation.profileKey, operation.applicationId))
        require(existing.reportId == operation.reportId && existing.decision == operation.decision && existing.note == operation.note) {
            "Предыдущее решение ещё не подтверждено. Повторите его без изменений."
        }
        return existing
    }

    @Transaction
    open suspend fun importLegacy(snapshot: OfflineDatabaseSnapshot) {
        saveProfiles(snapshot.profiles)
        saveApplications(snapshot.applications)
        saveDrafts(snapshot.drafts)
        snapshot.attachments.forEach { insertAttachment(it) }
        snapshot.operations.forEach { insertOperation(it) }
        if (snapshot.dependencies.isNotEmpty()) insertDependencies(snapshot.dependencies)
        saveMetadata(OfflineMetadataEntity("plaintext_database_import", "complete"))
    }

    @Query("SELECT operationId FROM worker_outbox WHERE profileKey = :profileKey AND applicationId = :applicationId AND state NOT IN ('ACKED', 'CANCELLED') ORDER BY createdAt, operationId")
    abstract suspend fun unresolvedOperationIds(profileKey: String, applicationId: Long): List<String>

    @Query("SELECT * FROM worker_outbox WHERE profileKey = :profileKey AND applicationId = :applicationId AND kind = :kind AND state NOT IN ('ACKED', 'CANCELLED') ORDER BY createdAt LIMIT 1")
    abstract suspend fun unresolvedOperation(profileKey: String, applicationId: Long, kind: String): WorkerOutboxEntity?

    @Query("SELECT * FROM worker_outbox WHERE profileKey = :profileKey ORDER BY createdAt")
    abstract fun outbox(profileKey: String): Flow<List<WorkerOutboxEntity>>

    /**
     * Отчёт и запись о ходе работ ждут свою очередь, но не застревают за действием, которое сервер уже отклонил (например, «начать работу»).
     * Отказ в «Отложить» не держит никого: работу он не меняет.
     */
    @Query("""
        SELECT op.* FROM worker_outbox op
        WHERE op.profileKey = :profileKey AND op.state IN ('PENDING', 'UNKNOWN')
          AND NOT EXISTS (
            SELECT 1 FROM worker_outbox_dependency dep
            JOIN worker_outbox parent ON parent.operationId = dep.dependsOnOperationId
            WHERE dep.operationId = op.operationId AND parent.state != 'ACKED' AND parent.kind NOT IN ('WAIT', 'RESUME')
          )
          AND NOT EXISTS (
            SELECT 1 FROM worker_outbox prior
            WHERE prior.profileKey = op.profileKey AND prior.applicationId = op.applicationId
              AND prior.createdAt < op.createdAt AND prior.state NOT IN ('ACKED', 'CANCELLED')
              AND NOT (op.kind IN ('COMPLETE', 'PHOTO', 'PROGRESS') AND op.payload != '' AND prior.state IN ('CONFLICT', 'RECONCILE_REQUIRED', 'BLOCKED'))
              AND NOT (prior.kind IN ('WAIT', 'RESUME') AND prior.state IN ('CONFLICT', 'RECONCILE_REQUIRED', 'BLOCKED'))
          )
        ORDER BY op.createdAt, op.operationId LIMIT 1
    """)
    abstract suspend fun nextReadyOperation(profileKey: String): WorkerOutboxEntity?

    @Query("SELECT * FROM worker_outbox WHERE operationId = :operationId LIMIT 1")
    abstract suspend fun operation(operationId: String): WorkerOutboxEntity?

    @Query("UPDATE worker_outbox SET state = :state, attempts = :attempts, error = :error WHERE operationId = :operationId")
    abstract suspend fun updateOperation(operationId: String, state: String, attempts: Int, error: String?)

    @Query("UPDATE worker_outbox SET state = 'SENDING', attempts = attempts + 1, error = NULL WHERE operationId = :operationId AND state IN ('PENDING', 'UNKNOWN')")
    abstract suspend fun claimOperation(operationId: String): Int

    @Query("UPDATE worker_outbox SET state = 'UNKNOWN', error = 'Процесс завершился во время отправки; исход нужно сверить' WHERE profileKey = :profileKey AND state = 'SENDING'")
    abstract suspend fun recoverInFlight(profileKey: String)

    @Query("UPDATE worker_outbox SET state = CASE WHEN state IN ('UNKNOWN', 'SENDING', 'BLOCKED_AUTH_UNKNOWN') THEN 'BLOCKED_AUTH_UNKNOWN' ELSE 'BLOCKED_AUTH' END, error = :error WHERE profileKey = :profileKey AND state IN ('PENDING', 'UNKNOWN', 'SENDING', 'BLOCKED', 'BLOCKED_AUTH', 'BLOCKED_AUTH_UNKNOWN')")
    abstract suspend fun blockProfile(profileKey: String, error: String)

    @Query("UPDATE worker_outbox SET state = CASE WHEN state = 'BLOCKED_AUTH_UNKNOWN' THEN 'UNKNOWN' ELSE 'PENDING' END, error = NULL WHERE profileKey = :profileKey AND state IN ('BLOCKED_AUTH', 'BLOCKED_AUTH_UNKNOWN')")
    abstract suspend fun releaseProfileAfterLogin(profileKey: String)

    @Query("UPDATE worker_attachment SET state = :state, remoteId = :remoteId, error = :error WHERE attachmentId = :attachmentId")
    abstract suspend fun updateAttachment(attachmentId: String, state: String, remoteId: Long?, error: String?)

    @Query("UPDATE worker_attachment SET state = :state, operationId = :operationId, error = :error WHERE attachmentId = :attachmentId")
    abstract suspend fun queueAttachment(attachmentId: String, state: String, operationId: String, error: String?)

    /** Слова уже отправленных записей после выхода на телефоне не нужны: они в ядре. */
    @Query("UPDATE worker_outbox SET payload = '' WHERE state = 'ACKED' AND kind IN ('PROGRESS', 'WAIT', 'RESUME')")
    abstract suspend fun forgetSentWords()

    @Query("SELECT COUNT(*) FROM worker_outbox WHERE profileKey = :profileKey AND state NOT IN ('ACKED', 'CANCELLED')")
    abstract suspend fun pendingCount(profileKey: String): Int

    @Query("SELECT COUNT(*) FROM worker_outbox WHERE profileKey = :profileKey AND state IN ('PENDING', 'UNKNOWN')")
    abstract suspend fun syncableCount(profileKey: String): Int

    /** Отчёт уже на сервере: отклонённое «начать работу» по этой заявке больше ничего не значит. */
    @Query("UPDATE worker_outbox SET state = 'CANCELLED', error = NULL WHERE profileKey = :profileKey AND applicationId = :applicationId AND kind = 'START' AND state IN ('CONFLICT', 'RECONCILE_REQUIRED', 'BLOCKED')")
    abstract suspend fun cancelRefusedStart(profileKey: String, applicationId: Long)

    /** Отчёты, которые в прежнем виде больше не уйдут: приняты, отменены или отклонены сервером. */
    @Query("SELECT * FROM worker_outbox WHERE profileKey = :profileKey AND kind = 'COMPLETE' AND state IN ('ACKED', 'CANCELLED', 'CONFLICT')")
    abstract suspend fun finishedReports(profileKey: String): List<WorkerOutboxEntity>

    @Query("UPDATE worker_outbox SET payload = :payload WHERE operationId = :operationId")
    abstract suspend fun updatePayload(operationId: String, payload: String)

    @Query("SELECT payload FROM worker_outbox WHERE profileKey = :profileKey AND applicationId = :applicationId AND kind = 'COMPLETE' ORDER BY createdAt DESC LIMIT 1")
    abstract suspend fun lastReportPayload(profileKey: String, applicationId: Long): String?

    @Query("UPDATE worker_outbox SET state = 'CANCELLED', error = NULL WHERE operationId = :operationId OR (kind = 'PHOTO' AND profileKey = :profileKey AND applicationId = :applicationId AND state != 'ACKED')")
    abstract suspend fun cancelReport(profileKey: String, applicationId: Long, operationId: String)

    @Transaction
    open suspend fun acknowledge(operation: WorkerOutboxEntity, snapshot: WorkerApplicationCacheEntity, attachmentRemoteId: Long? = null) {
        saveApplication(snapshot)
        updateOperation(operation.operationId, "ACKED", operation.attempts, null)
        operation.attachmentId?.let { updateAttachment(it, "REMOTE_READY", attachmentRemoteId, null) }
    }

    @Transaction
    open suspend fun captureProgress(draft: WorkerDraftEntity, operation: WorkerOutboxEntity, dependencies: List<WorkerOutboxDependencyEntity>) {
        saveDraft(draft)
        insertOperation(operation)
        if (dependencies.isNotEmpty()) insertDependencies(dependencies)
    }

    @Transaction
    open suspend fun captureCompletion(
        draft: WorkerDraftEntity,
        attachments: List<WorkerAttachmentEntity>,
        operations: List<WorkerOutboxEntity>,
        dependencies: List<WorkerOutboxDependencyEntity>,
    ) {
        saveDraft(draft)
        attachments.forEach { insertAttachment(it) }
        operations.forEach { insertOperation(it) }
        if (dependencies.isNotEmpty()) insertDependencies(dependencies)
    }
}

@Database(
    entities = [
        WorkerProfileEntity::class,
        WorkerApplicationCacheEntity::class,
        WorkerDraftEntity::class,
        WorkerAttachmentEntity::class,
        WorkerOutboxEntity::class,
        WorkerOutboxDependencyEntity::class,
        OfflineMetadataEntity::class,
        PendingStaffAssignmentEntity::class,
        PendingAiDecisionEntity::class,
        PendingStaffCommandEntity::class,
        PendingCompletionReviewEntity::class,
        StaffListCacheEntity::class,
    ],
    version = 10,
    exportSchema = true,
)
abstract class OfflineDatabase : RoomDatabase() {
    abstract fun dao(): OfflineDao

    companion object {
        @Volatile private var instance: OfflineDatabase? = null
        @Volatile private var cipherLoaded = false
        private const val DATABASE_NAME = "urbelyx-staff-offline-secure.db"
        private const val LEGACY_DATABASE_NAME = "urbelyx-staff-offline.db"
        private const val LEGACY_IMPORT_MARKER = "plaintext_database_import"

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE worker_application_cache ADD COLUMN assignmentState TEXT NOT NULL DEFAULT 'ACTIVE'")
                db.execSQL("CREATE TABLE IF NOT EXISTS offline_metadata (`key` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`key`))")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS staff_pending_assignment (profileKey TEXT NOT NULL, applicationId INTEGER NOT NULL, assigneeUserId INTEGER NOT NULL, operationId TEXT NOT NULL, createdAt INTEGER NOT NULL, PRIMARY KEY(profileKey, applicationId))")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS staff_pending_completion_review (profileKey TEXT NOT NULL, applicationId INTEGER NOT NULL, reportId INTEGER NOT NULL, decision TEXT NOT NULL, note TEXT NOT NULL, operationId TEXT NOT NULL, createdAt INTEGER NOT NULL, error TEXT, PRIMARY KEY(profileKey, applicationId))")
            }
        }

        /** Staff commands refused by Core keep their reason (assignment conflicts), like completion reviews already do. */
        internal val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE staff_pending_assignment ADD COLUMN error TEXT")
            }
        }

        /** Cached worker cards keep the electrician job (отключить / подключить) for offline work. */
        internal val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE worker_application_cache ADD COLUMN fieldWorkJson TEXT")
            }
        }

        /** «Да / Нет» по подсказкам ИИ ждут связи в той же очереди команд, что назначения и проверки отчётов. */
        internal val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS staff_pending_ai_decision (profileKey TEXT NOT NULL, suggestionId INTEGER NOT NULL, applicationId INTEGER NOT NULL, accept INTEGER NOT NULL, createdAt INTEGER NOT NULL, PRIMARY KEY(profileKey, suggestionId))")
            }
        }

        /** Команды разделов модулей (Исполнители и др.) ждут связи в общей очереди команд. */
        internal val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS staff_pending_command (operationId TEXT NOT NULL, profileKey TEXT NOT NULL, method TEXT NOT NULL, path TEXT NOT NULL, body TEXT NOT NULL, label TEXT NOT NULL, createdAt INTEGER NOT NULL, error TEXT, PRIMARY KEY(operationId))")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_staff_pending_command_profileKey_createdAt ON staff_pending_command (profileKey, createdAt)")
            }
        }

        /** Сохранённые списки сотрудника для мгновенного показа (только новая таблица, данные не трогаются). */
        internal val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS staff_list_cache (profileKey TEXT NOT NULL, scope TEXT NOT NULL, json TEXT NOT NULL, savedAt INTEGER NOT NULL, PRIMARY KEY(profileKey, scope))")
            }
        }

        /** Причина возврата отчёта в сохранённой заявке (новый столбец, пустой у старых записей). */
        internal val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE worker_application_cache ADD COLUMN completionReviewNote TEXT")
            }
        }

        fun get(context: Context): OfflineDatabase = instance ?: synchronized(this) {
            loadCipherLibrary()
            instance ?: encryptedBuilder(context.applicationContext).build().also { instance = it }
        }

        /** Copy old plaintext Room data into the encrypted database before deleting the legacy file. */
        suspend fun prepare(context: Context) = withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            loadCipherLibrary()
            val legacyFile = appContext.getDatabasePath(LEGACY_DATABASE_NAME)
            if (!legacyFile.exists()) return@withContext

            val secure = get(appContext)
            if (secure.dao().metadata(LEGACY_IMPORT_MARKER) == "complete") {
                closeForMigration(secure)
                check(appContext.deleteDatabase(LEGACY_DATABASE_NAME)) { "Старый файл БД не удалось удалить после подтверждённого переноса" }
                return@withContext
            }

            val legacy = Room.databaseBuilder(appContext, OfflineDatabase::class.java, LEGACY_DATABASE_NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10)
                .build()
            try {
                val oldDao = legacy.dao()
                val snapshot = OfflineDatabaseSnapshot(
                    profiles = oldDao.allProfiles(),
                    applications = oldDao.allApplications(),
                    drafts = oldDao.allDrafts(),
                    attachments = oldDao.allAttachments(),
                    operations = oldDao.allOperations().map { operation ->
                        if (operation.state == "SENDING") operation.copy(state = "UNKNOWN", error = "Приложение обновлено во время отправки; исход нужно сверить") else operation
                    },
                    dependencies = oldDao.allDependencies(),
                )
                secure.dao().importLegacy(snapshot)
                check(secure.dao().metadata(LEGACY_IMPORT_MARKER) == "complete")
                check(secure.dao().allDrafts().size == snapshot.drafts.size) { "Проверка черновиков после переноса не прошла" }
                check(secure.dao().allAttachments().size == snapshot.attachments.size) { "Проверка вложений после переноса не прошла" }
            } finally {
                legacy.close()
            }
            closeForMigration(secure)
            check(appContext.deleteDatabase(LEGACY_DATABASE_NAME)) { "Новый шифрованный файл готов, но старый открытый файл остался; сохраните его и повторите запуск" }
        }

        private fun encryptedBuilder(context: Context) = Room.databaseBuilder(context, OfflineDatabase::class.java, DATABASE_NAME)
            .openHelperFactory(SupportOpenHelperFactory(OfflineDatabaseKeyVault.getOrCreate(context)))
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10)
            .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)

        private fun loadCipherLibrary() = synchronized(this) {
            if (!cipherLoaded) {
                System.loadLibrary("sqlcipher")
                cipherLoaded = true
            }
        }

        private fun closeForMigration(database: OfflineDatabase) {
            database.close()
            synchronized(this) { if (instance === database) instance = null }
        }

        internal fun clearInstanceForTests() = synchronized(this) {
            instance?.close()
            instance = null
        }
    }
}

data class OfflineDatabaseSnapshot(
    val profiles: List<WorkerProfileEntity>,
    val applications: List<WorkerApplicationCacheEntity>,
    val drafts: List<WorkerDraftEntity>,
    val attachments: List<WorkerAttachmentEntity>,
    val operations: List<WorkerOutboxEntity>,
    val dependencies: List<WorkerOutboxDependencyEntity>,
)

fun WorkerApplication.toCache(profileKey: String, now: Long = System.currentTimeMillis()) = WorkerApplicationCacheEntity(
    profileKey = profileKey,
    applicationId = id,
    publicNumber = publicNumber,
    topic = topic,
    priority = priority,
    status = status,
    address = address,
    description = description,
    dueAt = dueAt,
    departmentName = departmentName,
    departmentPhone = departmentPhone,
    completionReportState = completionReportState,
    completionResult = completionResult,
    createdAt = createdAt,
    updatedAt = updatedAt,
    cachedAt = now,
    fieldWorkJson = fieldWork?.toJson()?.toString(),
    completionReviewNote = completionReviewNote.ifBlank { null },
)

fun WorkerApplicationCacheEntity.toApplication() = WorkerApplication(
    id = applicationId,
    publicNumber = publicNumber,
    topic = topic,
    priority = priority,
    status = status,
    address = address,
    description = description,
    dueAt = dueAt,
    departmentName = departmentName,
    departmentPhone = departmentPhone,
    completionReportState = completionReportState,
    completionResult = completionResult,
    createdAt = createdAt,
    updatedAt = updatedAt,
    fieldWork = FieldWork.fromJsonText(fieldWorkJson),
    completionReviewNote = completionReviewNote.orEmpty(),
)
