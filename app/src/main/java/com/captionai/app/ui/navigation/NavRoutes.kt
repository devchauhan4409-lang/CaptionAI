package com.captionai.app.ui.navigation

object NavRoutes {
    const val HOME = "home"
    const val UPLOAD = "upload"
    const val PROCESSING = "processing/{projectId}"
    const val EDITOR = "editor/{projectId}"
    const val EXPORT = "export/{projectId}"
    const val SETTINGS = "settings"

    fun processing(projectId: String) = "processing/$projectId"
    fun editor(projectId: String) = "editor/$projectId"
    fun export(projectId: String) = "export/$projectId"
}
