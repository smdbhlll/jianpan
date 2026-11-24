package dev.jianpan.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast

internal fun Context.copyPlainText(label: String, text: String, confirmation: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
    // Android 13 and later already show a system clipboard preview.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU)
        Toast.makeText(this, confirmation, Toast.LENGTH_SHORT).show()
}
