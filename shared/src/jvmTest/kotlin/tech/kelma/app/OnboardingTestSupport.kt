package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/** An onboarding host over an in-memory map, loaded on first composition, for UI tests. */
@Composable
internal fun rememberTestOnboarding(initial: Map<String, JsonElement> = emptyMap()): OnboardingHost {
    val scope = rememberCoroutineScope()
    val host = remember {
        var stored = AccountPreferences().set(initial, 1)
        OnboardingHost(scope, load = { stored }, save = { values -> stored = stored.set(values, 2) })
    }
    LaunchedEffect(host) { host.reload() }
    return host
}

internal val TourRunning: Map<String, JsonElement> = mapOf(OnboardingKeys.TourOn to JsonPrimitive(true))

internal fun testSchedule(cardId: Long): LocalCardSchedule = LocalCardSchedule(
    cardId = cardId,
    phase = ReviewPhase.Review,
    dueAtMillis = Long.MAX_VALUE,
    stability = 1.0,
    difficulty = 5.0,
    scheduledDays = 1,
    repetitions = 1,
    lapses = 0,
    lastReviewAtMillis = currentEpochMillis(),
)

/** Saves what the test shows as `<name>.png` when KELMA_ONBOARDING_SCREENS names a directory (screenshots). */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.saveScreen(name: String) {
    val dir = System.getenv("KELMA_ONBOARDING_SCREENS")?.takeIf(String::isNotBlank) ?: return
    waitForIdle()
    // A dialog is a second root over the window: draw every root in order.
    val layers = onAllNodes(isRoot()).fetchSemanticsNodes().indices.map { index ->
        onAllNodes(isRoot())[index].captureToImage().toAwtImage()
    }
    val image = BufferedImage(layers.maxOf { it.width }, layers.maxOf { it.height }, BufferedImage.TYPE_INT_ARGB)
    image.createGraphics().apply { layers.forEach { drawImage(it, 0, 0, null) } }.dispose()
    ImageIO.write(image, "png", File(dir, "$name.png"))
}
