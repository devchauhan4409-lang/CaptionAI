package com.captionai.app.data

import android.content.Context
import android.util.Log
import com.captionai.app.domain.model.Project
import com.captionai.app.domain.model.ProjectStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Local crash-safe JSON repository stored inside app-private filesDir/projects/.
 * Writes atomically via temp file + rename so app kills or power loss never corrupt projects.
 */
class ProjectRepository(context: Context) {

    private val projectsDir = File(context.filesDir, "projects").apply { mkdirs() }
    private val thumbsDir = File(context.filesDir, "thumbnails").apply { mkdirs() }
    private val mutex = Mutex()

    private val json = Json {
        prettyPrint = false
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _projects = MutableStateFlow<List<Project>>(emptyList())
    val projects: StateFlow<List<Project>> = _projects.asStateFlow()

    fun thumbnailFileFor(projectId: String): File = File(thumbsDir, "$projectId.jpg")

    suspend fun loadAll() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val loaded = projectsDir.listFiles { f -> f.isFile && f.extension == "json" }
                .orEmpty()
                .mapNotNull { file ->
                    try {
                        val decoded = json.decodeFromString<Project>(file.readText(Charsets.UTF_8))
                        // Recover gracefully if the process died mid-transcription
                        if (decoded.status == ProjectStatus.TRANSCRIBING) {
                            decoded.copy(
                                status = if (decoded.segments.isNotEmpty()) ProjectStatus.READY else ProjectStatus.DRAFT,
                                lastError = "Previous processing was interrupted. You can retry anytime."
                            )
                        } else {
                            decoded
                        }
                    } catch (t: Throwable) {
                        Log.w(TAG, "Skipping unreadable project file ${file.name}", t)
                        null
                    }
                }
                .sortedByDescending { it.updatedAtMs }

            _projects.value = loaded
        }
    }

    suspend fun getById(projectId: String): Project? {
        if (_projects.value.isEmpty()) loadAll()
        return _projects.value.firstOrNull { it.id == projectId }
    }

    suspend fun save(project: Project): Project = withContext(Dispatchers.IO) {
        val updated = project.copy(updatedAtMs = System.currentTimeMillis())
        mutex.withLock {
            val target = File(projectsDir, "${updated.id}.json")
            val tmp = File(projectsDir, "${updated.id}.json.tmp")
            val encoded = json.encodeToString(updated)
            tmp.writeText(encoded, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }

            val current = _projects.value.filterNot { it.id == updated.id }
            _projects.value = (listOf(updated) + current).sortedByDescending { it.updatedAtMs }
        }
        updated
    }

    suspend fun delete(projectId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            File(projectsDir, "$projectId.json").delete()
            File(projectsDir, "$projectId.json.tmp").delete()
            thumbnailFileFor(projectId).delete()
            _projects.value = _projects.value.filterNot { it.id == projectId }
        }
    }

    companion object {
        private const val TAG = "ProjectRepository"
    }
}
