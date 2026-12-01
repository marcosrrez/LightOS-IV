package com.lightos.iv.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.os.UserManager
import android.provider.MediaStore
import android.provider.Telephony
import android.telecom.TelecomManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.Collator
import java.util.concurrent.Executors

/**
 * Installed apps via [LauncherApps]: covers work profiles, and pushes installs, removals
 * and updates live through a callback. Loading happens off the main thread.
 */
class AppRepository(private val context: Context) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)
    private val owner = userManager.getSerialNumberForUser(android.os.Process.myUserHandle())
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "lightos-apps").apply { priority = Thread.NORM_PRIORITY - 1 } }
    private val main = Handler(Looper.getMainLooper())

    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    val apps: StateFlow<List<AppEntry>> = _apps.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) = reload()
        override fun onPackageAdded(packageName: String, user: UserHandle) = reload()
        override fun onPackageChanged(packageName: String, user: UserHandle) = reload()
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
    }

    fun start() {
        launcherApps.registerCallback(callback, main)
        reload()
    }

    fun reload() {
        io.execute {
            val collator = Collator.getInstance().apply { strength = Collator.PRIMARY }
            val list = try {
                val searchable = searchActivities()
                userManager.userProfiles.flatMap { user ->
                    val serial = userManager.getSerialNumberForUser(user)
                    launcherApps.getActivityList(null, user).map { info ->
                        val name = info.label.toString().trim()
                        AppEntry(
                            name = name,
                            packageName = info.componentName.packageName,
                            className = info.componentName.className,
                            userSerial = serial,
                            searchActivity = if (serial == owner) searchable[info.componentName.packageName] else null,
                            profileName = if (serial == owner) null
                            else context.packageManager.getUserBadgedLabel(name, user).toString(),
                        )
                    }
                }
                    .filter { it.packageName != context.packageName }
                    .sortedWith(compareBy(collator) { it.name })
            } catch (_: Exception) {
                // Keep the apps already known: an empty list would look like they're all gone.
                _apps.value
            }
            _apps.value = list
            _loaded.value = true
        }
    }

    /** Apps that accept a search from any other app, by package. */
    private fun searchActivities(): Map<String, String> = runCatching {
        context.packageManager.queryIntentActivities(Intent(Intent.ACTION_SEARCH), 0)
            .mapNotNull { it.activityInfo }
            .filter { it.exported && it.permission == null }
            .associate { it.packageName to it.name }
    }.getOrDefault(emptyMap())

    fun find(packageName: String): AppEntry? = _apps.value.firstOrNull { it.packageName == packageName }

    fun find(slot: HomeSlot.App): AppEntry? = slot.findIn(_apps.value)

    /** Whether opening by package alone, which always means the owner's profile, opens the right copy. */
    fun isOwn(userSerial: Long?): Boolean = userSerial == null || userSerial == owner

    /** Launches with the system's clip-reveal from [sourceBounds] when given. */
    fun launch(app: AppEntry, sourceBounds: Rect? = null, options: Bundle? = null): Boolean = try {
        val user = checkNotNull(userManager.getUserForSerialNumber(app.userSerial))
        launcherApps.startMainActivity(ComponentName(app.packageName, app.className), user, sourceBounds, options)
        true
    } catch (_: Exception) {
        isOwn(app.userSerial) &&
            launchIntentFor(app.packageName)?.let { runCatching { context.startActivity(it) }.isSuccess } ?: false
    }

    /**
     * The app's own shortcuts ("New message", "Take a selfie"), in the app's order. Android
     * only shares them with the default home app. Binder call: keep it off the main thread.
     */
    fun shortcuts(app: AppEntry, limit: Int): List<ShortcutInfo> = try {
        val user = userManager.getUserForSerialNumber(app.userSerial)
        if (user == null || !launcherApps.hasShortcutHostPermission()) emptyList()
        else {
            val query = LauncherApps.ShortcutQuery()
                .setActivity(ComponentName(app.packageName, app.className))
                .setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
                )
            launcherApps.getShortcuts(query, user).orEmpty()
                .filter { it.isEnabled }
                .sortedWith(compareBy({ !it.isDeclaredInManifest }, { it.rank }))
                .take(limit)
        }
    } catch (_: Exception) {
        emptyList()
    }

    fun startShortcut(shortcut: ShortcutInfo): Boolean =
        runCatching { launcherApps.startShortcut(shortcut, null, null) }.isSuccess

    /** Fallback for packages we only know by name (agent tools, saved slots). */
    fun launchIntentFor(packageName: String): Intent? =
        context.packageManager.getLaunchIntentForPackage(packageName)?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

    fun openAppInfo(app: AppEntry): Boolean =
        runCatching {
            val user = checkNotNull(userManager.getUserForSerialNumber(app.userSerial))
            launcherApps.startAppDetailsActivity(ComponentName(app.packageName, app.className), user, null, null)
        }.isSuccess

    fun uninstall(app: AppEntry): Boolean =
        runCatching {
            // Without the profile, Android would offer to remove the owner's copy.
            val user = checkNotNull(userManager.getUserForSerialNumber(app.userSerial))
            context.startActivity(
                Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.packageName}"))
                    .putExtra(Intent.EXTRA_USER, user)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.isSuccess

    /**
     * First-run home words, built only from what is actually installed: the default
     * dialer and SMS app, Notes, Focus, the maps app and the camera, topped up with Today.
     */
    fun defaultSlots(): List<HomeSlot> {
        val pm = context.packageManager
        fun resolve(intent: Intent): String? =
            pm.resolveActivity(intent, 0)?.activityInfo?.packageName?.takeIf { it != "android" }

        fun word(label: String, packageName: String) = HomeSlot.App(label, packageName, userSerial = owner)

        val out = mutableListOf<HomeSlot>()
        runCatching { context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage }
            .getOrNull()?.let { out += word("Phone", it) }
        runCatching { Telephony.Sms.getDefaultSmsPackage(context) }
            .getOrNull()?.let { out += word("Messages", it) }
        out += HomeSlot.Tool(ToolId.Notes)
        out += HomeSlot.Tool(ToolId.Focus)
        resolve(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=")))?.let { out += word("Maps", it) }
        resolve(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))?.let { out += word("Camera", it) }
        if (out.size < 6) out += HomeSlot.Tool(ToolId.Today)
        return out.distinctBy { if (it is HomeSlot.App) it.packageName else it.label }.take(6)
    }
}
