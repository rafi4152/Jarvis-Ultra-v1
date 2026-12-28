package com.jarvis.assistant.tools

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlinx.coroutines.runBlocking

/**
 * Direct system/app tools for fast execution without slow UI tapping.
 */
class DirectTools(private val context: Context) {

    private val calledContacts = HashSet<String>()

    fun listApps(filter: String): JsonObject {
        val pm = context.packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val candidates = pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
        val q = filter.trim().lowercase()
        val arr = JsonArray()
        candidates
            .map { ri ->
                val label = ri.loadLabel(pm)?.toString().orEmpty()
                val pkg = ri.activityInfo.packageName
                label to pkg
            }
            .distinctBy { it.second }
            .filter { (label, pkg) ->
                q.isEmpty() || label.lowercase().contains(q) || pkg.lowercase().contains(q)
            }
            .sortedBy { it.first.lowercase() }
            .take(60)
            .forEach { (label, pkg) ->
                arr.add("$label ($pkg)")
            }
        return JsonObject().apply {
            addProperty("ok", true)
            addProperty("count", arr.size())
            add("apps", arr)
        }
    }

    fun openApp(appName: String, powerMode: Boolean): JsonObject {
        val query = appName.trim()
        if (query.isEmpty()) return fail("invalid_arg", "app_name is required.")
        if (BlockedApps.isBlockedAppOrPackage(null, query, powerMode)) {
            return fail("blocked_app", "Blocked while Power Mode is off.")
        }

        val pm = context.packageManager
        // Support direct package name too
        val directLaunch = pm.getLaunchIntentForPackage(query)
        if (directLaunch != null) {
            directLaunch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return runCatching {
                context.startActivity(directLaunch)
                ok("Opened $query", mapOf("package" to query))
            }.getOrElse { fail("launch_failed", it.message ?: "Failed to launch app.") }
        }

        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val candidates = pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
        val matched = candidates.firstOrNull { ri ->
            ri.loadLabel(pm)?.toString().orEmpty().equals(query, ignoreCase = true)
        } ?: candidates.firstOrNull { ri ->
            ri.loadLabel(pm)?.toString().orEmpty().contains(query, ignoreCase = true)
        } ?: candidates.firstOrNull { ri ->
            ri.activityInfo.packageName.contains(query, ignoreCase = true)
        } ?: return fail("app_not_found", "No launcher app matching '$query'. Try list_apps.")

        val pkg = matched.activityInfo.packageName
        if (BlockedApps.isBlockedAppOrPackage(pkg, matched.loadLabel(pm)?.toString(), powerMode)) {
            return fail("blocked_app", "Blocked while Power Mode is off.")
        }

        val launch = pm.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: return fail("launch_failed", "App '$query' has no launch intent.")

        return runCatching {
            context.startActivity(launch)
            ok("Opened ${matched.loadLabel(pm)}", mapOf("package" to pkg))
        }.getOrElse { fail("launch_failed", it.message ?: "Failed to launch app.") }
    }

    fun openUrl(url: String): JsonObject {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return fail("invalid_arg", "url is required.")
        val normalized = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            ok("Opened URL", mapOf("url" to normalized))
        }.getOrElse { fail("open_url_failed", it.message ?: "Could not open URL.") }
    }

    fun mediaControl(action: String): JsonObject {
        val keyCode = when (action.lowercase().trim()) {
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "play_pause", "toggle" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next", "skip" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "prev", "back" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
            else -> return fail("invalid_action", "Unknown media action: $action")
        }
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val eventTime = SystemClock.uptimeMillis()
        audioManager.dispatchMediaKeyEvent(KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, keyCode, 0))
        audioManager.dispatchMediaKeyEvent(KeyEvent(eventTime, eventTime, KeyEvent.ACTION_UP, keyCode, 0))
        return ok("Media $action sent")
    }

    fun setVolume(percent: Int?, direction: String?): JsonObject {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val stream = AudioManager.STREAM_MUSIC
        val max = am.getStreamMaxVolume(stream).coerceAtLeast(1)

        when {
            percent != null -> {
                val clamped = percent.coerceIn(0, 100)
                val target = ((clamped / 100f) * max).toInt().coerceIn(0, max)
                am.setStreamVolume(stream, target, 0)
            }
            direction.equals("up", ignoreCase = true) -> am.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, 0)
            direction.equals("down", ignoreCase = true) -> am.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, 0)
            direction.equals("mute", ignoreCase = true) -> am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0)
            direction.equals("unmute", ignoreCase = true) -> am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0)
            else -> return fail("invalid_arg", "Provide percent or direction (up/down/mute/unmute).")
        }
        val nowPct = ((am.getStreamVolume(stream).toFloat() / max) * 100).toInt()
        return ok("Volume $nowPct%", mapOf("percent" to nowPct.toString()))
    }

    fun setFlashlight(on: Boolean): JsonObject {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        return runCatching {
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return fail("no_flash", "No flashlight available.")
            cm.setTorchMode(cameraId, on)
            ok(if (on) "Flashlight on" else "Flashlight off")
        }.getOrElse { fail("flashlight_failed", it.message ?: "Could not toggle flashlight.") }
    }

    fun setAlarm(hour: Int, minute: Int, label: String?): JsonObject {
        if (hour !in 0..23 || minute !in 0..59) {
            return fail("invalid_time", "Hour must be 0..23 and minute 0..59.")
        }
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            if (!label.isNullOrBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label.trim())
        }
        return runCatching {
            context.startActivity(intent)
            ok("Alarm set for %02d:%02d".format(hour, minute))
        }.getOrElse { fail("alarm_failed", it.message ?: "Could not set alarm.") }
    }

    fun setTimer(seconds: Int, label: String?): JsonObject {
        if (seconds <= 0) return fail("invalid_duration", "Timer seconds must be positive.")
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            if (!label.isNullOrBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label.trim())
        }
        return runCatching {
            context.startActivity(intent)
            ok("Timer started for $seconds seconds")
        }.getOrElse { fail("timer_failed", it.message ?: "Could not set timer.") }
    }

    fun callContact(name: String, confirmDestructive: Boolean, userConfirmed: Boolean): JsonObject {
        val query = name.trim()
        if (query.isEmpty()) return fail("invalid_arg", "Contact name or number is required.")

        val granted = runBlocking {
            PermissionProxyActivity.ensurePermissions(
                context,
                arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE)
            )
        }
        if (!granted) return fail("permission_denied", "Contacts or call permission was denied.")

        val resolvedNumber = resolveContactPhone(query) ?: query.takeIf { it.any(Char::isDigit) }
            ?: return fail("contact_not_found", "No contact matching '$query'.")

        val key = resolvedNumber.filter { it.isDigit() || it == '+' }
        if (confirmDestructive && key !in calledContacts && !userConfirmed) {
            return JsonObject().apply {
                addProperty("ok", false)
                addProperty("error", "needs_confirmation")
                addProperty("detail", "Call $query ($resolvedNumber)?")
                addProperty("hint", "Confirm calling $query before passing user_confirmed=true.")
            }
        }
        calledContacts.add(key)

        val hasCallPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED

        val intent = Intent(
            if (hasCallPermission) Intent.ACTION_CALL else Intent.ACTION_DIAL,
            Uri.parse("tel:$resolvedNumber")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            ok("Calling $query")
        }.getOrElse { fail("call_failed", it.message ?: "Could not place call.") }
    }

    private fun resolveContactPhone(query: String): String? {
        val cursor = context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            ),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$query%"),
            null
        ) ?: return null

        cursor.use { c ->
            while (c.moveToNext()) {
                val number = c.getString(1)?.trim()
                if (!number.isNullOrBlank()) return number
            }
        }
        return null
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
}
