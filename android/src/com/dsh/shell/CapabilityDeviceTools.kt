package com.dsh.shell

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.ContactsContract
import com.dsh.shell.CapabilityFileTools.Outcome

/** App and contacts tools: installed-package list (app_list), launch an app (app_launch),
 * and contact search (contacts_search).
 *
 * app_list needs no permission: getInstalledPackages(0) returns the apps the caller may see
 * (system apps plus apps with interaction history on Android 11+). app_launch needs a launchable
 * activity; contacts_search needs READ_CONTACTS, which the manifest declares and the user grants
 * at runtime. Permission failures surface as typed error codes, never as silent success.
 */
internal object CapabilityDeviceTools {
    private const val DEFAULT_APP_LIMIT = 100
    private const val MAX_APP_LIMIT = 500
    private const val DEFAULT_CONTACT_LIMIT = 50
    private const val MAX_CONTACT_LIMIT = 200

    /** [app_list]: installed packages with version and system flags. */
    fun appList(context: Context, args: Map<String, Any?>): Outcome {
        val limit = intArg(args, "limit", DEFAULT_APP_LIMIT, MAX_APP_LIMIT)
        val packages = runCatching { context.packageManager.getInstalledPackages(0) }
            .getOrNull() ?: return Outcome.err("query_failed", "getInstalledPackages failed (package query denied)")
        val lines = ArrayList<String>()
        for (info in packages.take(limit)) {
            val appInfo = info.applicationInfo
            val system = appInfo != null && appInfo.flags.and(ApplicationInfo.FLAG_SYSTEM) != 0
            lines.add("${info.packageName}  version=${info.versionName ?: "?"}  system=$system")
        }
        return Outcome.ok("apps: ${packages.size} installed, showing ${lines.size}\n" + lines.joinToString("\n"))
    }

    /** [app_launch]: start the launchable activity of a package. */
    fun appLaunch(context: Context, args: Map<String, Any?>, call: CallContext? = null): Outcome {
        val pkg = strArg(args, "package") ?: return Outcome.err("bad_args", "package is required")
        val intent = runCatching { context.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()
            ?: return Outcome.err("not_installed", "no launchable activity for package $pkg")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // A launch is a real side effect: re-check the call is still live right before acting.
        call?.ensureActive()
        // FR-CAP-4: decide the screen up front. Degradation never blocks the launch —
        // API 31–33 and shell-identity-less API 34+ keep working on the user's screen
        // (PRD 6.2, D-10 runtime gate; minSdk stays 31).
        // FR-SHK seam: announce the shell channel state (Shizuku or DSH's own ADB) so the
        // gate sees a fresh identity on every launch; pure state reads, no connection
        // side effects. Without this the Available path was unreachable on device.
        BackgroundScreen.markShellChannelReady(DeviceShell.readyFlow)
        val screenNote = BackgroundScreen.attemptBackgroundScreen(context, Build.VERSION.SDK_INT)
        val displayError = BackgroundScreen.lastDisplayError()
        val liveDisplay = BackgroundScreen.liveDisplayId()
        val component = intent.component?.flattenToShortString() ?: pkg
        return if (liveDisplay != null) {
            // M2b: the background screen is live — launch the app on it through the shell
            // channel (am start --display, uid 2000). Any failure keeps the M2a discipline:
            // lastDisplayError carries the reason and the launch continues on the user's screen.
            when (val launch = BackgroundScreen.launchOnBackground(liveDisplay, component)) {
                is BackgroundScreen.ShellLauncher.ShellLaunch.Started -> {
                    val muteNote = BackgroundScreen.muteLaunched(pkg)
                    Outcome.ok("launched $pkg on background display $liveDisplay" + muteNote, displayError)
                }
                is BackgroundScreen.ShellLauncher.ShellLaunch.Failed -> {
                    val fallbackError = BackgroundScreen.noteLaunchFallback(launch.reason)
                    runCatching { context.startActivity(intent) }
                        .fold(
                            { Outcome.ok("launched $pkg (background screen unavailable: $fallbackError)", fallbackError) },
                            { error -> Outcome.err("launch_failed", error.message ?: error.javaClass.simpleName, fallbackError) },
                        )
                }
            }
        } else {
            runCatching { context.startActivity(intent) }
                .fold(
                    { Outcome.ok("launched $pkg" + screenNote, displayError) },
                    { error -> Outcome.err("launch_failed", error.message ?: error.javaClass.simpleName, displayError) },
                )
        }
    }

    /** [contacts_search]: contacts whose display name matches a substring. */
    fun contactsSearch(context: Context, args: Map<String, Any?>): Outcome {
        val query = strArg(args, "query")?.takeIf { it.isNotBlank() }
            ?: return Outcome.err("bad_args", "query is required")
        val limit = intArg(args, "limit", DEFAULT_CONTACT_LIMIT, MAX_CONTACT_LIMIT)
        val cursor = runCatching {
            context.contentResolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(
                    ContactsContract.Contacts._ID,
                    ContactsContract.Contacts.DISPLAY_NAME,
                    ContactsContract.Contacts.HAS_PHONE_NUMBER,
                ),
                "${ContactsContract.Contacts.DISPLAY_NAME} LIKE ?",
                arrayOf("%$query%"),
                "${ContactsContract.Contacts.DISPLAY_NAME} ASC",
            )
        }.getOrNull() ?: return Outcome.err("query_failed", "contentResolver.query failed (READ_CONTACTS not granted?)")
        val lines = ArrayList<String>()
        cursor.use {
            while (lines.size < limit && it.moveToNext()) {
                val id = it.getString(0)
                val name = it.getString(1)
                val hasPhone = it.getInt(2)
                lines.add("[${lines.size + 1}] $name (phones=$hasPhone, id=$id)")
            }
        }
        if (lines.isEmpty()) {
            return Outcome.ok("no contacts match \"$query\"")
        }
        return Outcome.ok("contacts: ${lines.size} match \"$query\"\n" + lines.joinToString("\n"))
    }

    private fun strArg(args: Map<String, Any?>, key: String): String? {
        val raw = args[key]?.toString().orEmpty()
        return raw.takeIf { it.isNotEmpty() }
    }

    private fun intArg(args: Map<String, Any?>, key: String, default: Int, cap: Int): Int {
        val raw = (args[key]?.toString().orEmpty()).trim()
        if (raw.isEmpty()) return default
        val value = raw.toIntOrNull() ?: return default
        return value.coerceIn(0, cap)
    }
}
