package de.syss.MifareClassicTool.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.syss.MifareClassicTool.ui.theme.MctShapes
import de.syss.MifareClassicTool.ui.theme.MctSizes
import de.syss.MifareClassicTool.ui.theme.MctSpacing

// =========================================================================
// MCT UI 3.0 Shared State Components
// All colors are resolved from MaterialTheme.colorScheme so these surfaces
// follow the app-selected light/dark theme instead of the system theme.
// =========================================================================

private data class StateToneColors(
    val container: Color,
    val border: Color,
    val accent: Color,
    val onContainer: Color,
    val onAccent: Color,
    val iconBed: Color,
    val symbol: String
)

@Composable
private fun stateToneColors(tone: StatusTone): StateToneColors {
    val scheme = MaterialTheme.colorScheme
    return when (tone) {
        StatusTone.Success -> StateToneColors(
            container = scheme.secondaryContainer,
            border = scheme.secondary.copy(alpha = 0.45f),
            accent = scheme.secondary,
            onContainer = scheme.onSecondaryContainer,
            onAccent = scheme.onSecondary,
            iconBed = scheme.secondary.copy(alpha = 0.14f),
            symbol = "✓"
        )

        StatusTone.Warning -> StateToneColors(
            container = scheme.tertiaryContainer,
            border = scheme.tertiary.copy(alpha = 0.45f),
            accent = scheme.tertiary,
            onContainer = scheme.onTertiaryContainer,
            onAccent = scheme.onTertiary,
            iconBed = scheme.tertiary.copy(alpha = 0.14f),
            symbol = "!"
        )

        StatusTone.Danger -> StateToneColors(
            container = scheme.errorContainer,
            border = scheme.error.copy(alpha = 0.45f),
            accent = scheme.error,
            onContainer = scheme.onErrorContainer,
            onAccent = scheme.onError,
            iconBed = scheme.error.copy(alpha = 0.14f),
            symbol = "×"
        )
    }
}

/**
 * Unified status panel for success / warning / danger states.
 *
 * The body merges title and message for accessibility; the optional action is
 * a real Material 3 button with a >= 48dp touch target and button semantics.
 */
@Composable
fun MctStatePanel(
    tone: StatusTone,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onActionClick: (() -> Unit)? = null,
    testTag: String = ""
) {
    val colors = stateToneColors(tone)
    val taggedModifier = if (testTag.isNotBlank()) Modifier.testTag(testTag) else Modifier

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(taggedModifier)
            .semantics(mergeDescendants = true) { },
        shape = MctShapes.large,
        color = colors.container,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(MctSpacing.Lg)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(MctSizes.StateIcon)
                        .clip(CircleShape)
                        .background(colors.iconBed)
                        .clearAndSetSemantics { },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = colors.symbol,
                        color = colors.accent,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.width(MctSpacing.Md))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onContainer,
                        modifier = Modifier.semantics { heading() }
                    )
                    Spacer(modifier = Modifier.height(MctSpacing.Xs))
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onContainer.copy(alpha = 0.86f)
                    )
                }
            }

            if (!actionText.isNullOrBlank() && onActionClick != null) {
                Spacer(modifier = Modifier.height(MctSpacing.Md))
                Button(
                    onClick = onActionClick,
                    modifier = Modifier
                        .heightIn(min = MctSizes.TouchTargetMin)
                        .defaultMinSize(minWidth = 64.dp),
                    shape = MctShapes.medium,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = colors.onAccent
                    ),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = actionText,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

/**
 * Unified non-blocking loading indicator with an accessible message.
 */
@Composable
fun MctLoadingState(
    message: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(MctSpacing.Xl)
            .semantics(mergeDescendants = true) { },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(MctSizes.LoadingIndicator),
            color = MaterialTheme.colorScheme.primary,
            strokeWidth = 3.dp
        )
        Spacer(modifier = Modifier.height(MctSpacing.Md))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * Unified Material 3 confirmation dialog with 24dp corners and >= 48dp
 * buttons. When [testTag] is provided, the dialog receives it and its buttons
 * receive `${testTag}_confirm` / `${testTag}_dismiss`.
 */
@Composable
fun MctConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    dismissText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    danger: Boolean = false,
    testTag: String = ""
) {
    val hasTag = testTag.isNotBlank()
    val dialogModifier = if (hasTag) Modifier.testTag(testTag) else Modifier
    val confirmModifier = Modifier
        .heightIn(min = MctSizes.TouchTargetMin)
        .then(if (hasTag) Modifier.testTag("${testTag}_confirm") else Modifier)
    val dismissModifier = Modifier
        .heightIn(min = MctSizes.TouchTargetMin)
        .then(if (hasTag) Modifier.testTag("${testTag}_dismiss") else Modifier)

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = dialogModifier,
        shape = MctShapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() }
            )
        },
        text = {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = confirmModifier,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = if (danger) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                )
            ) {
                Text(
                    text = confirmText,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = dismissModifier
            ) {
                Text(
                    text = dismissText,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    )
}
