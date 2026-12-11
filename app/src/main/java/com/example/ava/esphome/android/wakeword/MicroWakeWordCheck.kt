package com.example.ava.esphome.android.wakeword

import com.example.ava.wakewords.external.ModelRejected
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** microWakeWord feeds 40 mel features per frame (as `MICRO_FEATURES` of ioBroker.assistant's `wakeWords.ts`). */
private const val MICRO_FEATURES = 40

/**
 * Throws [ModelRejected] unless [model] loads in TFLite as a microWakeWord model would in [MicroWakeWord]:
 * input `[1, n, 40]`. Runs the interpreter once to allocate, nothing more. Call off the main thread.
 */
fun checkMicroWakeWordModel(model: ByteArray) {
    val buffer = ByteBuffer.allocateDirect(model.size).order(ByteOrder.nativeOrder()).apply {
        put(model)
        rewind()
    }
    val shape = try {
        Interpreter(buffer).use { interpreter ->
            interpreter.allocateTensors()
            interpreter.getInputTensor(0).shape()
        }
    } catch (e: Exception) {
        throw ModelRejected("TFLite cannot load the model: ${e.message}")
    }
    if (shape.size != 3 || shape[2] != MICRO_FEATURES)
        throw ModelRejected("not a microWakeWord model (input ${shape.contentToString()})")
}
