package com.example.ava.stubs

import com.example.ava.esphome.logger.Logger
import com.example.esphomeproto.api.LogLevel
import com.example.esphomeproto.api.SubscribeLogsResponse
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/** A [Logger] whose lines are pushed by the test through [lines]. */
class StubLogger : Logger {
    val level = MutableStateFlow(LogLevel.LOG_LEVEL_NONE)
    val lines = MutableSharedFlow<SubscribeLogsResponse>(extraBufferCapacity = 64)

    override fun setLogLevel(level: LogLevel) {
        this.level.value = level
    }

    override fun subscribe(): Flow<SubscribeLogsResponse> = lines
}
