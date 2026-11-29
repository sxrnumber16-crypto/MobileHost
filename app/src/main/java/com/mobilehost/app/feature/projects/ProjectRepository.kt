package com.mobilehost.app.feature.projects

import android.content.Context
import com.mobilehost.app.core.common.InputValidation
import com.mobilehost.app.core.common.PathSecurity
import com.mobilehost.app.core.common.ProjectStatus
import com.mobilehost.app.core.common.ProjectType
import com.mobilehost.app.core.database.AuditDao
import com.mobilehost.app.core.database.AuditEventEntity
import com.mobilehost.app.core.database.ProjectDao
import com.mobilehost.app.core.database.ProjectEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns project metadata (Room) and project storage
 * (filesDir/projects/<id>/ with public/, config/, logs/).
 * Every path is validated to stay inside the owning project.
 */
@Singleton
class ProjectRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val projectDao: ProjectDao,
    private val auditDao: AuditDao
) {
    val projects: Flow<List<ProjectEntity>> = projectDao.observeAll()

    fun observeProject(id: String): Flow<ProjectEntity?> = projectDao.observeById(id)

    suspend fun getProject(id: String): ProjectEntity? = projectDao.getById(id)

    suspend fun allProjects(): List<ProjectEntity> = projectDao.getAll()
    val projectCount: Flow<Int> = projectDao.observeCount()
    val runningCount: Flow<Int> = projectDao.observeRunningCount()

    fun projectsRoot(): File = File(context.filesDir, "projects").apply { mkdirs() }

    fun projectDir(projectId: String): File = File(projectsRoot(), projectId)

    fun documentRoot(project: ProjectEntity): File =
        File(projectDir(project.id), project.documentRoot)

    suspend fun createProject(
        name: String,
        type: ProjectType,
        internalPort: Int
    ): Result<ProjectEntity> {
        if (!InputValidation.isValidProjectName(name)) {
            return Result.failure(IllegalArgumentException("Invalid project name"))
        }
        if (!InputValidation.isValidPort(internalPort)) {
            return Result.failure(IllegalArgumentException("Port must be between 1024 and 65535"))
        }
        val id = "p_" + UUID.randomUUID().toString().take(12)
        val now = System.currentTimeMillis()
        val entity = ProjectEntity(
            id = id,
            name = name.trim(),
            type = type,
            rootRelativePath = id,
            internalPort = internalPort,
            status = ProjectStatus.STOPPED,
            createdAtMillis = now,
            updatedAtMillis = now
        )
        return try {
            val dir = projectDir(id)
            File(dir, "public").mkdirs()
            File(dir, "config").mkdirs()
            File(dir, "logs").mkdirs()
            // A starter index page so a new static project has real content.
            val index = File(dir, "public/index.html")
            if (!index.exists()) {
                index.writeText(
                    "<!doctype html><html><head><meta charset=\"utf-8\">" +
                        "<title>${name.trim()}</title></head><body>" +
                        "<h1>${name.trim()}</h1><p>Hosted by MobileHost on this phone.</p>" +
                        "</body></html>"
                )
            }
            projectDao.insert(entity)
            audit("PROJECT_CREATE", id, "OK")
            Result.success(entity)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun renameProject(project: ProjectEntity, newName: String): Result<Unit> {
        if (!InputValidation.isValidProjectName(newName)) {
            return Result.failure(IllegalArgumentException("Invalid project name"))
        }
        projectDao.update(
            project.copy(name = newName.trim(), updatedAtMillis = System.currentTimeMillis())
        )
        audit("PROJECT_RENAME", project.id, "OK")
        return Result.success(Unit)
    }

    /** Deletion is destructive: the UI must confirm before calling this. */
    suspend fun deleteProject(project: ProjectEntity) {
        val dir = projectDir(project.id)
        if (PathSecurity.isInside(projectsRoot(), dir)) {
            dir.deleteRecursively()
        }
        projectDao.delete(project)
        audit("PROJECT_DELETE", project.id, "OK")
    }

    suspend fun setStatus(project: ProjectEntity, status: ProjectStatus) {
        projectDao.update(project.copy(status = status, updatedAtMillis = System.currentTimeMillis()))
    }

    private suspend fun audit(action: String, targetId: String?, result: String) {
        auditDao.insert(
            AuditEventEntity(
                action = action,
                targetId = targetId,
                timestampMillis = System.currentTimeMillis(),
                result = result
            )
        )
    }
}
