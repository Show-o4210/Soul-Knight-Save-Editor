package com.example.soul_knight_save_editor.unlock

/** Pure status policy: ADB identity never leads to an authorization prompt for private files. */
data class ShizukuStatus(val running: Boolean, val version: Int, val uid: Int?, val granted: Boolean,
    val permanentlyDenied: Boolean, val connected: Boolean) {
    val text: String get() = when {
        !running -> "Shizuku is not running. Install it and start it in Root mode"
        version < 13 -> "Shizuku 13 or newer is required"
        uid != 0 -> ADB_MESSAGE
        !granted && permanentlyDenied -> "Shizuku access was permanently denied. Enable this app in Shizuku"
        !granted -> "Shizuku Root is not authorized yet. Tap to request access"
        connected -> "Shizuku UserService is running as UID=0; the game directory has not been checked yet"
        else -> "Shizuku service UID=0 is authorized; UserService and the game directory have not been checked yet"
    }
    val canRequestPermission get() = running && version >= 13 && uid == 0 && !granted && !permanentlyDenied
    companion object {
        const val ADB_MESSAGE = "Shizuku is currently running in ADB mode and cannot access this app's private game saves. Start Shizuku with Root."
    }
}
