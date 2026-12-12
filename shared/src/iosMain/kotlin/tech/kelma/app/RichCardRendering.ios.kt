package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.interop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSNumber
import platform.darwin.NSObject
import platform.UIKit.UIColor
import platform.UIKit.UIView
import platform.WebKit.WKNavigation
import platform.WebKit.WKNavigationAction
import platform.WebKit.WKNavigationActionPolicy
import platform.WebKit.WKNavigationDelegateProtocol
import platform.WebKit.WKScriptMessage
import platform.WebKit.WKScriptMessageHandlerProtocol
import platform.WebKit.WKUserContentController
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.WebKit.WKWebsiteDataStore

internal actual fun shouldUseRichReviewCard(): Boolean = true

/** Phone menus and dialogs draw over the card view, so it never needs a stand-in picture. */
@Composable
internal actual fun rememberFrozenCardFrame(): ImageBitmap? = null

// Compose 1.11's replacement interop API does not yet expose WKWebView release handling.
@Suppress("DEPRECATION")
@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun PlatformHtmlCardFace(
    html: String,
    updateScript: String,
    onPlayAudio: (String) -> Unit,
    onCardTap: (Float) -> Unit,
    modifier: Modifier,
) {
    // Read here so a colour scheme change recomposes and repaints the card behind its content.
    val surface = KelmaColors.Surface
    UIKitView(
        factory = { RichCardContainer(surface) },
        update = { container ->
            container.setSurface(surface)
            container.update(html, updateScript, onPlayAudio, onCardTap)
        },
        onRelease = RichCardContainer::release,
        modifier = modifier,
    )
}

@OptIn(ExperimentalForeignApi::class)
private class RichCardContainer(initialSurface: Color) : UIView(CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    private val messageHandler = AudioMessageHandler()
    private val tapMessageHandler = CardTapMessageHandler()
    private val navigationBlocker = CardNavigationDelegate(::documentDidFinish)
    private val userContentController = WKUserContentController().apply {
        addScriptMessageHandler(messageHandler, AudioHandlerName)
        addScriptMessageHandler(tapMessageHandler, TapHandlerName)
    }
    private val webView = WKWebView(
        CGRectMake(0.0, 0.0, 0.0, 0.0),
        WKWebViewConfiguration().apply {
            websiteDataStore = WKWebsiteDataStore.nonPersistentDataStore()
            userContentController = this@RichCardContainer.userContentController
        },
    ).apply {
        opaque = false
        allowsLinkPreview = false
        navigationDelegate = navigationBlocker
    }
    private var requestedHtml: String? = null
    private var requestedUpdateScript = ""
    private var displayedHtml: String? = null
    private var documentReady = false
    private var documentLoading = false
    private var surface: Color? = null

    init {
        setSurface(initialSurface)
        addSubview(webView)
    }

    /** The card sits on the colour scheme's surface, like the Compose card on Android. */
    fun setSurface(color: Color) {
        if (surface == color) return
        surface = color
        val ui = color.toUIColor()
        backgroundColor = ui
        webView.backgroundColor = ui
        webView.underPageBackgroundColor = ui
        webView.scrollView.backgroundColor = ui
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        webView.setFrame(bounds)
    }

    fun update(
        html: String,
        updateScript: String,
        onPlayAudio: (String) -> Unit,
        onCardTap: (Float) -> Unit,
    ) {
        messageHandler.onPlayAudio = onPlayAudio
        tapMessageHandler.onCardTap = onCardTap
        requestedUpdateScript = updateScript
        if (requestedHtml == html) return
        requestedHtml = html
        show(html, updateScript)
    }

    fun release() {
        requestedHtml = null
        displayedHtml = null
        documentReady = false
        webView.stopLoading()
        userContentController.removeScriptMessageHandlerForName(AudioHandlerName)
        userContentController.removeScriptMessageHandlerForName(TapHandlerName)
        webView.loadHTMLString("", null)
    }

    private fun documentDidFinish() {
        documentLoading = false
        documentReady = true
        requestedHtml?.let { html -> show(html, requestedUpdateScript) }
    }

    /** Swaps the card into the loaded document, or loads it in full when it brings the maths engine. */
    private fun show(html: String, updateScript: String) {
        if (displayedHtml == html) return
        if (documentReady && !cardDocumentNeedsFullLoad(html)) {
            displayedHtml = html
            webView.evaluateJavaScript(updateScript, completionHandler = null)
        } else if (!documentLoading) {
            documentLoading = true
            documentReady = false
            displayedHtml = html
            webView.loadHTMLString(cardDocumentForLoading(html), null)
        }
    }
}

private class CardNavigationDelegate(
    private val onDocumentFinished: () -> Unit,
) : NSObject(), WKNavigationDelegateProtocol {
    override fun webView(
        webView: WKWebView,
        didFinishNavigation: WKNavigation?,
    ) {
        onDocumentFinished()
    }

    override fun webView(
        webView: WKWebView,
        decidePolicyForNavigationAction: WKNavigationAction,
        decisionHandler: (WKNavigationActionPolicy) -> Unit,
    ) {
        val scheme = decidePolicyForNavigationAction.request.URL?.scheme
        decisionHandler(
            if (scheme == null || scheme == "about") {
                WKNavigationActionPolicy.WKNavigationActionPolicyAllow
            } else {
                WKNavigationActionPolicy.WKNavigationActionPolicyCancel
            },
        )
    }
}

private class AudioMessageHandler : NSObject(), WKScriptMessageHandlerProtocol {
    var onPlayAudio: (String) -> Unit = {}

    override fun userContentController(
        userContentController: WKUserContentController,
        didReceiveScriptMessage: WKScriptMessage,
    ) {
        val filename = didReceiveScriptMessage.body as? String ?: return
        onPlayAudio(filename)
    }
}

private class CardTapMessageHandler : NSObject(), WKScriptMessageHandlerProtocol {
    var onCardTap: (Float) -> Unit = {}

    override fun userContentController(
        userContentController: WKUserContentController,
        didReceiveScriptMessage: WKScriptMessage,
    ) {
        val fraction = (didReceiveScriptMessage.body as? NSNumber)?.floatValue ?: return
        onCardTap(fraction.coerceIn(0f, 1f))
    }
}

/** sRGB components (0..1) of a Compose colour, as UIKit takes them. */
internal fun Color.uiColorComponents(): List<Double> =
    listOf(red.toDouble(), green.toDouble(), blue.toDouble(), alpha.toDouble())

private fun Color.toUIColor(): UIColor {
    val (r, g, b, a) = uiColorComponents()
    return UIColor(red = r, green = g, blue = b, alpha = a)
}

private const val AudioHandlerName = "kelmaAudio"
private const val TapHandlerName = "kelmaCardTap"
