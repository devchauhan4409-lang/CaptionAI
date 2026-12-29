package com.captionai.app

import android.app.Application
import com.captionai.app.data.ModelManager
import com.captionai.app.data.ProjectRepository
import com.captionai.app.data.SettingsRepository
import com.captionai.app.engine.media.VideoExporter
import com.captionai.app.engine.whisper.TranscriptionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Lightweight dependency container attached to the Application lifecycle.
 */
class CaptionAiApp : Application() {

    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var projectRepository: ProjectRepository
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var modelManager: ModelManager
        private set
    lateinit var transcriptionEngine: TranscriptionEngine
        private set
    lateinit var videoExporter: VideoExporter
        private set

    override fun onCreate() {
        super.onCreate()
        projectRepository = ProjectRepository(this)
        settingsRepository = SettingsRepository(this)
        modelManager = ModelManager(this)
        transcriptionEngine = TranscriptionEngine(this, modelManager, settingsRepository)
        videoExporter = VideoExporter(this)

        applicationScope.launch {
            projectRepository.loadAll()
        }
    }
}
