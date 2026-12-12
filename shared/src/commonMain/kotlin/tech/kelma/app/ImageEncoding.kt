package tech.kelma.app

import androidx.compose.ui.graphics.ImageBitmap

/** This picture as PNG bytes, for saving or sharing it. */
internal expect fun ImageBitmap.encodePng(): ByteArray
