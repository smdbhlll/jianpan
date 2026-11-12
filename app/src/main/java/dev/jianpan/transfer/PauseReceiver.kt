package dev.jianpan.transfer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.jianpan.CloudApp

class PauseReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        val app = context.applicationContext as CloudApp
        TransferWorker.pause(context, app.transfers, id)
    }
}
