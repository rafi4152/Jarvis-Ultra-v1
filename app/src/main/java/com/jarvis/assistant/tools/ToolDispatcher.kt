package com.jarvis.assistant.tools

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import com.google.gson.JsonObject
import com.jarvis.assistant.data.AvatarId
import com.jarvis.assistant.data.DebugLogger
import com.jarvis.assistant.data.JarvisConstants
import com.jarvis.assistant.data.JarvisPreferences
import java.io.File
import java.util.ArrayDeque
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Dispatches all 26 Jarvis Ultra tools (Screen, Mouse/Keyboard, Direct, Root/Shell, File, Website Builder)
 * with 60-step autonomous agent budget and live latency telemetry.
 */
class ToolDispatcher(
    private val context: Context,
    private val prefs: JarvisPreferences,
    private val onVoiceSwitched: (String) -> Unit,
    private val onAvatarSwitched: (AvatarId) -> Unit = {}
) {

    data class AuditEntry(val timestampMs: Long, val tool: String, val ok: Boolean)

    private val screenInspector = ScreenInspector(context.applicationContext)
    private val directTools = DirectTools(context.applicationContext)
    val rootTools = RootShellTools(context.applicationContext)
    private val executor = Executors.newSingleThreadExecutor()

    private val cancelled = AtomicBoolean(false)
    private var stepsUsed = 0
    private var lastActionSignature = ""
    private var repeatCount = 0
    private val auditLog = ArrayDeque<AuditEntry>(MAX_AUDIT_ENTRIES)

    fun resetTaskState() {
        cancelled.set(false)
        stepsUsed = 0
        lastActionSignature = ""
        repeatCount = 0
    }

    fun cancel() {
        cancelled.set(true)
    }

    fun isPhoneTaskTool(name: String): Boolean {
        return name !in setOf("set_voice", "set_avatar", "task_done")
    }

    fun dispatch(name: String, args: JsonObject): JsonObject {
        if (cancelled.get()) {
            return recordAndReturn(name, fail("cancelled", "Stopped by user."))
        }

        if (name != "task_done" && stepsUsed >= MAX_STEPS) {
            return recordAndReturn(
                name,
                fail("step_limit", "Reached the 60-step autonomous budget. Report progress in Bangla.")
            )
        }

        val actionSig = buildRepeatSignature(name, args)
        if (actionSig == lastActionSignature && name !in setOf("wait", "inspect_screen", "scroll")) {
            repeatCount++
            if (repeatCount >= 4) {
                return recordAndReturn(
                    name,
                    fail("stuck", "Same action repeated 4 times. Try tap_xy, scroll, or shell_exec instead.")
                )
            }
        } else {
            lastActionSignature = actionSig
            repeatCount = 1
        }

        if (name != "task_done") stepsUsed++

        val t0 = System.currentTimeMillis()
        val future = executor.submit(Callable { executeTool(name, args) })
        val result = try {
            future.get(TOOL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (_: TimeoutException) {
            future.cancel(true)
            fail("timeout", "Tool '$name' timed out after ${TOOL_TIMEOUT_SECONDS}s.")
        } catch (t: Throwable) {
            fail("tool_error", t.message ?: "Tool execution failed.")
        }
        val elapsed = System.currentTimeMillis() - t0
        DebugLogger.recordToolCall(elapsed)
        DebugLogger.i("TOOL", "$name (${elapsed}ms) -> ok=${result.get("ok")?.asBoolean}")

        return recordAndReturn(name, result)
    }

    private fun executeTool(name: String, args: JsonObject): JsonObject {
        val powerMode = prefs.isPowerModeEnabled()
        val confirmDestructive = prefs.isConfirmDestructiveEnabled()

        return when (name) {
            // Screen & Pointer Control
            "inspect_screen" -> screenInspector.inspect(powerMode)
            "tap" -> screenInspector.tap(
                number = args.int("number"),
                label = args.str("label"),
                mode = args.str("mode", "tap"),
                powerMode = powerMode,
                confirmDestructive = confirmDestructive,
                userConfirmed = args.bool("user_confirmed", false)
            )
            "tap_xy" -> screenInspector.tapXy(
                x = args.int("x"),
                y = args.int("y"),
                mode = args.str("mode", "tap"),
                powerMode = powerMode
            )
            "swipe_drag" -> screenInspector.swipeDrag(
                x1 = args.int("x1"),
                y1 = args.int("y1"),
                x2 = args.int("x2"),
                y2 = args.int("y2"),
                durationMs = args.long("duration_ms", 320L),
                powerMode = powerMode
            )
            "type_text" -> screenInspector.typeText(
                number = args.int("number"),
                label = args.str("label"),
                text = args.str("text"),
                submit = args.bool("submit", false),
                clearFirst = args.bool("clear_first", false),
                powerMode = powerMode
            )
            "scroll" -> screenInspector.scroll(
                direction = args.str("direction", "down"),
                amount = args.str("amount", "step"),
                powerMode = powerMode
            )
            "press_key" -> screenInspector.pressKey(args.str("key"), powerMode)
            "wait" -> screenInspector.waitAndInspect(args.long("ms", 700L), powerMode)

            // Direct System Tools
            "list_apps" -> directTools.listApps(args.str("filter"))
            "open_app" -> directTools.openApp(args.str("app_name"), powerMode)
            "open_url" -> directTools.openUrl(args.str("url"))
            "media_control" -> directTools.mediaControl(args.str("action"))
            "set_volume" -> directTools.setVolume(
                percent = if (args.has("percent") && !args.get("percent").isJsonNull) args.int("percent") else null,
                direction = if (args.has("direction") && !args.get("direction").isJsonNull) args.str("direction") else null
            )
            "set_flashlight" -> directTools.setFlashlight(args.bool("on", false))
            "set_alarm" -> directTools.setAlarm(args.int("hour", -1), args.int("minute", -1), args.str("label").ifBlank { null })
            "set_timer" -> directTools.setTimer(args.int("seconds", -1), args.str("label").ifBlank { null })
            "call_contact" -> directTools.callContact(args.str("name"), confirmDestructive, args.bool("user_confirmed", false))

            // Root / Shell / Filesystem / Kernel Mouse-Keyboard / Website Builder
            "shell_exec" -> rootTools.shellExec(
                command = args.str("command"),
                useRoot = args.bool("use_root", true),
                confirmDestructive = confirmDestructive,
                userConfirmed = args.bool("user_confirmed", false)
            )
            "file_list" -> rootTools.fileList(args.str("path", "/sdcard"), args.bool("use_root", true))
            "file_read" -> rootTools.fileRead(args.str("path"), args.bool("use_root", true))
            "file_write" -> rootTools.fileWrite(
                path = args.str("path"),
                content = args.str("content"),
                append = args.bool("append", false),
                useRoot = args.bool("use_root", true),
                confirmDestructive = confirmDestructive,
                userConfirmed = args.bool("user_confirmed", false)
            )
            "file_manage" -> rootTools.fileManage(
                op = args.str("op"),
                src = args.str("src"),
                dst = args.str("dst"),
                useRoot = args.bool("use_root", true),
                confirmDestructive = confirmDestructive,
                userConfirmed = args.bool("user_confirmed", false)
            )
            "system_setting" -> rootTools.systemSetting(
                action = args.str("action"),
                namespace = args.str("namespace"),
                key = args.str("key"),
                value = args.str("value"),
                confirmDestructive = confirmDestructive,
                userConfirmed = args.bool("user_confirmed", false)
            )
            "input_event" -> rootTools.inputEvent(
                type = args.str("type"),
                x = args.int("x"),
                y = args.int("y"),
                x2 = args.int("x2"),
                y2 = args.int("y2"),
                durationMs = args.int("duration_ms", 250),
                text = args.str("text"),
                keycode = args.str("keycode")
            )
            "toggle_radio" -> rootTools.toggleRadio(args.str("target"), args.str("state"))
            "build_website" -> buildWebsite(
                folderName = args.str("folder_name", "my_site"),
                htmlContent = args.str("html_content"),
                openInBrowser = args.bool("open_in_browser", true)
            )

            // Persona Controls
            "set_voice" -> handleSetVoice(args.str("name"))
            "set_avatar" -> handleSetAvatar(args.str("avatar_id"))
            "task_done" -> {
                val summary = args.str("summary")
                resetTaskState()
                JsonObject().apply {
                    addProperty("ok", true)
                    addProperty("summary", summary)
                }
            }
            else -> fail("unknown_tool", "Unknown tool: $name")
        }
    }

    private fun buildWebsite(folderName: String, htmlContent: String, openInBrowser: Boolean): JsonObject {
        if (htmlContent.isBlank()) return fail("invalid_arg", "html_content is required.")
        val safeName = folderName.replace(Regex("""[^a-zA-Z0-9_-]"""), "_").ifBlank { "site_${System.currentTimeMillis()}" }
        val baseDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "JarvisWeb/$safeName"
        )
        val fallbackDir = File(context.getExternalFilesDir(null) ?: context.filesDir, "JarvisWeb/$safeName")

        val outFile = runCatching {
            baseDir.mkdirs()
            val f = File(baseDir, "index.html")
            f.writeText(htmlContent)
            f
        }.getOrElse {
            fallbackDir.mkdirs()
            val f = File(fallbackDir, "index.html")
            f.writeText(htmlContent)
            f
        }

        if (openInBrowser) {
            runCatching {
                val intent = Intent(Intent.ACTION_VIEW, Uri.fromFile(outFile)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    setDataAndType(Uri.parse("file://${outFile.absolutePath}"), "text/html")
                }
                context.startActivity(intent)
            }
        }
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("path", outFile.absolutePath)
            addProperty("bytes", htmlContent.toByteArray().size)
            addProperty("message", "Website saved to ${outFile.absolutePath}")
        }
    }

    private fun handleSetVoice(rawName: String): JsonObject {
        val matched = JarvisConstants.ALL_VOICES.firstOrNull { it.equals(rawName.trim(), ignoreCase = true) }
            ?: return fail("invalid_voice", "Use: ${JarvisConstants.ALL_VOICES.joinToString(", ")}")
        prefs.setVoice(matched)
        onVoiceSwitched(matched)
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("voice", matched)
        }
    }

    private fun handleSetAvatar(rawId: String): JsonObject {
        val q = rawId.trim().lowercase()
        val matched = AvatarId.entries.firstOrNull {
            it.id == q || it.labelEn.lowercase().contains(q) || it.labelBn.contains(q)
        } ?: return fail("invalid_avatar", "Available: ${AvatarId.entries.joinToString { it.id }}")
        prefs.setAvatar(matched)
        onAvatarSwitched(matched)
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("avatar", matched.id)
        }
    }

    private fun recordAndReturn(tool: String, result: JsonObject): JsonObject {
        val ok = result.get("ok")?.asBoolean ?: false
        synchronized(auditLog) {
            if (auditLog.size >= MAX_AUDIT_ENTRIES) auditLog.removeFirst()
            auditLog.addLast(AuditEntry(System.currentTimeMillis(), tool, ok))
        }
        return result
    }

    private fun buildRepeatSignature(name: String, args: JsonObject): String {
        return when (name) {
            "type_text", "file_write", "build_website" -> "$name:${args.str("label")}${args.str("path")}${args.str("folder_name")}"
            else -> "$name:$args"
        }
    }

    private fun fail(error: String, hint: String): JsonObject = JsonObject().apply {
        addProperty("ok", false)
        addProperty("error", error)
        addProperty("hint", hint)
    }

    private fun JsonObject.str(key: String, default: String = ""): String {
        val el = get(key) ?: return default
        return if (el.isJsonNull) default else el.asString
    }

    private fun JsonObject.int(key: String, default: Int = 0): Int {
        val el = get(key) ?: return default
        return if (el.isJsonNull) default else runCatching { el.asInt }.getOrDefault(default)
    }

    private fun JsonObject.long(key: String, default: Long = 0L): Long {
        val el = get(key) ?: return default
        return if (el.isJsonNull) default else runCatching { el.asLong }.getOrDefault(default)
    }

    private fun JsonObject.bool(key: String, default: Boolean = false): Boolean {
        val el = get(key) ?: return default
        return if (el.isJsonNull) default else runCatching { el.asBoolean }.getOrDefault(default)
    }

    companion object {
        private const val MAX_STEPS = 60
        private const val TOOL_TIMEOUT_SECONDS = 12L
        private const val MAX_AUDIT_ENTRIES = 80
    }
}
