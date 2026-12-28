package com.jarvis.assistant.live

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.jarvis.assistant.data.AvatarId
import com.jarvis.assistant.data.JarvisConstants

/**
 * Gemini Live function declarations for all 26 Jarvis Ultra tools.
 */
object ToolDeclarations {

    fun buildFunctionDeclarations(): JsonArray = JsonArray().apply {
        add(decl("inspect_screen", "Inspect visible labeled elements and coordinates on the current screen."))

        add(decl("tap", "Tap or long-press an element from inspect_screen.",
            props = mapOf(
                "number" to prop("integer", "1-based element number"),
                "label" to prop("string", "Exact element label"),
                "mode" to prop("string", "tap or long_press", listOf("tap", "long_press")),
                "user_confirmed" to prop("boolean", "True only after user confirms destructive action")
            ), required = listOf("number", "label")))

        add(decl("tap_xy", "Tap or long-press exact screen pixel coordinates (x, y).",
            props = mapOf(
                "x" to prop("integer", "X pixel coordinate"),
                "y" to prop("integer", "Y pixel coordinate"),
                "mode" to prop("string", "tap or long_press", listOf("tap", "long_press"))
            ), required = listOf("x", "y")))

        add(decl("swipe_drag", "Swipe or drag from (x1, y1) to (x2, y2).",
            props = mapOf(
                "x1" to prop("integer", "Start X"),
                "y1" to prop("integer", "Start Y"),
                "x2" to prop("integer", "End X"),
                "y2" to prop("integer", "End Y"),
                "duration_ms" to prop("integer", "Duration in ms (120..2500)")
            ), required = listOf("x1", "y1", "x2", "y2")))

        add(decl("type_text", "Type Bangla or English text into an editable field.",
            props = mapOf(
                "number" to prop("integer", "1-based element number"),
                "label" to prop("string", "Exact element label"),
                "text" to prop("string", "Text to type"),
                "submit" to prop("boolean", "Press enter after typing"),
                "clear_first" to prop("boolean", "Clear existing text first")
            ), required = listOf("number", "label", "text")))

        add(decl("scroll", "Scroll the current screen.",
            props = mapOf(
                "direction" to prop("string", "Scroll direction", listOf("down", "up", "left", "right")),
                "amount" to prop("string", "step or page", listOf("step", "page"))
            ), required = listOf("direction")))

        add(decl("press_key", "Press a system or keyboard key.",
            props = mapOf(
                "key" to prop("string", "Key name", listOf(
                    "back", "home", "recents", "notifications", "quick_settings",
                    "power_dialog", "screenshot", "lock_screen", "enter",
                    "copy", "paste", "select_all", "delete"
                ))
            ), required = listOf("key")))

        add(decl("wait", "Wait briefly for loading screen then inspect again.",
            props = mapOf("ms" to prop("integer", "Milliseconds (200..2500)")),
            required = listOf("ms")))

        add(decl("list_apps", "List installed launcher apps (optionally filtered).",
            props = mapOf("filter" to prop("string", "Optional keyword filter"))))

        add(decl("open_app", "Open an installed app by name or package.",
            props = mapOf("app_name" to prop("string", "App name or package")),
            required = listOf("app_name")))

        add(decl("open_url", "Open a URL in browser or handler app.",
            props = mapOf("url" to prop("string", "Full URL")),
            required = listOf("url")))

        add(decl("media_control", "Control media playback.",
            props = mapOf("action" to prop("string", "Action", listOf("play", "pause", "play_pause", "next", "previous", "stop"))),
            required = listOf("action")))

        add(decl("set_volume", "Set or adjust media volume.",
            props = mapOf(
                "percent" to prop("integer", "0..100"),
                "direction" to prop("string", "up, down, mute, unmute", listOf("up", "down", "mute", "unmute"))
            )))

        add(decl("set_flashlight", "Turn flashlight on or off.",
            props = mapOf("on" to prop("boolean", "true for on, false for off")),
            required = listOf("on")))

        add(decl("set_alarm", "Set an alarm.",
            props = mapOf(
                "hour" to prop("integer", "0..23"),
                "minute" to prop("integer", "0..59"),
                "label" to prop("string", "Optional label")
            ), required = listOf("hour", "minute")))

        add(decl("set_timer", "Start a countdown timer.",
            props = mapOf(
                "seconds" to prop("integer", "Duration in seconds"),
                "label" to prop("string", "Optional label")
            ), required = listOf("seconds")))

        add(decl("call_contact", "Call a contact or phone number.",
            props = mapOf(
                "name" to prop("string", "Contact name or phone number"),
                "user_confirmed" to prop("boolean", "True after user confirms")
            ), required = listOf("name")))

        add(decl("shell_exec", "Run a shell or root (su) command on the Android device.",
            props = mapOf(
                "command" to prop("string", "Shell command"),
                "use_root" to prop("boolean", "Use su root if available (default true)"),
                "user_confirmed" to prop("boolean", "True after user confirms destructive command")
            ), required = listOf("command")))

        add(decl("file_list", "List files in a directory (supports root paths when rooted).",
            props = mapOf(
                "path" to prop("string", "Directory path, e.g. /sdcard or /data"),
                "use_root" to prop("boolean", "Use root if available")
            ), required = listOf("path")))

        add(decl("file_read", "Read a text/config file from the device.",
            props = mapOf(
                "path" to prop("string", "Absolute file path"),
                "use_root" to prop("boolean", "Use root if available")
            ), required = listOf("path")))

        add(decl("file_write", "Write or append text/code to a file (supports Bangla & multiline).",
            props = mapOf(
                "path" to prop("string", "Absolute file path"),
                "content" to prop("string", "File content"),
                "append" to prop("boolean", "Append instead of overwrite"),
                "use_root" to prop("boolean", "Use root if available"),
                "user_confirmed" to prop("boolean", "True after user confirms system path write")
            ), required = listOf("path", "content")))

        add(decl("file_manage", "Create folder, copy, move, chmod, stat, or delete files.",
            props = mapOf(
                "op" to prop("string", "Operation", listOf("mkdir", "copy", "move", "delete", "chmod", "stat")),
                "src" to prop("string", "Source path"),
                "dst" to prop("string", "Destination path or chmod mode"),
                "use_root" to prop("boolean", "Use root if available"),
                "user_confirmed" to prop("boolean", "True after user confirms delete")
            ), required = listOf("op", "src")))

        add(decl("system_setting", "Read or modify Android system, secure, or global settings.",
            props = mapOf(
                "action" to prop("string", "Action", listOf("get", "put", "delete", "list")),
                "namespace" to prop("string", "Namespace", listOf("system", "secure", "global")),
                "key" to prop("string", "Setting key"),
                "value" to prop("string", "Value for put"),
                "user_confirmed" to prop("boolean", "True after user confirms delete")
            ), required = listOf("action", "namespace")))

        add(decl("input_event", "Kernel-level mouse/touch/keyboard injection via Android input command.",
            props = mapOf(
                "type" to prop("string", "Event type", listOf("tap", "swipe", "drag", "long_press", "text", "keyevent")),
                "x" to prop("integer", "X"),
                "y" to prop("integer", "Y"),
                "x2" to prop("integer", "End X"),
                "y2" to prop("integer", "End Y"),
                "duration_ms" to prop("integer", "Duration ms"),
                "text" to prop("string", "Text for type=text"),
                "keycode" to prop("string", "Android keycode e.g. KEYCODE_ENTER")
            ), required = listOf("type")))

        add(decl("toggle_radio", "Toggle Wi-Fi, mobile data, Bluetooth, airplane, rotation, dark mode, or brightness.",
            props = mapOf(
                "target" to prop("string", "Target", listOf("wifi", "data", "bluetooth", "airplane", "rotation", "dark_mode", "brightness")),
                "state" to prop("string", "on, off, or brightness 0..255")
            ), required = listOf("target", "state")))

        add(decl("build_website", "Create a complete modern responsive HTML/CSS/JS website file and open it in browser.",
            props = mapOf(
                "folder_name" to prop("string", "Short folder name e.g. portfolio_site"),
                "html_content" to prop("string", "Complete self-contained HTML5 document with CSS and JS"),
                "open_in_browser" to prop("boolean", "Open immediately in browser (default true)")
            ), required = listOf("folder_name", "html_content")))

        add(decl("set_voice", "Switch assistant voice.",
            props = mapOf("name" to prop("string", "Voice name", JarvisConstants.ALL_VOICES)),
            required = listOf("name")))

        add(decl("set_avatar", "Switch the animated assistant avatar (cat, rooster, duck, etc.).",
            props = mapOf("avatar_id" to prop("string", "Avatar ID", AvatarId.entries.map { it.id })),
            required = listOf("avatar_id")))

        add(decl("task_done", "Call once when a task is verified complete.",
            props = mapOf("summary" to prop("string", "Short Bangla summary of what was done")),
            required = listOf("summary")))
    }

    private fun decl(
        name: String,
        description: String,
        props: Map<String, JsonObject> = emptyMap(),
        required: List<String> = emptyList()
    ): JsonObject = JsonObject().apply {
        addProperty("name", name)
        addProperty("description", description)
        if (props.isNotEmpty()) {
            add("parameters", JsonObject().apply {
                addProperty("type", "OBJECT")
                add("properties", JsonObject().apply {
                    for ((k, v) in props) add(k, v)
                })
                if (required.isNotEmpty()) {
                    add("required", JsonArray().apply { required.forEach { add(it) } })
                }
            })
        }
    }

    private fun prop(type: String, description: String, enumValues: List<String>? = null): JsonObject =
        JsonObject().apply {
            addProperty("type", type.uppercase())
            addProperty("description", description)
            if (!enumValues.isNullOrEmpty()) {
                add("enum", JsonArray().apply { enumValues.forEach { add(it) } })
            }
        }
}
