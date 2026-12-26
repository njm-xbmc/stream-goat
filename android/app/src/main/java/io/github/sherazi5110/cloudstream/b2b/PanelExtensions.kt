package io.github.sherazi5110.cloudstream.b2b

import io.github.sherazi5110.cloudstream.App
import io.github.sherazi5110.cloudstream.PluginManager
import io.github.sherazi5110.cloudstream.RepositoryManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * B2B GOAT TV: the CloudStream extensions the panel gives everyone (Extensions page on the panel). The panel picks
 * the repositories and, in each, every extension or chosen ones; the app installs those and removes any other.
 * A viewer can't add or remove extensions, but can switch single ones off (and on again) on this device.
 */
object PanelExtensions {
    private val prefs get() = App.context.getSharedPreferences("b2b_extensions", 0)

    /** Switched off on this device (internal names). */
    fun isOff(internalName: String): Boolean = internalName in off()
    private fun off(): Set<String> = prefs.getStringSet("off", emptySet()).orEmpty()

    /** Switches an extension off (unloaded now, not loaded at start) or on again (loaded now). */
    fun setOff(internalName: String, value: Boolean) {
        prefs.edit().putStringSet("off", if (value) off() + internalName else off() - internalName).apply()
        val data = PluginManager.installed().firstOrNull { it.internalName == internalName } ?: return
        val file = PluginManager.localFile(data)
        if (value) file?.let { PluginManager.unloadPlugin(it.absolutePath) } ?: PluginManager.unloadPlugin(File(data.filePath).absolutePath)
        else if (file != null && PluginManager.loaded[file.absolutePath] == null) PluginManager.loadPlugin(file, data)
        PluginManager.bumpVersion()
    }

    /** The panel's repositories ([repos]: url, all, names) → installed extensions. */
    suspend fun sync(repos: JSONArray) {
        data class Want(val url: String, val all: Boolean, val names: Set<String>)
        val wants = (0 until repos.length()).mapNotNull { repos.optJSONObject(it) }.mapNotNull { o ->
            val url = o.optString("url").trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val names = o.optJSONArray("names")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }.toSet() }.orEmpty()
            Want(url, o.optBoolean("all", names.isEmpty()), names)
        }
        val before = prefs.getStringSet("repos", emptySet()).orEmpty()
        val now = mutableSetOf<String>()
        val wanted = mutableSetOf<String>()
        var complete = true
        for (w in wants) {
            val data = runCatching { RepositoryManager.addRepository(w.url) }.getOrNull()
            if (data == null) { complete = false; continue }
            now += data.url
            val plugins = RepositoryManager.getRepoPlugins(data)
            if (plugins == null) { complete = false; continue }
            val have = PluginManager.installed().associateBy { it.internalName }
            for (p in plugins) {
                val name = p.plugin.internalName
                if (!w.all && name !in w.names) continue
                if (w.all && p.plugin.status == 0) continue   // marked broken by its repository
                wanted += name
                val local = have[name]
                if (local == null || PluginManager.localFile(local) == null) {
                    if (PluginManager.install(p).isSuccess && isOff(name))
                        PluginManager.installed().firstOrNull { it.internalName == name }?.let { d ->
                            PluginManager.localFile(d)?.let { PluginManager.unloadPlugin(it.absolutePath) }
                        }
                }
            }
        }
        // Repositories the panel no longer lists (only ones it added).
        (before - now).forEach { url -> runCatching { RepositoryManager.removeRepository(url) } }
        prefs.edit().putStringSet("repos", now).apply()
        // Extensions not from the panel go, unless a repository couldn't be read just now (offline: keep them).
        if (complete) PluginManager.installed().filter { it.internalName !in wanted }.forEach { runCatching { PluginManager.uninstall(it.internalName) } }
        PluginManager.bumpVersion()
    }
}
