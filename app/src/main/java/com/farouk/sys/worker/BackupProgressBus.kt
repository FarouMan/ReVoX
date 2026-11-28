package com.farouk.sys.worker

import com.farouk.sys.core.model.BackupJobProgress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BackupProgressBus @Inject constructor() {
    private val _progress = MutableStateFlow(BackupJobProgress())
    val progress: StateFlow<BackupJobProgress> = _progress.asStateFlow()

    private val cancelFlag = AtomicBoolean(false)

    fun resetCancellation() {
        cancelFlag.set(false)
    }

    fun requestCancel() {
        cancelFlag.set(true)
        _progress.value = _progress.value.copy(statusMessage = "Annulation en cours...")
    }

    fun isCancelled(): Boolean = cancelFlag.get()

    fun update(state: BackupJobProgress) {
        _progress.value = state
    }
}
