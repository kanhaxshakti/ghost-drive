package com.ghostsensei.drive.data

/**
 * v2.9.49 (Shakti: "ghost drive ka naam aur image change kar sakein, andar Ghost Drive hi rahe"): the outward
 * launcher identity. Two mechanisms, both reversible, neither touching the package, login or internal name:
 *
 * 1) PRESET identity: manifest-declared activity-aliases on MainActivity, all disabled by default. Enabling one
 *    (and disabling the rest + the default entry) swaps the REAL app-drawer + home name/icon to the preset.
 *    Choosing null restores the original "Ghost Drive" entry.
 * 2) CUSTOM pinned shortcut: any typed name + any gallery photo as a SEPARATE home-screen shortcut; the drawer
 *    entry stays "Ghost Drive" (Android cannot rename the drawer entry arbitrarily).
 */
object LauncherIdentity {

    /** One manifest-declared alias (its label/icon are bundled resources; nothing here is user-editable). */
    data class Preset(val aliasClass: String, val label: String)

    /** The presets shipped in the APK. The app entry itself is the default identity (not listed here). */
    val presets: List<Preset> = listOf(
        Preset(".alias.NotesAlias", "Notes"),
        Preset(".alias.CalculatorAlias", "Calculator"),
        Preset(".alias.FilesAlias", "Files"),
    )

    /** The launcher component of the app entry itself. */
    fun defaultComponent(packageName: String): String = "$packageName.MainActivity"

    /** The full class name of a preset alias component. */
    fun aliasComponent(packageName: String, p: Preset): String = packageName + p.aliasClass

    /**
     * The enable/disable plan for a chosen identity: exactly ONE launcher component ends enabled - the chosen
     * preset, or the app entry itself when [chosen] is null (restore original). Every other component is
     * disabled, so the drawer never shows two entries for the app.
     */
    fun enabledPlan(packageName: String, chosen: Preset?): Map<String, Boolean> {
        val plan = LinkedHashMap<String, Boolean>()
        plan[defaultComponent(packageName)] = chosen == null
        for (p in presets) plan[aliasComponent(packageName, p)] = p == chosen
        return plan
    }

    /** True when a readback of each component's enabled state matches the plan for [chosen]. */
    fun planApplied(packageName: String, chosen: Preset?, isEnabled: (String) -> Boolean): Boolean =
        enabledPlan(packageName, chosen).all { (component, want) -> isEnabled(component) == want }

    // ---------- custom pinned shortcut ----------

    /** Fixed shortcut id: re-pinning REPLACES the previous custom shortcut instead of stacking duplicates. */
    const val CUSTOM_SHORTCUT_ID = "ghost_custom_home"

    /** Shortcut label: trimmed; blank falls back to the app name; capped so launchers show it whole. */
    fun shortcutLabel(raw: String, fallback: String, maxLen: Int = 24): String {
        val t = raw.trim()
        val base = if (t.isEmpty()) fallback else t
        return if (base.length <= maxLen) base else base.substring(0, maxLen)
    }

    /** Center square-crop box for a w x h image: [left, top, side]. */
    fun squareCrop(w: Int, h: Int): IntArray {
        val side = minOf(w, h)
        return intArrayOf((w - side) / 2, (h - side) / 2, side)
    }
}
