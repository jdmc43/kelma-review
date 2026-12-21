package tech.kelma.app

import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Box
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

/** Continue with Apple / Google on the sign-in screen, and the choice for Apple's hidden email. */
@OptIn(ExperimentalTestApi::class)
class ProviderSignInUiTest {
    @Test
    fun theButtonsStartTheProvidersSignIn() = runComposeUiTest {
        val started = mutableListOf<SignInProvider>()
        setContent {
            KelmaTheme {
                Box(Modifier.size(1000.dp, 760.dp)) {
                    SignInScreen(
                        signingIn = false,
                        error = null,
                        onSignIn = { _, _, _ -> },
                        onBack = {},
                        providers = ProviderSignInUi(
                            offered = setOf(SignInProvider.Apple, SignInProvider.Google),
                            actions = ProviderSignInActions(signIn = { started += it }),
                        ),
                    )
                }
            }
        }
        onNodeWithText("Continue with Apple").assertIsDisplayed()
        onNodeWithTag("sign-in-google").performClick()
        onNodeWithTag("sign-in-apple").performClick()
        assertEquals(listOf(SignInProvider.Google, SignInProvider.Apple), started)
        screenshot("buttons")
    }

    @Test
    fun applesHiddenEmailAsksForANewAccountOrTheOneSignedInToNext() = runComposeUiTest {
        var created = 0
        var cancelled = 0
        setContent {
            KelmaTheme {
                Box(Modifier.size(1000.dp, 760.dp)) {
                    SignInScreen(
                        signingIn = false,
                        error = null,
                        onSignIn = { _, _, _ -> },
                        onBack = {},
                        providers = ProviderSignInUi(
                            offered = setOf(SignInProvider.Apple, SignInProvider.Google),
                            pending = true,
                            actions = ProviderSignInActions(createPendingAccount = { created++ }, cancelPending = { cancelled++ }),
                        ),
                    )
                }
            }
        }
        onNodeWithText("Finish signing in with Apple").assertIsDisplayed()
        screenshot("pending")
        onNodeWithTag("sign-in-pending-create").performClick()
        assertEquals(1, created)
        onNodeWithTag("sign-in-pending-existing").performClick()
        onNodeWithText("Sign in to your Kelma account below, and Apple will sign in to it from now on.").assertIsDisplayed()
        onNodeWithText("Cancel").performClick()
        assertEquals(1, cancelled)
    }

    private fun androidx.compose.ui.test.ComposeUiTest.screenshot(name: String) {
        val out = System.getenv("KELMA_PROVIDER_SCREENS")?.let(::File) ?: return
        out.mkdirs()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(out, "provider-$name.png"))
    }
}
