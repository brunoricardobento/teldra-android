package com.drdisagree.teledrive.core.music

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.KeyEvent
import android.widget.RemoteViews
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaButtonReceiver
import com.drdisagree.teledrive.R
import com.drdisagree.teledrive.presentation.MainActivity

/**
 * Widget do ecrã principal: capa, música, artista e Anterior / Pausa / Seguinte,
 * com o aspeto do leitor do Teldra. Os botões mandam teclas de multimédia ao
 * serviço do leitor (que arranca e retoma a última sessão se estiver parado).
 */
@UnstableApi
class TeldraMusicWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = build(context, last)
        ids.forEach { manager.updateAppWidget(it, views) }
    }

    data class NowPlaying(
        val title: String? = null,
        val artist: String? = null,
        val playing: Boolean = false,
        val cover: Bitmap? = null,
    )

    companion object {
        @Volatile private var last = NowPlaying()

        /** Chamado pelo serviço do leitor sempre que a música ou o estado mudam. */
        fun update(context: Context, now: NowPlaying) {
            if (now == last) return
            last = now
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = runCatching { manager.getAppWidgetIds(ComponentName(context, TeldraMusicWidget::class.java)) }.getOrNull()
            if (ids == null || ids.isEmpty()) return
            val views = build(context, now)
            ids.forEach { manager.updateAppWidget(it, views) }
        }

        private fun build(context: Context, now: NowPlaying): RemoteViews =
            RemoteViews(context.packageName, R.layout.teldra_music_widget).apply {
                setTextViewText(R.id.widget_title, now.title ?: context.getString(R.string.app_name))
                setTextViewText(R.id.widget_artist, now.artist.orEmpty())
                if (now.cover != null) setImageViewBitmap(R.id.widget_cover, now.cover)
                else setImageViewResource(R.id.widget_cover, R.drawable.teldra_widget_disc)
                setImageViewResource(R.id.widget_play, if (now.playing) R.drawable.teldra_widget_pause else R.drawable.teldra_widget_play)
                setContentDescription(
                    R.id.widget_play,
                    context.getString(if (now.playing) R.string.music_pause else R.string.music_play)
                )
                setOnClickPendingIntent(R.id.widget_prev, key(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS))
                setOnClickPendingIntent(R.id.widget_play, key(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
                setOnClickPendingIntent(R.id.widget_next, key(context, KeyEvent.KEYCODE_MEDIA_NEXT))
                val open = PendingIntent.getActivity(
                    context, 40,
                    Intent(context, MainActivity::class.java)
                        .setAction(MusicPlaybackService.ACTION_OPEN_NOW_PLAYING)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                setOnClickPendingIntent(R.id.widget_root, open)
            }

        private fun key(context: Context, code: Int): PendingIntent {
            val intent = Intent(Intent.ACTION_MEDIA_BUTTON)
                .setComponent(ComponentName(context, MediaButtonReceiver::class.java))
                .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, code))
            return PendingIntent.getBroadcast(
                context, 41 + code, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }
    }
}
