/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.patches.tiktok.privacy

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.decode
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceFile
import app.morphe.patches.shared.compat.AppCompatibilities
import app.morphe.patches.tiktok.misc.branding.appResource
import app.morphe.patches.tiktok.misc.branding.decodedXmlFiles
import app.morphe.patches.tiktok.misc.branding.elements
import app.morphe.patches.tiktok.misc.branding.readXml
import app.morphe.patches.tiktok.misc.extension.sharedExtensionPatch
import app.morphe.patches.tiktok.misc.settings.DEFAULT_SETTINGS_ASSET
import app.morphe.patches.tiktok.misc.settings.mergeDefaultSettings
import app.morphe.patches.tiktok.misc.settings.registerForBuildDetails
import app.morphe.patches.tiktok.misc.settings.settingsPatch
import app.morphe.util.releaseResourceTable
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import java.io.File
import org.w3c.dom.Document
import org.w3c.dom.Element

/**
 * The switches LuxTik starts with on: nothing about the phone or its owner for ads or statistics,
 * and no ads or paid promotion on the screen. Each is an ordinary switch in the settings, so
 * whoever wants one back turns it off there, and a value somebody already saved stays theirs.
 *
 * Left off on purpose: the ones that take a working part of TikTok along. Without Watch history a
 * view stops counting, without the web pages' bridge the login puzzle can't be solved, and a new
 * device identity signs the phone in as one TikTok has never met.
 */
internal val ON_FROM_THE_START = listOf(
    // What the app tells about you.
    "disable_analytics", "stop_ai_profiling", "block_contact_list", "block_installed_apps", "block_location",
    "block_clipboard_reads", "block_advertising_id", "block_motion_sensors", "stop_benchmark_runs",
    // Ads and paid promotion.
    "skip_splash_ad", "hide_comment_eggs", "hide_paid_partnership", "hide_promotional_music", "hide_shop",
    "hide_search_shop", "hide_promote_offers", "hide_event_badge", "live_feed_filter", "live_hide_sponsored",
    "live_hide_shopping",
)

/** Permissions that only serve ads: the advertising ID, Android's ad measurement, and who brought the install. */
internal val AD_PERMISSIONS = setOf(
    "com.google.android.gms.permission.AD_ID",
    "android.permission.ACCESS_ADSERVICES_AD_ID",
    "android.permission.ACCESS_ADSERVICES_ATTRIBUTION",
    "android.permission.ACCESS_ADSERVICES_TOPICS",
    "android.permission.ACCESS_ADSERVICES_CUSTOM_AUDIENCE",
    "com.google.android.finsky.permission.BIND_GET_INSTALL_REFERRER_SERVICE",
    "com.orange.update.permission.READ_ATTRIBUTION",
    "com.samsung.android.mapsagent.permission.READ_APP_INFO",
    "com.tiktok.preload.permission.IDENTIFY",
    "com.huawei.appmarket.service.commondata.permission.GET_COMMON_DATA",
)

/** Parts of other companies' trackers. TikTok's own code starts none of them by name. */
internal val TRACKER_PARTS = listOf("com.appsflyer.", "com.google.android.gms.measurement.")

/** Switches these companies' libraries read from the manifest. The first turns Firebase's statistics off for good. */
internal val TRACKER_SWITCHES = mapOf(
    "firebase_analytics_collection_deactivated" to "true",
    "firebase_analytics_collection_enabled" to "false",
    "google_analytics_adid_collection_enabled" to "false",
    "google_analytics_ssaid_collection_enabled" to "false",
    "com.facebook.sdk.AutoLogAppEventsEnabled" to "false",
    "com.facebook.sdk.AdvertiserIDCollectionEnabled" to "false",
)

/**
 * TikTok's own hosts that take nothing but reports: how the app performs (mon), what is tapped as
 * it happens (rtlog), what its web pages note down (mcs), and surveys. Its log hosts aren't here,
 * because a phone registers with TikTok there too and couldn't log in without them.
 */
internal val TIKTOK_REPORT_HOSTS = listOf(
    "mon.tiktokv.com", "mon-boot.tiktokv.com", "mon-i18n.tiktokv.com", "mon-sg.tiktokv.com", "mon-va.tiktokv.com",
    "mon15-normal-useast1a.tiktokv.com", "mon16-normal-useast5.tiktokv.us", "mon.byteoversea.com",
    "mon-va.byteoversea.com", "mon.isnssdk.com", "mon.zijieapi.com",
    "rtlog.tiktokv.com", "rtlog-boot.tiktokv.com", "rtlog-va.tiktokv.com", "rtlog16-normal-useast1a.tiktokv.com",
    "mcs-sg.tiktokv.com", "mcs-va.tiktokv.com", "survey.isnssdk.com", "survey.tiktok.com",
)

/**
 * Companies that only measure and advertise, and ByteDance's own performance monitor. The app
 * can't open a secure connection to any of them: Android's network rules trust nobody there, which
 * every library in the app goes by, TikTok's own network code included.
 */
internal val TRACKER_DOMAINS = listOf(
    "appsflyer.com", "appsflyersdk.com", "adjust.com", "app-measurement.com", "google-analytics.com",
    "googletagmanager.com", "doubleclick.net", "googlesyndication.com", "googleadservices.com",
    "graph.facebook.com", "connect.facebook.net", "an.facebook.com", "adobedtm.com", "evyy.net",
    "adsintegrity.us", "bytedapm.com",
) + TIKTOK_REPORT_HOSTS

/** Takes the trackers' permissions, parts and switches out of the manifest. Answers how many places changed. */
internal fun removeTrackers(manifest: Element): Int {
    var changed = 0
    fun remove(element: Element) {
        element.parentNode.removeChild(element)
        changed++
    }
    listOf("uses-permission", "uses-permission-sdk-23").flatMap { manifest.getElementsByTagName(it).elements() }
        .filter { it.getAttribute("android:name") in AD_PERMISSIONS }.forEach(::remove)
    val application = manifest.getElementsByTagName("application").elements().firstOrNull()
        ?: throw PatchException("No ads or tracking: TikTok's manifest has no application element.")
    listOf("receiver", "service", "provider", "activity").flatMap { application.getElementsByTagName(it).elements() }
        .filter { part -> TRACKER_PARTS.any { part.getAttribute("android:name").startsWith(it) } }.forEach(::remove)
    application.getElementsByTagName("property").elements()
        .filter { it.getAttribute("android:name") == "android.adservices.AD_SERVICES_CONFIG" }.forEach(::remove)
    TRACKER_SWITCHES.forEach { (name, value) ->
        val switch = application.childNodes.elements()
            .firstOrNull { it.tagName == "meta-data" && it.getAttribute("android:name") == name }
            ?: application.ownerDocument.createElement("meta-data").also {
                it.setAttribute("android:name", name)
                application.appendChild(it)
            }
        if (switch.getAttribute("android:value") != value) changed++
        switch.setAttribute("android:value", value)
    }
    return changed
}

/**
 * One rule for [TRACKER_DOMAINS] that trusts no certificate, so no connection to them opens. A pin
 * wouldn't do: TikTok's base rule lets the system's certificates override pins. Android refuses a
 * file that names a domain twice, so TikTok's own mention of one goes first.
 */
internal fun trustNoTrackers(config: Document) {
    val root = config.documentElement
    if (root?.tagName != "network-security-config") {
        throw PatchException("No ads or tracking: TikTok's network rules aren't what they were. Nothing was changed.")
    }
    root.getElementsByTagName("domain").elements()
        .filter { it.textContent.trim().lowercase() in TRACKER_DOMAINS }
        .forEach { domain ->
            val rule = domain.parentNode as Element
            rule.removeChild(domain)
            if (rule.childNodes.elements().none { it.tagName == "domain" }) rule.parentNode.removeChild(rule)
        }
    root.appendChild(config.createElement("domain-config").apply {
        setAttribute("cleartextTrafficPermitted", "false")
        TRACKER_DOMAINS.forEach { name ->
            appendChild(config.createElement("domain").apply {
                setAttribute("includeSubdomains", "true")
                textContent = name
            })
        }
        appendChild(config.createElement("trust-anchors"))
    })
}

/** Adds [ON_FROM_THE_START] to the starting values, below any the person building the app chose. */
internal fun startPrivate(asset: File) {
    val chosen = if (asset.isFile) JsonParser.parseString(asset.readText()).asJsonObject else JsonObject()
    val added = JsonObject()
    ON_FROM_THE_START.filterNot(chosen::has).forEach { added.add(it, JsonPrimitive(true)) }
    mergeDefaultSettings(asset, added, "No ads or tracking")
}

private val trackerPartsPatch = patch {
    finalize {
        val reference = networkSecurityConfigReference(readXml(resourceFile("AndroidManifest.xml")))
        appResource(reference)?.let { (type, name) -> decode("res/$type*/$name.xml") }
        val rules = decodedXmlFiles(resourceFile("res"), reference)
        if (rules.isEmpty()) throw PatchException("No ads or tracking: TikTok's network rules $reference aren't in the app.")
        rules.forEach { file ->
            document(file.relativeTo(resourceFile(".")).invariantSeparatorsPath).use(::trustNoTrackers)
        }
        document("AndroidManifest.xml").use { removeTrackers(it.documentElement) }
        startPrivate(resourceFile(DEFAULT_SETTINGS_ASSET))
        releaseResourceTable()
    }
}

@Suppress("unused")
val noTrackersPatch = bytecodePatch(
    name = "No ads or tracking",
    description = "Takes AppsFlyer, Google's and Facebook's statistics and the ad permissions out of TikTok and " +
        "blocks their servers. Turns on LuxTik's switches against ads, usage reports and reading your contacts, " +
        "location, clipboard and installed apps from the start. TikTok can see some of them.",
    default = true,
) {
    category("Privacy")
    dependsOn(sharedExtensionPatch, settingsPatch, trackerPartsPatch)
    compatibleWith(*AppCompatibilities.tiktok())

    execute {
        registerForBuildDetails("enableNoTrackers")
    }
}
