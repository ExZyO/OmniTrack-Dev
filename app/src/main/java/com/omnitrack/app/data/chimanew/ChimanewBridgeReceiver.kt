package com.omnitrack.app.data.chimanew

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.omnitrack.app.OmniTrackApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Receives real-time chapter & manga-category progress updates pushed by Chimanew.
 */
class ChimanewBridgeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_PROGRESS_UPDATE) return
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val sender = sentFromPackage
            if (sender != null && sender !in ALLOWED_SENDER_PACKAGES) return
        }
        val app = context.applicationContext as? OmniTrackApplication ?: return
        // Require a real Chimanew package installed on the device before accepting live updates.
        if (com.omnitrack.app.data.launcher.ExternalAppLauncher.findInstalledChimanewPackage(context) == null) return
        val title = intent.getStringExtra("title")?.trim().orEmpty()
        if (title.isBlank() || title.length > 500) return
        val chimanewMangaId = intent.getLongExtra("chimanew_manga_id", 0L)
        if (chimanewMangaId < 0L) return
        val chapterNumber = intent.getDoubleExtra("chapter_number", 0.0)
        if (!chapterNumber.isFinite() || chapterNumber < 0.0 || chapterNumber > 100_000.0) return
        val categories = intent.getStringArrayExtra("categories")
            ?.take(50)
            ?.mapNotNull { it?.trim()?.takeIf { c -> c.isNotEmpty() && c.length <= 120 } }
            .orEmpty()

        val trackers = HashMap<Long, String>()
        intent.getLongExtra("mal_id", 0L).takeIf { it > 0L }?.let { trackers[1L] = it.toString() }
        intent.getLongExtra("anilist_id", 0L).takeIf { it > 0L }?.let { trackers[2L] = it.toString() }
        intent.getLongExtra("kitsu_id", 0L).takeIf { it > 0L }?.let { trackers[3L] = it.toString() }
        intent.getLongExtra("bangumi_id", 0L).takeIf { it > 0L }?.let { trackers[5L] = it.toString() }
        intent.getStringExtra("mangaupdates_id")?.takeIf { it.isNotBlank() }?.let { trackers[7L] = it }
        intent.getStringExtra("comick_id")?.takeIf { it.isNotBlank() }?.let { trackers[12L] = it }
        intent.getLongExtra("simkl_id", 0L).takeIf { it > 0L }?.let { trackers[101L] = it.toString() }

        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                ChimanewBridgeManager.applyLiveBroadcastUpdate(
                    context = context.applicationContext,
                    title = title,
                    chimanewMangaId = chimanewMangaId,
                    chapterNumber = chapterNumber,
                    trackerIds = trackers,
                    categories = categories,
                    repository = app.repository,
                    preferenceManager = app.preferenceManager
                )
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_PROGRESS_UPDATE = "com.omnitrack.app.ACTION_CHIMANEW_PROGRESS_UPDATE"
        internal val ALLOWED_SENDER_PACKAGES = setOf(
            "app.chimanew",
            "app.chimanew.dev",
            "app.chimanew.beta",
            "app.chimanew.foss",
            "app.chimanew.rt"
        )
    }
}
