package com.jarvis.assistant

import android.app.Application
import com.jarvis.assistant.data.DebugLogger
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Application entry point installing a persistent crash logger for 100% debuggability.
 */
class JarvisApp : Application() {

    override fun onCreate() {
        super.onCreate()
        DebugLogger.init(this)
        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val report = "THREAD: ${thread.name}\nTIME: ${System.currentTimeMillis()}\n$sw"
                File(filesDir, "last_crash.txt").writeText(report)
                DebugLogger.e("CRASH", throwable.message ?: throwable.javaClass.simpleName)
            }
            prevHandler?.uncaughtException(thread, throwable)
        }
        DebugLogger.i("APP", "Jarvis Ultra initialized")
    }
}
