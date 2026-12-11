package de.syss.MifareClassicTool.ui.main

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.syss.MifareClassicTool.R

/**
 * Emphasis of a button inside [MctMessageDialog].
 */
enum class MctDialogButtonStyle {
    Primary,
    Secondary,
    Danger
}

/**
 * One button of a [MctMessageDialog].
 *
 * @param labelRes Label string resource.
 * @param style Button emphasis (primary filled, secondary outlined, danger text).
 * @param onClick Invoked when the button is clicked.
 */
data class MctDialogButton(
    @StringRes val labelRes: Int,
    val style: MctDialogButtonStyle = MctDialogButtonStyle.Secondary,
    val onClick: () -> Unit
)

/**
 * Modern Material 3 replacement for the legacy AppCompat AlertDialogs of the
 * start-up state machine. Supports an HTML message (links are clickable) and
 * one to three actions, stacked vertically so long localized labels always fit.
 *
 * @param titleRes Dialog title.
 * @param messageHtml Message, may contain HTML markup.
 * @param buttons Actions; a [MctDialogButtonStyle.Primary] action is rendered
 * full width, the remaining actions share one row.
 * @param onDismissRequest Invoked on back press or outside tap.
 * @param testTag Test tag of the dialog root.
 * @param iconRes Optional icon.
 */
@Composable
fun MctMessageDialog(
    @StringRes titleRes: Int,
    messageHtml: String,
    buttons: List<MctDialogButton>,
    onDismissRequest: () -> Unit,
    testTag: String,
    @DrawableRes iconRes: Int? = null
) {
    val body: AnnotatedString = remember(messageHtml) {
        runCatching { AnnotatedString.fromHtml(messageHtml) }
            .getOrElse { AnnotatedString(messageHtml) }
    }
    AlertDialog(
        onDismissRequest = onDismissRequest,
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag(testTag),
        icon = iconRes?.let { icon ->
            {
                Icon(
                    painter = painterResource(icon),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(36.dp)
                )
            }
        },
        title = {
            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                buttons.forEach { button ->
                    when (button.style) {
                        MctDialogButtonStyle.Primary -> Button(
                            onClick = button.onClick,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .testTag("btn_dialog_${button.labelRes}")
                        ) {
                            Text(
                                text = stringResource(button.labelRes),
                                style = MaterialTheme.typography.labelLarge
                                    .copy(fontWeight = FontWeight.Bold),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        else -> OutlinedButton(
                            onClick = button.onClick,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = if (button.style == MctDialogButtonStyle.Danger) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                                .testTag("btn_dialog_${button.labelRes}")
                        ) {
                            Text(
                                text = stringResource(button.labelRes),
                                style = MaterialTheme.typography.labelMedium
                                    .copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        dismissButton = null
    )
}

/**
 * Donate/update dialog with an HTML message and a "do not show again"
 * checkbox. Preserves the legacy semantics: both the button and a dismiss
 * continue the start-up state machine.
 *
 * @param showAgainChecked State of the checkbox.
 * @param onShowAgainChange Invoked when the checkbox is toggled.
 * @param onDismissRequest Invoked on button, back press or outside tap.
 * @param messageRes HTML message resource.
 * @param testTag Test tag of the dialog root.
 */
@Composable
fun MctDonateDialog(
    showAgainChecked: Boolean,
    onShowAgainChange: (Boolean) -> Unit,
    onDismissRequest: () -> Unit,
    @StringRes messageRes: Int = R.string.dialog_donate,
    testTag: String = "dialog_donate"
) {
    val message = stringResource(messageRes)
    val body: AnnotatedString = remember(message) {
        runCatching { AnnotatedString.fromHtml(message) }
            .getOrElse { AnnotatedString(message) }
    }
    AlertDialog(
        onDismissRequest = onDismissRequest,
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag(testTag),
        icon = {
            Icon(
                painter = painterResource(R.drawable.ic_help_info),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp)
            )
        },
        title = {
            Text(
                text = stringResource(R.string.dialog_donate_title),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .toggleable(
                            value = showAgainChecked,
                            role = Role.Checkbox,
                            onValueChange = onShowAgainChange
                        )
                        .testTag("check_donate_do_not_show"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = showAgainChecked,
                        onCheckedChange = null
                    )
                    Text(
                        text = stringResource(R.string.action_do_not_show_again),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismissRequest,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .testTag("btn_donate_ok")
            ) {
                Text(
                    text = stringResource(R.string.action_ok),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                )
            }
        },
        dismissButton = null
    )
}
