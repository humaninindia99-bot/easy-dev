package com.easydev.app

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Global crash handler: persists the last crash (timestamp, thread, stack
 * trace) to filesDir/last_crash.txt so the next launch can show a friendly
 * dialog with the log, then delegates to the previous handler so the system
 * crash behaviour (process death / system dialog) is unchanged.
 */
object CrashHandler {
    private const val FILE_NAME = "last_crash.txt"
    private const val MAX_CHARS = 16_000

    @Volatile
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { writeCrash(appContext, thread, throwable) }
            if (previous != null) {
                previous.uncaughtException(thread, throwable)
            } else {
                // No previous handler: mimic the platform default.
                android.os.Process.killProcess(android.os.Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }

    private fun writeCrash(context: Context, thread: Thread, throwable: Throwable) {
        val trace = StringWriter().also { throwable.printStackTrace(PrintWriter(it)) }.toString()
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val text = buildString {
            append("time: ").append(stamp).append('\n')
            append("thread: ").append(thread.name).append('\n')
            append("exception: ").append(throwable.javaClass.name)
            throwable.message?.let { append(": ").append(it) }
            append("\n\n").append(trace)
        }.take(MAX_CHARS)
        val tmp = File(context.filesDir, "$FILE_NAME.tmp")
        tmp.writeText(text)
        val target = File(context.filesDir, FILE_NAME)
        if (!tmp.renameTo(target)) {
            target.writeText(text)
            tmp.delete()
        }
    }

    /** Last recorded crash log, or null when there is none. */
    fun readLastCrash(context: Context): String? = runCatching {
        val file = File(context.filesDir, FILE_NAME)
        if (file.exists() && file.length() > 0) file.readText().take(MAX_CHARS) else null
    }.getOrNull()

    fun clearLastCrash(context: Context) {
        runCatching { File(context.filesDir, FILE_NAME).delete() }
        runCatching { File(context.filesDir, "$FILE_NAME.tmp").delete() }
    }
}
