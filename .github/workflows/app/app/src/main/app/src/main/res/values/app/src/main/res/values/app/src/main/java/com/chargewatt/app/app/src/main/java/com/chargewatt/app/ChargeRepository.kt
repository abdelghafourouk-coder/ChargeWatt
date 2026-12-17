package com.chargewatt.app

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * مصدر واحد للقراءات. يعمل ما دام هناك "عميل" واحد على الأقل:
 * الشاشة ظاهرة أو خدمة الاختبار تعمل. يقرأ مرة كل ثانية.
 */
object ChargeRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private var clients = 0
    private var reader: ChargeReader? = null

    private val _live = MutableStateFlow<ChargeSample?>(null)
    val live: StateFlow<ChargeSample?> = _live.asStateFlow()

    /** آخر 3 دقائق للرسم البياني */
    private val _recent = MutableStateFlow<List<ChargeSample>>(emptyList())
    val recent: StateFlow<List<ChargeSample>> = _recent.asStateFlow()

    /** عينات جلسة الاختبار (حتى ساعتين) */
    private val _session = MutableStateFlow<List<ChargeSample>>(emptyList())
    val session: StateFlow<List<ChargeSample>> = _session.asStateFlow()

    private val _recording = MutableStateFlow(false)
    val recording: StateFlow<Boolean> = _recording.asStateFlow()

    @Synchronized
    fun acquire(context: Context) {
        if (reader == null) reader = ChargeReader(context)
        clients++
        if (job == null) {
            _recent.value = emptyList()
            job = scope.launch { loop() }
        }
    }

    @Synchronized
    fun release() {
        clients = (clients - 1).coerceAtLeast(0)
        if (clients == 0) {
            job?.cancel()
            job = null
        }
    }

    @Synchronized
    fun startRecording() {
        _session.value = emptyList()
        _recording.value = true
    }

    @Synchronized
    fun stopRecording() {
        _recording.value = false
    }

    private suspend fun loop() {
        val r = reader ?: return
        while (true) {
            val s = r.read()
            _live.value = s
            _recent.value = (_recent.value + s).takeLast(180)
            if (_recording.value) {
                _session.value = (_session.value + s).takeLast(7200)
            }
            delay(1000)
        }
    }
}
