package com.jarvis.assistant.tools

import android.content.Context
import android.content.pm.PackageManager
import android.util.Base64
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.jarvis.assistant.data.DebugLogger
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Full device power layer: Root (su / Magisk / KernelSU / APatch) + shell fallback,
 * arbitrary filesystem access, Android system/secure/global settings, radio toggles,
 * and kernel-level mouse/keyboard injection via `input`.
 */
class RootShellTools(private val context: Context) {

    @Volatile
    private var rootChecked = false

    @Volatile
    private var rootAvailable = false

    @Volatile
    private var shizukuInstalled = false

    fun checkCapabilities(force: Boolean = false): String {
        if (!rootChecked || force) {
            shizukuInstalled = isPackageInstalled("moe.shizuku.privileged.api")
            val test = runRawProcess(command = "id", useRoot = true, timeoutSec = 4L)
            rootAvailable = test.exitCode == 0 && test.stdout.contains("uid=0")
            rootChecked = true
            val status = when {
                rootAvailable -> "ROOT (uid=0)"
                shizukuInstalled -> "SH (Shizuku app found)"
                else -> "SH (Non-Root)"
            }
            DebugLogger.updateRootStatus(status)
            DebugLogger.i("ROOT", "Capability check: $status")
            return status
        }
        return when {
            rootAvailable -> "ROOT (uid=0)"
            shizukuInstalled -> "SH (Shizuku app found)"
            else -> "SH (Non-Root)"
        }
    }

    fun hasRoot(): Boolean {
        if (!rootChecked) checkCapabilities()
        return rootAvailable
    }

    fun shellExec(
        command: String,
        useRoot: Boolean,
        confirmDestructive: Boolean,
        userConfirmed: Boolean
    ): JsonObject {
        val cmd = command.trim()
        if (cmd.isEmpty()) return fail("invalid_arg", "command is required.")

        if (confirmDestructive && !userConfirmed && BlockedApps.isDestructiveShellCommand(cmd)) {
            return needsConfirm("Run destructive command: $cmd")
        }

        val actualRoot = useRoot && hasRoot()
        val res = runRawProcess(cmd, useRoot = actualRoot, timeoutSec = 10L)
        return JsonObject().apply {
            addProperty("ok", res.exitCode == 0)
            addProperty("root_used", actualRoot)
            addProperty("exit_code", res.exitCode)
            addProperty("stdout", res.stdout.take(MAX_OUTPUT_CHARS))
            if (res.stderr.isNotBlank()) addProperty("stderr", res.stderr.take(1000))
            if (useRoot && !actualRoot) {
                addProperty("note", "Device is not rooted (su unavailable); executed in app shell.")
            }
        }
    }

    fun fileList(path: String, useRoot: Boolean): JsonObject {
        val target = path.trim().ifBlank { "/sdcard" }
        val actualRoot = useRoot && hasRoot()
        if (!actualRoot) {
            val dir = File(target)
            if (dir.exists() && dir.canRead()) {
                val items = dir.listFiles()?.sortedBy { it.name.lowercase() }?.take(120) ?: emptyList()
                val arr = JsonArray()
                for (f in items) {
                    val tag = if (f.isDirectory) "D" else "F"
                    arr.add("$tag ${f.name} (${if (f.isFile) "${f.length()}B" else "dir"})")
                }
                return JsonObject().apply {
                    addProperty("ok", true)
                    addProperty("path", target)
                    addProperty("root_used", false)
                    add("entries", arr)
                }
            }
        }
        val quoted = shellQuote(target)
        val res = runRawProcess("ls -la $quoted", useRoot = actualRoot, timeoutSec = 6L)
        return JsonObject().apply {
            addProperty("ok", res.exitCode == 0)
            addProperty("path", target)
            addProperty("root_used", actualRoot)
            addProperty("output", res.stdout.take(MAX_OUTPUT_CHARS))
            if (res.stderr.isNotBlank()) addProperty("stderr", res.stderr.take(800))
        }
    }

    fun fileRead(path: String, useRoot: Boolean): JsonObject {
        val target = path.trim()
        if (target.isEmpty()) return fail("invalid_arg", "path is required.")
        val actualRoot = useRoot && hasRoot()
        if (!actualRoot) {
            val f = File(target)
            if (f.exists() && f.isFile && f.canRead()) {
                val text = runCatching { f.readText().take(MAX_OUTPUT_CHARS) }.getOrNull()
                if (text != null) {
                    return JsonObject().apply {
                        addProperty("ok", true)
                        addProperty("path", target)
                        addProperty("size", f.length())
                        addProperty("content", text)
                    }
                }
            }
        }
        val res = runRawProcess("head -c $MAX_OUTPUT_CHARS ${shellQuote(target)}", useRoot = actualRoot, timeoutSec = 6L)
        return JsonObject().apply {
            addProperty("ok", res.exitCode == 0)
            addProperty("path", target)
            addProperty("root_used", actualRoot)
            addProperty("content", res.stdout.take(MAX_OUTPUT_CHARS))
            if (res.stderr.isNotBlank()) addProperty("stderr", res.stderr.take(800))
        }
    }

    fun fileWrite(
        path: String,
        content: String,
        append: Boolean,
        useRoot: Boolean,
        confirmDestructive: Boolean,
        userConfirmed: Boolean
    ): JsonObject {
        val target = path.trim()
        if (target.isEmpty()) return fail("invalid_arg", "path is required.")

        if (confirmDestructive && !userConfirmed && BlockedApps.isSensitivePathWrite(target)) {
            return needsConfirm("Write to system path: $target")
        }

        val actualRoot = useRoot && hasRoot()
        if (!actualRoot) {
            val f = File(target)
            val wrote = runCatching {
                f.parentFile?.mkdirs()
                if (append) f.appendText(content) else f.writeText(content)
                true
            }.getOrDefault(false)
            if (wrote) {
                return ok("Wrote ${content.length} chars to $target", mapOf("root_used" to "false"))
            }
        }

        // Base64 pipe avoids shell escaping bugs on Bangla/multiline/quoted content!
        val b64 = Base64.encodeToString(content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        val op = if (append) ">>" else ">"
        val res = runRawProcess(
            "mkdir -p $(dirname ${shellQuote(target)}) && echo ${shellQuote(b64)} | base64 -d $op ${shellQuote(target)}",
            useRoot = actualRoot,
            timeoutSec = 8L
        )
        return JsonObject().apply {
            addProperty("ok", res.exitCode == 0)
            addProperty("path", target)
            addProperty("root_used", actualRoot)
            addProperty("exit_code", res.exitCode)
            if (res.stderr.isNotBlank()) addProperty("stderr", res.stderr.take(800))
        }
    }

    fun fileManage(
        op: String,
        src: String,
        dst: String,
        useRoot: Boolean,
        confirmDestructive: Boolean,
        userConfirmed: Boolean
    ): JsonObject {
        val cleanOp = op.lowercase().trim()
        val s = src.trim()
        val d = dst.trim()
        if (s.isEmpty()) return fail("invalid_arg", "src path is required.")

        if (confirmDestructive && !userConfirmed && (cleanOp == "delete" || cleanOp == "rm")) {
            return needsConfirm("Delete permanently: $s")
        }

        val actualRoot = useRoot && hasRoot()
        val cmd = when (cleanOp) {
            "mkdir" -> "mkdir -p ${shellQuote(s)}"
            "delete", "rm" -> "rm -rf ${shellQuote(s)}"
            "copy", "cp" -> {
                if (d.isEmpty()) return fail("invalid_arg", "dst is required for copy.")
                "cp -rf ${shellQuote(s)} ${shellQuote(d)}"
            }
            "move", "mv", "rename" -> {
                if (d.isEmpty()) return fail("invalid_arg", "dst is required for move.")
                "mv ${shellQuote(s)} ${shellQuote(d)}"
            }
            "chmod" -> {
                if (d.isEmpty()) return fail("invalid_arg", "dst must be permission mode like 755.")
                "chmod ${shellQuote(d)} ${shellQuote(s)}"
            }
            "stat", "info" -> "ls -ld ${shellQuote(s)} && du -sh ${shellQuote(s)} 2>/dev/null"
            else -> return fail("invalid_op", "Supported: mkdir, delete, copy, move, chmod, stat")
        }
        val res = runRawProcess(cmd, useRoot = actualRoot, timeoutSec = 10L)
        return JsonObject().apply {
            addProperty("ok", res.exitCode == 0)
            addProperty("op", cleanOp)
            addProperty("root_used", actualRoot)
            addProperty("output", res.stdout.take(1500))
            if (res.stderr.isNotBlank()) addProperty("stderr", res.stderr.take(800))
        }
    }

    fun systemSetting(
        action: String,
        namespace: String,
        key: String,
        value: String,
        confirmDestructive: Boolean,
        userConfirmed: Boolean
    ): JsonObject {
        val ns = namespace.lowercase().trim()
        if (ns !in setOf("system", "secure", "global")) {
            return fail("invalid_namespace", "Use system, secure, or global.")
        }
        val act = action.lowercase().trim()
        val k = key.trim()
        if (act == "delete" && confirmDestructive && !userConfirmed) {
            return needsConfirm("Delete Android setting $ns/$k")
        }
        val cmd = when (act) {
            "get" -> "settings get $ns ${shellQuote(k)}"
            "put" -> "settings put $ns ${shellQuote(k)} ${shellQuote(value)}"
            "delete" -> "settings delete $ns ${shellQuote(k)}"
            "list" -> "settings list $ns"
            else -> return fail("invalid_action", "Use get, put, delete, or list.")
        }
        val actualRoot = hasRoot()
        val res = runRawProcess(cmd, useRoot = actualRoot, timeoutSec = 6L)
        return JsonObject().apply {
            addProperty("ok", res.exitCode == 0)
            addProperty("root_used", actualRoot)
            addProperty("namespace", ns)
            addProperty("key", k)
            addProperty("value", res.stdout.trim().take(MAX_OUTPUT_CHARS))
            if (res.stderr.isNotBlank()) addProperty("stderr", res.stderr.take(800))
        }
    }

    fun inputEvent(
        type: String,
        x: Int,
        y: Int,
        x2: Int,
        y2: Int,
        durationMs: Int,
        text: String,
        keycode: String
    ): JsonObject {
        val cmd = when (type.lowercase().trim()) {
            "tap" -> "input tap $x $y"
            "swipe" -> "input swipe $x $y $x2 $y2 ${durationMs.coerceIn(50, 5000)}"
            "drag" -> "input draganddrop $x $y $x2 $y2 ${durationMs.coerceIn(100, 5000)}"
            "text" -> "input text ${shellQuote(text.replace(" ", "%s"))}"
            "keyevent", "key" -> {
                val safeKey = keycode.trim().ifBlank { "KEYCODE_ENTER" }
                "input keyevent ${shellQuote(safeKey)}"
            }
            "long_press" -> "input swipe $x $y $x $y ${durationMs.coerceIn(500, 3000)}"
            else -> return fail("invalid_type", "Use tap, swipe, drag, long_press, text, or keyevent.")
        }
        val actualRoot = hasRoot()
        val res = runRawProcess(cmd, useRoot = actualRoot, timeoutSec = 6L)
        return JsonObject().apply {
            addProperty("ok", res.exitCode == 0)
            addProperty("root_used", actualRoot)
            addProperty("cmd", cmd)
            if (res.stderr.isNotBlank()) addProperty("stderr", res.stderr.take(500))
        }
    }

    fun toggleRadio(target: String, state: String): JsonObject {
        val on = state.lowercase().trim() in setOf("on", "true", "enable", "1")
        val valNum = if (on) "1" else "0"
        val cmd = when (target.lowercase().trim()) {
            "wifi" -> if (on) "svc wifi enable" else "svc wifi disable"
            "data", "mobile_data" -> if (on) "svc data enable" else "svc data disable"
            "bluetooth", "bt" -> if (on) "svc bluetooth enable" else "svc bluetooth disable"
            "airplane" -> "settings put global airplane_mode_on $valNum && am broadcast -a android.intent.action.AIRPLANE_MODE --ez state $on"
            "rotation", "auto_rotate" -> "settings put system accelerometer_rotation $valNum"
            "dark_mode" -> if (on) "cmd uimode night yes" else "cmd uimode night no"
            "brightness" -> {
                val b = state.toIntOrNull()?.coerceIn(0, 255) ?: if (on) 200 else 60
                "settings put system screen_brightness_mode 0 && settings put system screen_brightness $b"
            }
            else -> return fail("invalid_target", "Use wifi, data, bluetooth, airplane, rotation, dark_mode, or brightness.")
        }
        val actualRoot = hasRoot()
        val res = runRawProcess(cmd, useRoot = actualRoot, timeoutSec = 6L)
        return JsonObject().apply {
            addProperty("ok", res.exitCode == 0)
            addProperty("root_used", actualRoot)
            addProperty("target", target)
            addProperty("state", state)
            if (res.stderr.isNotBlank()) addProperty("stderr", res.stderr.take(600))
        }
    }

    private data class ProcessResult(val exitCode: Int, val stdout: String, val stderr: String)

    private fun runRawProcess(command: String, useRoot: Boolean, timeoutSec: Long): ProcessResult {
        return try {
            val argv = if (useRoot) arrayOf("su", "-c", command) else arrayOf("sh", "-c", command)
            val process = ProcessBuilder(*argv).start()

            val stdoutBuf = ByteArrayOutputStream()
            val stderrBuf = ByteArrayOutputStream()
            val outThread = Thread {
                runCatching { process.inputStream.copyTo(stdoutBuf) }
            }.apply { start() }
            val errThread = Thread {
                runCatching { process.errorStream.copyTo(stderrBuf) }
            }.apply { start() }

            val finished = process.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                outThread.join(300)
                errThread.join(300)
                return ProcessResult(-1, stdoutBuf.toString("UTF-8"), "Timed out after ${timeoutSec}s")
            }
            outThread.join(500)
            errThread.join(500)
            ProcessResult(
                exitCode = process.exitValue(),
                stdout = stdoutBuf.toString("UTF-8"),
                stderr = stderrBuf.toString("UTF-8")
            )
        } catch (t: Throwable) {
            ProcessResult(-2, "", t.message ?: "Process failed")
        }
    }

    private fun isPackageInstalled(pkg: String): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES)
            true
        }.getOrDefault(false)
    }

    private fun shellQuote(s: String): String = "'" + s.replace("'", "'\''") + "'"

    private fun needsConfirm(detail: String): JsonObject = JsonObject().apply {
        addProperty("ok", false)
        addProperty("error", "needs_confirmation")
        addProperty("detail", detail)
        addProperty("hint", "Read the exact command/target back to the user and wait for a clear yes, then pass user_confirmed=true.")
    }

    private fun ok(message: String, extras: Map<String, String> = emptyMap()): JsonObject = JsonObject().apply {
        addProperty("ok", true)
        addProperty("message", message)
        for ((k, v) in extras) addProperty(k, v)
    }

    private fun fail(error: String, hint: String): JsonObject = JsonObject().apply {
        addProperty("ok", false)
        addProperty("error", error)
        addProperty("hint", hint)
    }

    companion object {
        private const val MAX_OUTPUT_CHARS = 3500
    }
}
