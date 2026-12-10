package de.syss.MifareClassicTool

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.syss.MifareClassicTool.ui.theme.MctBackgroundDark
import de.syss.MifareClassicTool.ui.theme.MctBackgroundLight
import de.syss.MifareClassicTool.ui.theme.MctPrimaryDark
import de.syss.MifareClassicTool.ui.theme.MctPrimaryLight
import de.syss.MifareClassicTool.ui.theme.MctTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Guards the "attribute-ized" theme: the Compose color scheme must resolve to
 * the palette declared in ui/theme/Color.kt (and mirrored by the XML theme in
 * res/values/styles.xml + res/values-night/colors.xml).
 */
@RunWith(AndroidJUnit4::class)
class MctThemeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun testLightSchemeUsesPalette() {
        var primary: Color? = null
        var background: Color? = null
        composeTestRule.setContent {
            MctTheme(darkTheme = false, dynamicColor = false) {
                primary = MaterialTheme.colorScheme.primary
                background = MaterialTheme.colorScheme.background
            }
        }

        assertEquals(MctPrimaryLight, primary)
        assertEquals(MctBackgroundLight, background)
    }

    @Test
    fun testDarkSchemeUsesPalette() {
        var primary: Color? = null
        var background: Color? = null
        composeTestRule.setContent {
            MctTheme(darkTheme = true, dynamicColor = false) {
                primary = MaterialTheme.colorScheme.primary
                background = MaterialTheme.colorScheme.background
            }
        }

        assertEquals(MctPrimaryDark, primary)
        assertEquals(MctBackgroundDark, background)
    }
}
