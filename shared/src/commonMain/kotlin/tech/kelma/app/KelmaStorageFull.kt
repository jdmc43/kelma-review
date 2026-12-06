package tech.kelma.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * KelmaSync refused new media because the account's storage on that server is full
 * (`507 storage_quota_exceeded`). Studying keeps syncing: reviews, scheduling and note text always
 * upload, and the refused files wait on this device until there is room.
 */
@Serializable
data class KelmaStorageFull(
    @SerialName("used_bytes") val usedBytes: Long = 0,
    @SerialName("quota_bytes") val quotaBytes: Long = 0,
    @SerialName("plans_url") val plansUrl: String = "",
    val error: String = "",
) {
    /** "Your sync storage is full (4.9 GB of 5.0 GB used). …" */
    val message: String
        get() {
            val usage = if (quotaBytes > 0) " (${storageGb(usedBytes)} of ${storageGb(quotaBytes)} used)" else ""
            return "Your sync storage is full$usage. Reviews and edits still sync; new pictures and sounds wait " +
                "on this device until you delete some or get more storage."
        }

    /** The server's plans page, only when it sent one (https). */
    val plansLink: String?
        get() = plansUrl.takeIf { it.startsWith("https://") }

    companion object {
        const val Code = "storage_quota_exceeded"
    }
}

private fun storageGb(bytes: Long): String {
    val gb = bytes / 1_073_741_824.0
    val tenths = (gb * 10 + 0.5).toLong()
    return if (gb >= 10) "${(gb + 0.5).toLong()} GB" else "${tenths / 10}.${tenths % 10} GB"
}

/** The storage-full sentence and, when the server has a plans page and the app may link to it, a Plans link. */
@Composable
fun KelmaStorageFullNotice(
    storageFull: KelmaStorageFull,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 13.sp,
    plansLinks: Boolean = linksToPlans,
) {
    Column(modifier = modifier.testTag("kelma-storage-full")) {
        Text(storageFull.message, color = KelmaColors.Bad, fontSize = fontSize)
        KelmaTip(Tip.StorageFull, Modifier.padding(top = 8.dp))
        storageFull.plansLink?.takeIf { plansLinks }?.let { url ->
            val uriHandler = LocalUriHandler.current
            TextButton(onClick = { uriHandler.openUri(url) }, modifier = Modifier.testTag("kelma-storage-plans")) {
                Text("Plans", fontSize = fontSize)
            }
        }
    }
}
