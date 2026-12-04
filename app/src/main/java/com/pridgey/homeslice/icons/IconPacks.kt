package com.pridgey.homeslice.icons

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.util.Xml
import androidx.core.content.res.ResourcesCompat
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.log.EventLog.Tag
import org.xmlpull.v1.XmlPullParser

data class IconPackInfo(val packageName: String, val label: String)

/**
 * Icon packs in the ADW standard: the format Nova, Lawnchair and most other launchers read.
 * A pack maps app components to its own drawables in an appfilter.xml (as an xml resource
 * or an asset). Apps the pack doesn't cover fall back to the normal shaped icon.
 */
class IconPacks(private val context: Context) {

    private class LoadedPack(
        val packageName: String,
        val resources: Resources,
        val byComponent: Map<String, String>,
        val byPackage: Map<String, String>,
    )

    @Volatile
    private var loaded: LoadedPack? = null

    /** Installed apps that declare themselves as icon packs. */
    fun installed(): List<IconPackInfo> {
        val pm = context.packageManager
        val seen = LinkedHashMap<String, IconPackInfo>()
        for (action in PACK_ACTIONS) {
            val matches = runCatching { pm.queryIntentActivities(Intent(action), PackageManager.MATCH_ALL) }
                .getOrDefault(emptyList())
            for (info in matches) {
                val pkg = info.activityInfo.packageName
                if (pkg !in seen) seen[pkg] = IconPackInfo(pkg, info.loadLabel(pm).toString())
            }
        }
        return seen.values.sortedBy { it.label.lowercase() }
    }

    /** Loads (or clears, for "") the active pack. Call off the main thread. */
    fun select(packageName: String) {
        if (packageName.isEmpty()) {
            loaded = null
            return
        }
        if (loaded?.packageName == packageName) return
        val started = System.currentTimeMillis()
        loaded = runCatching { parse(packageName) }
            .onFailure { EventLog.log(Tag.ERR, "icon pack $packageName failed to load: $it") }
            .getOrNull()
        loaded?.let {
            EventLog.log(
                Tag.APPS,
                "icon pack $packageName: ${it.byComponent.size} mappings in ${System.currentTimeMillis() - started} ms",
            )
        }
    }

    /** The pack's drawable for this activity, or null if the pack doesn't have one. */
    fun drawableFor(component: ComponentName, density: Int): Drawable? {
        val pack = loaded ?: return null
        val name = pack.byComponent[component.flattenToString()] ?: pack.byPackage[component.packageName] ?: return null
        val id = pack.resources.getIdentifier(name, "drawable", pack.packageName)
        if (id == 0) return null
        return runCatching { ResourcesCompat.getDrawableForDensity(pack.resources, id, density, null) }.getOrNull()
    }

    private fun parse(packageName: String): LoadedPack {
        val res = context.packageManager.getResourcesForApplication(packageName)
        val xmlId = res.getIdentifier("appfilter", "xml", packageName)
        val parser: XmlPullParser = if (xmlId != 0) {
            res.getXml(xmlId)
        } else {
            Xml.newPullParser().apply { setInput(res.assets.open("appfilter.xml"), "UTF-8") }
        }
        val byComponent = HashMap<String, String>()
        val byPackage = HashMap<String, String>()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "item") {
                val component = parser.getAttributeValue(null, "component")
                val drawable = parser.getAttributeValue(null, "drawable")
                val flat = component?.let(::normalize)
                if (flat != null && !drawable.isNullOrBlank()) {
                    byComponent.putIfAbsent(flat, drawable)
                    byPackage.putIfAbsent(flat.substringBefore('/'), drawable)
                }
            }
            event = parser.next()
        }
        return LoadedPack(packageName, res, byComponent, byPackage)
    }

    /** "ComponentInfo{com.app/.Main}" -> "com.app/com.app.Main". */
    private fun normalize(raw: String): String? {
        val inner = raw.substringAfter("ComponentInfo{", "").substringBefore("}")
        if (!inner.contains('/')) return null
        val pkg = inner.substringBefore('/')
        val cls = inner.substringAfter('/')
        return "$pkg/${if (cls.startsWith(".")) pkg + cls else cls}"
    }

    companion object {
        val PACK_ACTIONS = listOf(
            "org.adw.launcher.THEMES",
            "com.novalauncher.THEME",
            "com.teslacoilsw.launcher.THEME",
            "com.gau.go.launcherex.theme",
            "com.anddoes.launcher.THEME",
        )
    }
}
