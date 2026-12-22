package dev.jianpan

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.Dp
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme

@DrawableRes
fun cloudIconRes(name: String, filled: Boolean = false): Int = when (name) {
    "account" -> R.drawable.sym_account_circle
    "appearance" -> R.drawable.sym_palette
    "back" -> R.drawable.sym_arrow_back
    "chevron" -> R.drawable.sym_chevron_right
    "down" -> R.drawable.sym_keyboard_arrow_down
    "rename" -> R.drawable.sym_drive_file_rename_outline
    "copy" -> R.drawable.sym_content_copy
    "move" -> R.drawable.sym_drive_file_move
    "transfer" -> if (filled) R.drawable.sym_swap_vert_fill else R.drawable.sym_swap_vert
    "more" -> R.drawable.sym_more_horiz
    "video" -> R.drawable.sym_play_circle
    "audio" -> R.drawable.sym_music_note
    "empty" -> R.drawable.sym_inbox
    "document" -> R.drawable.sym_description
    "file" -> R.drawable.sym_insert_drive_file
    "archive" -> R.drawable.sym_folder_zip
    "installer" -> R.drawable.sym_android
    "torrent" -> R.drawable.sym_hub
    "grid" -> R.drawable.sym_grid_view
    "list" -> R.drawable.sym_view_list
    "visible" -> R.drawable.sym_visibility
    "hidden" -> R.drawable.sym_visibility_off
    "link" -> R.drawable.sym_link
    "star" -> if (filled) R.drawable.sym_star_fill else R.drawable.sym_star
    "newfolder" -> R.drawable.sym_create_new_folder
    "offline" -> R.drawable.sym_cloud_download
    "resume" -> R.drawable.sym_history
    "web" -> R.drawable.sym_public
    "scan" -> R.drawable.sym_qr_code_scanner
    "warning" -> R.drawable.sym_warning_amber
    "forward" -> R.drawable.sym_arrow_forward
    "right" -> R.drawable.sym_arrow_forward_ios
    "searchfile" -> R.drawable.sym_manage_search
    "baidu" -> if (filled) R.drawable.sym_cloud_fill else R.drawable.sym_cloud
    "pan115" -> R.drawable.sym_cloud_queue
    "pause" -> R.drawable.sym_pause_circle
    "start" -> if (filled) R.drawable.sym_play_arrow_fill else R.drawable.sym_play_arrow
    "clear" -> R.drawable.sym_cancel
    "select" -> if (filled) R.drawable.sym_check_circle_fill else R.drawable.sym_check_circle
    "upload" -> R.drawable.sym_upload
    "selectoff" -> R.drawable.sym_radio_button_unchecked
    "home" -> if (filled) R.drawable.sym_home_fill else R.drawable.sym_home
    "folder" -> if (filled) R.drawable.sym_folder_fill else R.drawable.sym_folder
    "settings" -> if (filled) R.drawable.sym_settings_fill else R.drawable.sym_settings
    "search" -> R.drawable.sym_search
    "add" -> R.drawable.sym_add
    "download" -> R.drawable.sym_download
    "info" -> R.drawable.sym_info
    "delete" -> R.drawable.sym_delete
    "lock" -> R.drawable.sym_lock
    "close" -> R.drawable.sym_close
    "check" -> R.drawable.sym_check
    "sort" -> R.drawable.sym_sort
    "filter_alt" -> R.drawable.sym_filter_alt
    "refresh" -> R.drawable.sym_refresh
    "share" -> R.drawable.sym_share
    "image" -> R.drawable.sym_image
    "filter" -> R.drawable.sym_filter_alt
    else -> R.drawable.sym_insert_drive_file
}

@Composable
fun cloudIconVector(name: String, filled: Boolean = false): ImageVector =
    ImageVector.vectorResource(cloudIconRes(name, filled))

@Composable
fun CloudIcon(
    name: String,
    color: Color = MiuixTheme.colorScheme.onSurface,
    size: Dp = CloudSpacing.xl,
    filled: Boolean = false,
) {
    Icon(
        painter = painterResource(cloudIconRes(name, filled)),
        contentDescription = null,
        modifier = Modifier.size(size),
        tint = color,
    )
}
