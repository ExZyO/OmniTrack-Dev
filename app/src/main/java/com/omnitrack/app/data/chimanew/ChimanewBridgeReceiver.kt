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
        val app = context.applicationContext as? OmniTrackApplication ?: return
        val title = intent.getStringExtra("title")?.trim().orEmpty()
        if (title.isBlank()) return
        val chimanewMangaId = intent.getLongExtra("chimanew_manga_id", 0L)
        val chapterNumber = intent.getDoubleExtra("chapter_number", 0.0)
        val categories = intent.getStringArrayExtra("categories")?.toList().orEmpty()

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
    }
}
