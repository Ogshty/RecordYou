package com.expressive.voicerecorder.audio

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.expressive.voicerecorder.MainActivity

class RecordQuickTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val isRec = RecorderEngineHolder.get(this).state.value.isRecording
        qsTile?.apply {
            state = if (isRec) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = if (isRec) "Идёт запись..." else "RecordYou"
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, MainActivity::class.java).apply {
            action = ACTION_QUICK_RECORD
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                42,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        const val ACTION_QUICK_RECORD = "com.expressive.voicerecorder.action.QUICK_RECORD"
    }
}
