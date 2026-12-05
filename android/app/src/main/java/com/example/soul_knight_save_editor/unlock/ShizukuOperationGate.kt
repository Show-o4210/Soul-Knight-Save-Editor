package com.example.soul_knight_save_editor.unlock

/** A timeout does not release this gate. Only the actual worker's completion does. */
class ShizukuOperationGate {
    private val lock = Object()
    private var active = false
    private var stopping = false
    fun begin() = synchronized(lock) {
        check(!stopping) { "The Shizuku service is shutting down. Try again shortly" }
        check(!active) { "The previous Shizuku operation has not finished. Wait, then recover" }
        active = true
    }
    fun end() = synchronized(lock) { active = false; lock.notifyAll() }
    fun assertIdle() = synchronized(lock) {
        check(!active && !stopping) { "The previous Shizuku operation has not finished; recovery is not available yet" }
    }
    fun stopAndAwait() = synchronized(lock) {
        stopping = true
        while (active) lock.wait()
    }
}
