package local.drift.vault.browser

data class CuratedExtension(
    val id: String,
    val name: String,
    val description: String,
    val xpiUrl: String,
    val storeUrl: String
)

/**
 * Curated popular Firefox/GeckoView WebExtensions served directly from Mozilla Add-ons (AMO).
 */
object ExtensionCatalog {
    const val AMO_STORE_URL = "https://addons.mozilla.org/en-US/android/extensions/"

    val featured = listOf(
        CuratedExtension(
            id = "uBlock0@raymondhill.net",
            name = "uBlock Origin",
            description = "Fast, efficient content & ad blocker with full filter support.",
            xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi",
            storeUrl = "https://addons.mozilla.org/en-US/android/addon/ublock-origin/"
        ),
        CuratedExtension(
            id = "addon@darkreader.org",
            name = "Dark Reader",
            description = "Smart AMOLED dark mode for every website.",
            xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/darkreader/latest.xpi",
            storeUrl = "https://addons.mozilla.org/en-US/android/addon/darkreader/"
        ),
        CuratedExtension(
            id = "jid1-MnnxcxisBPnSXQ@jetpack",
            name = "Privacy Badger",
            description = "Automatically learns to block invisible trackers.",
            xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/privacy-badger17/latest.xpi",
            storeUrl = "https://addons.mozilla.org/en-US/android/addon/privacy-badger17/"
        ),
        CuratedExtension(
            id = "{aecec67f-0d10-4fa7-b7c7-609a2db280cf}",
            name = "Violentmonkey",
            description = "Run Greasy Fork userscripts on any website.",
            xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/violentmonkey/latest.xpi",
            storeUrl = "https://addons.mozilla.org/en-US/android/addon/violentmonkey/"
        ),
        CuratedExtension(
            id = "jid1-BoFifL9Vbdl2zQ@jetpack",
            name = "Decentraleyes",
            description = "Protects against tracking via centralized CDNs.",
            xpiUrl = "https://addons.mozilla.org/firefox/downloads/latest/decentraleyes/latest.xpi",
            storeUrl = "https://addons.mozilla.org/en-US/android/addon/decentraleyes/"
        )
    )
}
