package tech.kelma.app

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.graphics.Color as ComposeColor
import java.awt.Color as AwtColor
import java.awt.Graphics
import java.awt.image.BufferedImage
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javafx.application.Platform
import javafx.concurrent.Worker
import javafx.embed.swing.JFXPanel
import javafx.scene.Scene
import javafx.scene.layout.StackPane
import javafx.scene.paint.Color
import javafx.scene.web.WebEngine
import javafx.scene.web.WebView
import javax.swing.JLayeredPane
import javax.swing.JPanel
import javax.swing.SwingUtilities
import javax.swing.Timer
import netscape.javascript.JSObject

private var retainedDesktopBrowserPanel: DesktopBrowserCardPanel? = null

internal actual fun shouldUseRichReviewCard(): Boolean =
    !System.getProperty(DisableBrowserRendererProperty).toBoolean()

fun warmUpDesktopRichCardRenderer() {
    if (System.getProperty(DisableBrowserRendererProperty).toBoolean()) return

    lateinit var panel: DesktopBrowserCardPanel
    SwingUtilities.invokeAndWait {
        panel = retainedDesktopBrowserPanel ?: DesktopBrowserCardPanel().also {
            retainedDesktopBrowserPanel = it
        }
    }
    panel.awaitInitialShell()
}

@Composable
internal actual fun PlatformHtmlCardFace(
    html: String,
    updateScript: String,
    onPlayAudio: (String) -> Unit,
    onCardTap: (Float) -> Unit,
    modifier: Modifier,
) {
    if (System.getProperty(DisableBrowserRendererProperty).toBoolean()) {
        Text(
            renderInlineHtml(html.substringAfter(CardBodyStartMarker).substringBefore(CardBodyEndMarker)),
            modifier,
        )
        return
    }
    // The card canvas follows the colour scheme in use (read here: switching recomposes), or is white for a
    // light card (the card designer's light preview).
    val surface = if (isLightCardDocument(html)) {
        DesktopCardSurface(ComposeColor.White, ComposeColor.Black)
    } else {
        DesktopCardSurface(KelmaDesktopColors.Background, KelmaDesktopColors.TextPrimary)
    }
    SwingPanel(
        factory = {
            val panel = retainedDesktopBrowserPanel ?: DesktopBrowserCardPanel().also {
                retainedDesktopBrowserPanel = it
            }
            panel.parent?.remove(panel)
            panel.prepareForMount()
            panel
        },
        update = { panel ->
            panel.applySurface(surface)
            panel.update(html, updateScript, onPlayAudio, onCardTap)
        },
        background = surface.background,
        modifier = modifier,
    )
}

/** The card canvas's colours: its background (behind transparent card HTML) and text. */
internal data class DesktopCardSurface(val background: ComposeColor, val text: ComposeColor) {
    val awt: AwtColor get() = AwtColor(background.red, background.green, background.blue)
    val fx: Color get() = Color.color(background.red.toDouble(), background.green.toDouble(), background.blue.toDouble())
    val css: String get() = background.cssHex()
    val textCss: String get() = text.cssHex()
    val webViewStyle: String get() = "-fx-background-color: $css; -fx-page-fill: $css;"
    val userStyleSheet: String
        get() = "data:text/css;base64," + Base64.getEncoder().encodeToString(
            "html,body{background-color:$css!important;color:$textCss!important;}".encodeToByteArray(),
        )

    companion object {
        fun current() = DesktopCardSurface(KelmaDesktopColors.Background, KelmaDesktopColors.TextPrimary)
    }
}

private class DesktopBrowserCardPanel : JLayeredPane() {
    private val callbacks = AtomicReference(CardCallbacks())
    @Volatile private var surface = DesktopCardSurface.current()
    private var browserView: WebView? = null
    private var browserRoot: StackPane? = null
    private val initialShellReady = CountDownLatch(1)
    private val generation = AtomicInteger()
    private val fxPanel = JFXPanel().apply {
        isOpaque = true
        background = surface.awt
        isFocusable = false
        focusTraversalKeysEnabled = false
    }
    private val loadingPanel = CardStillPanel().apply {
        isOpaque = true
        background = surface.awt
        isFocusable = false
    }
    private var webEngine: WebEngine? = null
    @Volatile private var requestedHtml: String? = null
    @Volatile private var shellReady = false
    @Volatile private var browserHasCard = false
    @Volatile private var activeLoadGeneration = 0
    private var bridge: DesktopCardBridge? = null
    private val frames = DesktopCardFrames(
        isCurrent = { capturedGeneration -> generation.get() == capturedGeneration && browserHasCard },
        view = { browserView },
        fill = { surface.fx },
        scale = { pixelScale },
    )
    @Volatile private var pixelScale = 1.0

    init {
        isOpaque = true
        background = surface.awt
        isFocusable = false
        focusTraversalKeysEnabled = false
        add(fxPanel, JLayeredPane.DEFAULT_LAYER)
        add(loadingPanel, JLayeredPane.PALETTE_LAYER)
        showLoadingCard()
        Platform.setImplicitExit(false)
        Platform.runLater {
            val browser = WebView().apply {
                isContextMenuEnabled = false
                isFocusTraversable = false
                style = surface.webViewStyle
            }
            browserView = browser
            val engine = browser.engine.apply {
                isJavaScriptEnabled = true
                userStyleSheetLocation = surface.userStyleSheet
                loadWorker.stateProperty().addListener { _, _, state ->
                    when (state) {
                        Worker.State.SUCCEEDED -> {
                            shellReady = true
                            initialShellReady.countDown()
                            val completedGeneration = activeLoadGeneration
                            val requested = requestedHtml
                            if (
                                completedGeneration != 0 &&
                                completedGeneration == generation.get() &&
                                requested != null
                            ) {
                                applyDesktopCardTextCompatibility(this)
                                installBridge(this)
                                browserHasCard = true
                                scheduleBrowserReveal(completedGeneration)
                            } else if (completedGeneration == 0 && requested != null) {
                                startCardLoad(this, requested, generation.get())
                            }
                        }
                        Worker.State.FAILED, Worker.State.CANCELLED -> initialShellReady.countDown()
                        else -> Unit
                    }
                }
                locationProperty().addListener { _, _, location ->
                    if (!isAllowedInternalLocation(location)) resetBlockedNavigation(this)
                }
            }
            webEngine = engine
            val root = StackPane(browser).apply {
                style = "-fx-background-color: ${surface.css};"
            }
            browserRoot = root
            fxPanel.scene = Scene(root).apply { fill = surface.fx }
            engine.loadUtf8Html(desktopShellHtml(surface))
        }
    }

    /** Recolours the canvas (Swing, JavaFX, the page) when the colour scheme changed. */
    fun applySurface(next: DesktopCardSurface) {
        if (next == surface) return
        surface = next
        background = next.awt
        fxPanel.background = next.awt
        loadingPanel.background = next.awt
        repaint()
        Platform.runLater {
            browserView?.style = next.webViewStyle
            browserRoot?.style = "-fx-background-color: ${next.css};"
            fxPanel.scene?.fill = next.fx
            webEngine?.userStyleSheetLocation = next.userStyleSheet
        }
    }

    fun awaitInitialShell() {
        initialShellReady.await(15, TimeUnit.SECONDS)
    }

    fun prepareForMount() {
        val mountGeneration = generation.incrementAndGet()
        if (browserHasCard) {
            // SwingPanel remounts the retained browser after a menu or dialog, and the browser paints blank for a
            // frame when it comes back. Cover it with the card's latest picture until it has drawn again, instead
            // of an indefinite blank loading panel.
            val still = DesktopCardFrames.latestPicture
            loadingPanel.still = still
            loadingPanel.isVisible = still != null
            if (still != null) hideStillAfterBrowserDraws(mountGeneration)
        } else {
            showLoadingCard()
        }
    }

    fun update(
        html: String,
        _updateScript: String,
        onPlayAudio: (String) -> Unit,
        onCardTap: (Float) -> Unit,
    ) {
        callbacks.set(CardCallbacks(onPlayAudio, onCardTap))
        val sameDocument = requestedHtml == html
        if (
            sameDocument &&
            (browserHasCard || activeLoadGeneration == generation.get())
        ) {
            Platform.runLater { webEngine?.let(::installBridge) }
            return
        }
        requestedHtml = html
        DesktopCardFrames.clear()
        val requestedGeneration = if (sameDocument) {
            generation.get()
        } else {
            generation.incrementAndGet()
        }
        showLoadingCard()
        Platform.runLater {
            val engine = webEngine ?: return@runLater
            if (shellReady) startCardLoad(engine, html, requestedGeneration)
        }
    }

    override fun doLayout() {
        pixelScale = graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0
        fxPanel.setBounds(0, 0, width, height)
        loadingPanel.setBounds(0, 0, width, height)
    }

    private fun startCardLoad(
        engine: WebEngine,
        html: String,
        requestedGeneration: Int,
    ) {
        if (requestedHtml != html || generation.get() != requestedGeneration) return
        activeLoadGeneration = requestedGeneration
        browserHasCard = false
        // A complete document load isolates every card side from scripts,
        // styles, and DOM mutations left by the previous card. The WebView is
        // retained, but its document is not.
        engine.loadUtf8Html(cardDocumentForLoading(html))
    }

    private fun resetBlockedNavigation(engine: WebEngine) {
        shellReady = false
        browserHasCard = false
        activeLoadGeneration = 0
        generation.incrementAndGet()
        SwingUtilities.invokeLater { showLoadingCard() }
        Platform.runLater { engine.loadUtf8Html(desktopShellHtml(surface)) }
    }

    private fun showLoadingCard() {
        loadingPanel.still = null
        loadingPanel.isVisible = true
        loadingPanel.repaint()
    }

    private fun hideStillAfterBrowserDraws(mountGeneration: Int) {
        Platform.runLater {
            SwingUtilities.invokeLater {
                Timer(BrowserRevealDelayMillis) {
                    if (generation.get() == mountGeneration && loadingPanel.still != null) {
                        loadingPanel.isVisible = false
                        loadingPanel.still = null
                    }
                }.apply {
                    isRepeats = false
                    start()
                }
            }
        }
    }

    private fun scheduleBrowserReveal(completedGeneration: Int) {
        SwingUtilities.invokeLater {
            Timer(BrowserRevealDelayMillis) {
                if (generation.get() == completedGeneration) {
                    loadingPanel.isVisible = false
                    repaint()
                    frames.capture(completedGeneration)
                }
            }.apply {
                isRepeats = false
                start()
            }
        }
    }

    private fun installBridge(engine: WebEngine) {
        val host = DesktopCardBridge(callbacks) { frames.capture(generation.get()) }
        bridge = host
        (engine.executeScript("window") as? JSObject)?.setMember("kelmaHost", host)
        engine.executeScript(ScrollReportScript)
    }
}

/** The card's background, or its latest picture while the browser view remounts. */
private class CardStillPanel : JPanel() {
    var still: BufferedImage? = null
        set(value) {
            field = value
            repaint()
        }

    override fun paintComponent(graphics: Graphics) {
        super.paintComponent(graphics)
        still?.let { graphics.drawImage(it, 0, 0, width, it.height * width / it.width.coerceAtLeast(1), null) }
    }
}

internal data class CardCallbacks(
    val onPlayAudio: (String) -> Unit = {},
    val onCardTap: (Float) -> Unit = {},
)

internal class DesktopCardBridge(
    private val callbacks: AtomicReference<CardCallbacks>,
    private val onScrolled: () -> Unit = {},
) {
    @Suppress("unused")
    fun scrolled() {
        SwingUtilities.invokeLater(onScrolled)
    }

    @Suppress("unused")
    fun playAudio(filename: String) {
        SwingUtilities.invokeLater { callbacks.get().onPlayAudio(filename) }
    }

    @Suppress("unused")
    fun cardTap(fraction: Double) {
        SwingUtilities.invokeLater { callbacks.get().onCardTap(fraction.toFloat().coerceIn(0f, 1f)) }
    }
}

private fun WebEngine.loadUtf8Html(html: String) {
    // JavaFX 21 loadContent() corrupts supplementary Unicode code points while
    // crossing its native string boundary. Preserve the cheaper direct load
    // for BMP-only cards; otherwise let WebKit decode the original UTF-8 bytes
    // from an ASCII base64 data URL.
    if (html.none { it.isSurrogate() }) {
        loadContent(html, "text/html")
        return
    }
    val encoded = Base64.getEncoder().encodeToString(html.encodeToByteArray())
    load("data:text/html;charset=utf-8;base64,$encoded")
}

private fun isAllowedInternalLocation(location: String?): Boolean =
    location.isNullOrBlank() || location == "about:blank" || location.startsWith("data:text/html")

private fun desktopShellHtml(surface: DesktopCardSurface): String = DesktopShellHtmlTemplate
    .replace("{BG}", surface.css)
    .replace("{FG}", surface.textCss)

private const val DesktopShellHtmlTemplate = """<!doctype html>
<html><head>
<meta charset="utf-8">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src data:; style-src 'unsafe-inline'; script-src 'unsafe-inline'">
<style id="kelma-card-style">html,body{margin:0;min-height:100%;background:{BG};color:{FG}}</style>
</head><body class="card" style="margin:0;background:{BG}!important;color:{FG}!important">
<script>document.addEventListener('click',function(e){var b=e.target.closest('[data-kelma-audio]');if(b){e.preventDefault();e.stopPropagation();var n=b.getAttribute('data-kelma-audio');if(window.kelmaHost)window.kelmaHost.playAudio(n);return;}var a=e.target.closest('a');if(a){e.preventDefault();return;}if(e.target.closest('button,input,textarea,select,[contenteditable=true]'))return;var x=Math.max(0,Math.min(1,e.clientX/Math.max(1,window.innerWidth)));if(window.kelmaHost)window.kelmaHost.cardTap(x);});</script>
</body></html>"""
private const val BrowserRevealDelayMillis = 50

// Reports the end of a scroll (after a short pause), so the frozen frame shows the card where the learner left it.
// Installed with the bridge, which can happen more than once per document: it adds its listener only once.
private const val ScrollReportScript =
    "(function(){if(window.__kelmaScrollReport)return;window.__kelmaScrollReport=1;var t=0;" +
        "window.addEventListener('scroll',function(){clearTimeout(t);" +
        "t=setTimeout(function(){if(window.kelmaHost)window.kelmaHost.scrolled();},120);},{passive:true});})();"
private const val DisableBrowserRendererProperty = "tech.kelma.disable-native-card-renderer"
