package com.deniz.xagentcv.ml

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.os.Process
import android.util.Log
import java.util.concurrent.atomic.AtomicInteger

/** One reading of the app's memory use, in megabytes. */
data class MemorySnapshot(
    /** Proportional set size of the whole process: the number to compare with the 2 GB target. */
    val totalPssMb: Int,
    /** The part of [totalPssMb] that is native heap (model weights and tensors live here). */
    val nativePssMb: Int,
    val javaHeapMb: Int,
    val nativeHeapAllocatedMb: Int,
    /** Free memory on the whole device. */
    val deviceAvailableMb: Int,
    val deviceLowMemory: Boolean,
)

/**
 * Reads and logs memory use (tag `XAgentMemory`).
 *
 * Uses `Debug.getMemoryInfo` for a fresh reading of this process (total and native PSS) and also
 * logs `ActivityManager.getProcessMemoryInfo`, which Android may answer from a cached sample.
 * Reading takes a few milliseconds to a few hundred, so call it off the main thread.
 */
object MemoryLog {
    private const val TAG = "XAgentMemory"
    private val peakPssMb = AtomicInteger(0)

    /** Highest total PSS seen so far in this process, in megabytes. */
    val peakMb: Int get() = peakPssMb.get()

    fun snapshot(context: Context): MemorySnapshot {
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        val runtime = Runtime.getRuntime()
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val device = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(device)
        val snapshot = MemorySnapshot(
            totalPssMb = info.totalPss / 1024,
            nativePssMb = info.nativePss / 1024,
            javaHeapMb = ((runtime.totalMemory() - runtime.freeMemory()) / MB).toInt(),
            nativeHeapAllocatedMb = (Debug.getNativeHeapAllocatedSize() / MB).toInt(),
            deviceAvailableMb = (device.availMem / MB).toInt(),
            deviceLowMemory = device.lowMemory,
        )
        peakPssMb.accumulateAndGet(snapshot.totalPssMb, ::maxOf)
        return snapshot
    }

    fun log(context: Context, label: String): MemorySnapshot {
        val snapshot = snapshot(context)
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val sampled = runCatching {
            activityManager.getProcessMemoryInfo(intArrayOf(Process.myPid())).firstOrNull()?.totalPss?.div(1024)
        }.getOrNull()
        Log.i(
            TAG,
            "$label: total PSS ${snapshot.totalPssMb} MB (native ${snapshot.nativePssMb} MB), " +
                "Java heap ${snapshot.javaHeapMb} MB, native heap allocated ${snapshot.nativeHeapAllocatedMb} MB, " +
                "ActivityManager PSS ${sampled ?: "-"} MB, device free ${snapshot.deviceAvailableMb} MB, " +
                "peak PSS ${peakMb} MB",
        )
        return snapshot
    }

    private const val MB = 1024L * 1024L
}
