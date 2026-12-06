package com.deniz.xagentcv

import android.util.Log

/**
 * Runs clean-up or best-effort code (closing, releasing, unbinding, reading an optional file name)
 * that must never take the app down. A failure is logged and otherwise ignored.
 */
inline fun quietly(what: String, block: () -> Unit) {
    try {
        block()
    } catch (t: Throwable) {
        Log.w("XAgent", "$what failed: $t")
    }
}
