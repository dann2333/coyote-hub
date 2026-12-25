package com.coyotehub.app.waveform

import com.coyotehub.app.data.AutomationScene
import com.coyotehub.app.data.SceneStep
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class SceneRuntimeState(
    val running: Boolean = false,
    val activeSceneId: String? = null,
    val activeSceneName: String = "",
    val stepIndex: Int = 0,
    val totalSteps: Int = 0,
    val remainingSec: Int = 0
)

class ScriptEngine(
    private val scope: CoroutineScope,
    private val onApplyStep: (SceneStep) -> Unit
) {
    private val _state = MutableStateFlow(SceneRuntimeState())
    val state: StateFlow<SceneRuntimeState> = _state.asStateFlow()

    private var job: Job? = null

    fun start(scene: AutomationScene) {
        stop()
        if (scene.steps.isEmpty()) return
        job = scope.launch {
            var idx = 0
            while (true) {
                val step = scene.steps[idx]
                onApplyStep(step)
                val dur = step.durationSec.coerceAtLeast(1)
                for (rem in dur downTo 1) {
                    _state.value = SceneRuntimeState(
                        running = true,
                        activeSceneId = scene.id,
                        activeSceneName = scene.name,
                        stepIndex = idx,
                        totalSteps = scene.steps.size,
                        remainingSec = rem
                    )
                    delay(1000L)
                }
                idx++
                if (idx >= scene.steps.size) {
                    if (scene.loop) idx = 0 else break
                }
            }
            _state.value = SceneRuntimeState()
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        _state.value = SceneRuntimeState()
    }
}
