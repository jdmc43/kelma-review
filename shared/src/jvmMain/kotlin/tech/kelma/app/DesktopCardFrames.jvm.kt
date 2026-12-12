package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import java.awt.image.BufferedImage
import java.util.concurrent.Executors
import javafx.application.Platform
import javafx.embed.swing.SwingFXUtils
import javafx.scene.SnapshotParameters
import javafx.scene.paint.Color
import javafx.scene.transform.Transform
import javafx.scene.web.WebView
import javax.swing.SwingUtilities

/**
 * Pictures of the desktop card as the learner sees it. The card is a native browser view, and Compose menus and
 * dialogs can't draw over it, so while one is open the reviewer shows the latest picture in its place: the card
 * keeps its exact look instead of blanking and coming back in another font.
 *
 * A picture is taken shortly after a card side is shown and after the learner scrolls it; the snapshot runs on the
 * JavaFX thread, the conversion on a background thread.
 */
internal class DesktopCardFrames(
    private val isCurrent: (generation: Int) -> Boolean,
    private val view: () -> WebView?,
    private val fill: () -> Color,
    /** The screen's pixels per point (2 on Retina): the embedded scene reports 1, the AWT window knows. */
    private val scale: () -> Double,
) {
    fun capture(generation: Int) {
        Platform.runLater {
            val browser = view() ?: return@runLater
            if (!isCurrent(generation) || browser.width <= 0.0 || browser.height <= 0.0) return@runLater
            val parameters = SnapshotParameters().apply {
                transform = Transform.scale(scale(), scale())
                this.fill = fill()
            }
            val snapshot = browser.snapshot(parameters, null)
            converter.execute {
                val picture = SwingFXUtils.fromFXImage(snapshot, null)
                val bitmap = picture.toComposeImageBitmap()
                SwingUtilities.invokeLater {
                    if (isCurrent(generation)) {
                        latest = bitmap
                        latestPicture = picture
                    }
                }
            }
        }
    }

    companion object {
        /** The current card's latest picture; null while a new card side is loading. */
        var latest: ImageBitmap? by mutableStateOf(null)
            private set

        /** The same picture for Swing, which covers the browser while it remounts. Read and written on the EDT. */
        var latestPicture: BufferedImage? = null
            private set

        /** A new card side is on its way: its predecessor's picture no longer applies. */
        fun clear() {
            latest = null
            latestPicture = null
        }

        private val converter = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "kelma-card-frames").apply { isDaemon = true }
        }
    }
}

@Composable
internal actual fun rememberFrozenCardFrame(): ImageBitmap? = DesktopCardFrames.latest
