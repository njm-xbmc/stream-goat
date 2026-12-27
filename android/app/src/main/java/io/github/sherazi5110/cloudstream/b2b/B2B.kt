package io.github.sherazi5110.cloudstream.b2b

import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lagradost.cloudstream3.app
import io.github.sherazi5110.cloudstream.App
import io.github.sherazi5110.cloudstream.LiveTv
import io.github.sherazi5110.cloudstream.StremioAddons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * B2B GOAT TV: the provider's panel (schumway.co.uk/b2b_goat). The viewer signs in with their line; the panel gives
 * the app its Live TV sources (Xtream login or M3U lines, extra playlists, guides) and its Stremio add-ons. These are
 * the only sources: they are stored on the device but never shown, and can't be changed or added to there.
 *
 * The panel's address and key come from assets/b2b/panel.json, put in when the APK is signed (never in the source).
 */
object B2B {
    private data class Config(val url: String, val key: String)

    private val config: Config? by lazy {
        runCatching {
            val o = JSONObject(App.context.assets.open("b2b/panel.json").bufferedReader().use { it.readText() })
            Config(o.getString("url").trim().trimEnd('/'), o.getString("key").trim()).takeIf { it.url.startsWith("http") && it.key.isNotEmpty() }
        }.getOrNull()
    }

    private val prefs get() = App.context.getSharedPreferences("b2b_panel", 0)

    /** This build is tied to a panel: sources come only from it. */
    val enabled: Boolean get() = config != null

    /** Sources are locked (always, in a panel build). */
    val locked: Boolean get() = enabled

    /** Signed in to the panel (the sign-in screen shows until then). */
    var signedIn by mutableStateOf(false)
        private set

    /** Shown instead of the app when the subscription has ended or the device was blocked. */
    data class Stop(val title: String, val message: String, val support: String? = null)
    var stopped by mutableStateOf<Stop?>(null)
        private set

    /** The line's end date (seconds), 0 when unknown or unlimited. */
    var expiresAt by mutableStateOf(0L)
        private set

    val user: String? get() = prefs.getString("user", null)

    fun init() {
        if (!enabled) return
        signedIn = prefs.getString("user", null) != null && prefs.getString("pass", null) != null
        expiresAt = prefs.getLong("exp", 0L)
        if (signedIn) App.scope.launch(Dispatchers.IO) { runCatching { check() } }
    }

    private fun deviceId(): String = prefs.getString("device", null) ?: java.util.UUID.randomUUID().toString().replace("-", "").also {
        prefs.edit().putString("device", it).apply()
    }

    private val version: String get() = runCatching { App.context.packageManager.getPackageInfo(App.context.packageName, 0).versionName }.getOrNull().orEmpty()

    private suspend fun post(path: String, fields: Map<String, String>): JSONObject = withContext(Dispatchers.IO) {
        val c = config ?: error("No panel")
        val body = FormBody.Builder().apply { fields.forEach { (k, v) -> add(k, v) } }.build()
        val req = Request.Builder().url("${c.url}/api/$path").post(body).header("X-Forge-Key", c.key)
            .header("User-Agent", "B2BGoatTV/$version").build()
        app.baseClient.newCall(req).execute().use { r ->
            val text = r.body.string()
            runCatching { JSONObject(text) }.getOrElse { throw java.io.IOException("The service answered HTTP ${r.code}") }
        }
    }

    private fun fields(user: String, pass: String) = mapOf(
        "user" to user, "pass" to pass, "device" to deviceId(),
        "model" to "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(80), "version" to version,
    )

    /** Signs in; null when it worked, else the message to show. */
    suspend fun login(user: String, pass: String): String? {
        val j = runCatching { post("login.php", fields(user.trim(), pass)) }.getOrElse { return "Couldn't reach the service. Check your internet and try again." }
        if (!j.optBoolean("ok")) return j.optString("message").ifBlank { "Sign-in failed. Try again." }
        prefs.edit().putString("user", user.trim()).putString("pass", pass).apply()
        // In straight away: channels, add-ons and extensions arrive in the background (installing every extension
        // first made signing in take minutes).
        stopped = null
        signedIn = true
        App.scope.launch(Dispatchers.IO) { runCatching { apply(j) } }
        return null
    }

    /** At start and when coming back: the panel's current sources, or whether the line has ended. */
    suspend fun check() {
        val u = prefs.getString("user", null) ?: return
        val p = prefs.getString("pass", null) ?: return
        val j = runCatching { post("check.php", fields(u, p)) }.getOrNull() ?: return   // offline: keep what's stored
        when (j.optString("status")) {
            "ok" -> { stopped = null; if (j.has("server")) runCatching { apply(j) } }
            "expired" -> stopped = Stop(j.optString("title").ifBlank { "Subscription expired" },
                j.optString("message").ifBlank { "Your subscription has ended. Contact your provider to renew." }, j.optString("support").ifBlank { null })
            "blocked" -> stopped = Stop("Device blocked", j.optString("message").ifBlank { "This device has been blocked. Contact your provider." })
            "signed_out" -> withContext(Dispatchers.Main) { signOut(j.optString("message").ifBlank { null }) }
        }
    }

    /** The message the sign-in screen shows after the panel signed this device out. */
    var signedOutMessage by mutableStateOf<String?>(null)

    fun signOut(message: String? = null) {
        prefs.edit().remove("user").remove("pass").remove("exp").apply()
        LiveTv.setPanelSources(emptyList())
        App.scope.launch(Dispatchers.IO) { runCatching { StremioAddons.syncPanel(emptyList()) } }
        signedOutMessage = message
        stopped = null
        signedIn = false
    }

    /** What the panel gives: Live TV sources and add-ons replace whatever the device had. */
    private suspend fun apply(j: JSONObject) {
        val u = prefs.getString("user", null).orEmpty()
        val p = prefs.getString("pass", null).orEmpty()
        j.optJSONObject("account")?.optLong("exp")?.let { expiresAt = it; prefs.edit().putLong("exp", it).apply() }
        // Live TV
        val name = j.optString("name").ifBlank { "My TV" }
        val server = j.optString("server").trim()
        val guide = j.optString("epg").trim().ifBlank { null }
        val list = mutableListOf<LiveTv.Source>()
        if (server.isNotEmpty()) list += when (j.optString("type")) {
            "m3u" -> LiveTv.Source("b2b-main", LiveTv.Kind.M3U, name, server, guide)
            else -> LiveTv.Source("b2b-main", LiveTv.Kind.XTREAM, name, server, guide, u, p)
        }
        j.optJSONArray("extras")?.objects()?.forEach { e ->
            val url = e.optString("url").trim()
            if (url.isNotEmpty()) list += LiveTv.Source("b2b-x" + e.optString("id"), LiveTv.Kind.M3U, e.optString("name").ifBlank { "More channels" }, url,
                e.optString("epg").trim().ifBlank { null })
        }
        if (server.isNotEmpty() || list.isNotEmpty()) LiveTv.setPanelSources(list)
        // The panel's defaults: Home's extension and the audio language. Set when the panel changes them, so a viewer
        // can still pick another afterwards.
        j.optJSONObject("defaults")?.let { d -> applyDefaults(d) }
        // CloudStream extensions from the panel's Extensions page (each can be switched off on the device).
        j.optJSONArray("extensions")?.let { runCatching { PanelExtensions.sync(it) } }
        // Stremio add-ons: B2B Vod first, then the panel's add-ons (when each device asks them itself).
        // Live TV add-ons (Stremio add-ons with TV catalogs: their channels go to Live TV) come after them.
        val v = j.optJSONObject("vod")
        val live = j.optJSONArray("live_addons")
        if (v != null || live != null) {
            val urls = buildList {
                if (v != null && v.optBoolean("on")) v.optString("url").takeIf { it.startsWith("http") }?.let { add(it) }
                v?.optJSONArray("addons")?.objects()?.forEach { a -> a.optString("url").takeIf { it.startsWith("http") }?.let { add(it) } }
                if (live != null) (0 until live.length()).map { live.optString(it) }.filter { it.startsWith("http") }.forEach { add(it) }
            }
            runCatching { StremioAddons.syncPanel(urls) }
        }
    }

    private fun applyDefaults(d: JSONObject) {
        val home = d.optString("home").trim()
        if (home.isNotEmpty() && home != prefs.getString("def_home", null)) {
            prefs.edit().putString("def_home", home).apply()
            io.github.sherazi5110.cloudstream.Settings.lastHomeProvider = home
            io.github.sherazi5110.cloudstream.Settings.homePluginFile = null
            pendingHome = home
            homeSwitch()
        }
        if (d.has("audio")) {
            val audio = d.optString("audio").trim()
            if (!prefs.contains("def_audio") || audio != prefs.getString("def_audio", null)) {
                io.github.sherazi5110.cloudstream.Settings.audioLanguage = audio
                prefs.edit().putString("def_audio", audio).apply()
            }
        }
    }

    /** The panel's Home extension, until it has loaded and Home has switched to it. */
    @Volatile private var pendingHome: String? = null

    /** Switches Home to the panel's extension once it's loaded (called again as extensions load). */
    fun homeSwitch() {
        val name = pendingHome ?: return
        val api = io.github.sherazi5110.cloudstream.Engine.providers().firstOrNull { it.hasMainPage && it.name.equals(name, true) } ?: return
        App.scope.launch(Dispatchers.Main) { io.github.sherazi5110.cloudstream.ui.homeState.choose(api) }
        pendingHome = null
    }

    /** Problem reports go to the panel (VESPER-style app logs), never to GitHub. */
    suspend fun sendLog(text: String): Boolean = withContext(Dispatchers.IO) {
        val c = config ?: return@withContext false
        val code = "LOG-" + (1..6).map { "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".random() }.joinToString("")
        runCatching {
            val req = Request.Builder().url("${c.url}/api/applog.php").header("X-Forge-Key", c.key).header("X-Log-Code", code)
                .header("X-Log-User", user.orEmpty()).post(scrub(text).toRequestBody()).build()
            app.baseClient.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false).also { if (it) lastLogCode = code }
    }

    var lastLogCode: String? = null
        private set

    /** Takes the provider's addresses and the line's login out of anything shown or sent. */
    fun scrub(text: String): String {
        var t = text
        val secrets = listOfNotNull(prefs.getString("user", null), prefs.getString("pass", null)).filter { it.length >= 3 }
        LiveTv.saved().filter { it.id.startsWith("b2b") }.forEach { s ->
            runCatching { java.net.URI(s.url).host }.getOrNull()?.let { h -> t = t.replace(h, "[server]") }
        }
        // The panel's add-ons' links can carry personal codes: their paths go too.
        if (locked) StremioAddons.all().forEach { a -> a.base.takeIf { it.length > 12 }?.let { t = t.replace(it, "[add-on]") } }
        secrets.forEach { t = t.replace(it, "***") }
        return t
    }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

    /** The panel's update list (the same format as GitHub's), for the in-app updater. */
    val releasesUrl: String? get() = config?.let { "${it.url}/api/releases.php" }
}
