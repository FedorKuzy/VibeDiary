package ru.mesh.expressive.service

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import ru.mesh.expressive.MainActivity
import ru.mesh.expressive.R
import ru.mesh.expressive.data.repository.MoskvenokRepository
import ru.mesh.expressive.util.MoskvenokQrScheduleStore

/**
 * Quick Settings Tile («QR Москвёнок») for 1-tap access to a fresh
 * 100%-brightness QR pass directly from the Quick Settings shade or lock screen.
 */
class MoskvenokQrTileService : TileService() {

    override fun onTileAdded() {
        super.onTileAdded()
        refreshTile()
    }

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            action = MoskvenokQrScheduleStore.ACTION_OPEN_MOSKVENOK_QR
            putExtra(EXTRA_FROM_QR_TILE, true)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            REQUEST_CODE_OPEN_MOSKVENOK_QR,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val cached = runCatching { MoskvenokRepository.hydrateFlowFromDisk(applicationContext) }.getOrNull()
        val dynamicSubtitle = if (cached != null && !cached.barcodePayload.isNullOrBlank() && cached.fetchedAtMs > 0L) {
            "QR от ${MoskvenokQrScheduleStore.formatEpochHm(cached.fetchedAtMs)} · 100%"
        } else {
            TILE_SUBTITLE
        }
        tile.state = Tile.STATE_ACTIVE
        tile.label = TILE_LABEL
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = dynamicSubtitle
        }
        tile.contentDescription = "$TILE_LABEL. $dynamicSubtitle"
        tile.icon = Icon.createWithResource(applicationContext, R.drawable.ic_launcher_foreground)
        tile.updateTile()
    }

    companion object {
        const val EXTRA_FROM_QR_TILE = "from_qr_tile"
        private const val REQUEST_CODE_OPEN_MOSKVENOK_QR = 4412
        private const val TILE_LABEL = "QR «Москвёнок»"
        private const val TILE_SUBTITLE = "100% яркость"

        fun requestTileUpdate(context: Context?) {
            val appCtx = context?.applicationContext ?: return
            runCatching {
                requestListeningState(appCtx, ComponentName(appCtx, MoskvenokQrTileService::class.java))
            }
        }
    }
}
