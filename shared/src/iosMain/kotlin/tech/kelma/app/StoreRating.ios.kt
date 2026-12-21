package tech.kelma.app

import platform.StoreKit.SKStoreReviewController
import platform.UIKit.UIApplication
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UIWindowScene

internal actual val asksForStoreRating: Boolean = true

internal actual fun requestStoreRating() {
    val scene = UIApplication.sharedApplication.connectedScenes.filterIsInstance<UIWindowScene>()
        .firstOrNull { it.activationState == UISceneActivationStateForegroundActive } ?: return
    SKStoreReviewController.requestReviewInScene(scene)
}
