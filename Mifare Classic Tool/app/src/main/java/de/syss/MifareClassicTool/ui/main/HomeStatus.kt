package de.syss.MifareClassicTool.ui.main

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.ui.components.StatusTone

/**
 * 首页状态区的统一模型。
 *
 * 四个状态互斥且覆盖全部情况，UI 只根据 [HomeStatus] 选文案 / 语气 / 图标，
 * 不再在 Compose 里散落 if-else 拼文案。
 */
enum class HomeStatus {
    /** NFC 已开启，设备具备 MIFARE Classic 读取条件。 */
    Ready,

    /** 设备有 NFC 硬件，但开关处于关闭状态（或应用被显式设为仅编辑模式）。 */
    NfcDisabled,

    /** NFC 已开启，但能力受限（应用内仅编辑模式，或系统未声明 MIFARE Classic 支持）。 */
    Limited,

    /** 设备没有 NFC 硬件。 */
    NoHardware
}

/**
 * 状态卡要展示的内容。字符串全部来自资源，便于三语本地化。
 */
data class HomeStatusPresentation(
    val status: HomeStatus,
    val title: String,
    val subtitle: String,
    val tone: StatusTone,
    @DrawableRes val iconRes: Int,
    val showSettingsAction: Boolean
)

/**
 * 把既有 [NfcHardwareState]（由 MainMenu 维护，行为保持不变）映射为首页模型。
 *
 * - `EditorOnly` 说明应用被设成仅编辑模式，NFC 不可用于读卡 → 归入"受限"，
 *   但文案仍沿用既有"仅编辑器模式"提示，避免误导。
 * - `Unsupported` 有两种成因：没有 NFC 适配器，或适配器存在但系统未声明
 *   MIFARE Classic 支持。前者是硬性不可用，后者只能算"能力受限"。
 */
fun homeStatusOf(nfcState: NfcHardwareState, adapterPresent: Boolean): HomeStatus = when (nfcState) {
    NfcHardwareState.Ready -> HomeStatus.Ready
    NfcHardwareState.Disabled -> HomeStatus.NfcDisabled
    NfcHardwareState.EditorOnly -> HomeStatus.Limited
    NfcHardwareState.Unsupported ->
        if (adapterPresent) HomeStatus.Limited else HomeStatus.NoHardware
}

@Composable
fun rememberHomeStatusPresentation(
    nfcState: NfcHardwareState,
    adapterPresent: Boolean
): HomeStatusPresentation {
    val status = homeStatusOf(nfcState, adapterPresent)
    return when (nfcState) {
        NfcHardwareState.Ready -> HomeStatusPresentation(
            status = status,
            title = stringResource(R.string.nfc_status_ready_title),
            subtitle = stringResource(R.string.nfc_status_ready_desc),
            tone = StatusTone.Success,
            iconRes = R.drawable.ic_status_check,
            showSettingsAction = false
        )

        NfcHardwareState.Disabled -> HomeStatusPresentation(
            status = status,
            title = stringResource(R.string.nfc_status_disabled_title),
            subtitle = stringResource(R.string.nfc_status_disabled_desc),
            tone = StatusTone.Warning,
            iconRes = R.drawable.ic_status_alert,
            showSettingsAction = true
        )

        NfcHardwareState.EditorOnly -> HomeStatusPresentation(
            status = status,
            title = stringResource(R.string.nfc_status_editor_title),
            subtitle = stringResource(R.string.nfc_status_editor_desc),
            tone = StatusTone.Warning,
            iconRes = R.drawable.ic_status_alert,
            showSettingsAction = false
        )

        NfcHardwareState.Unsupported -> if (adapterPresent) {
            HomeStatusPresentation(
                status = status,
                title = stringResource(R.string.home_status_limited_title),
                subtitle = stringResource(R.string.home_status_limited_desc),
                tone = StatusTone.Warning,
                iconRes = R.drawable.ic_nfc_scan,
                showSettingsAction = false
            )
        } else {
            HomeStatusPresentation(
                status = status,
                title = stringResource(R.string.home_status_nohw_title),
                subtitle = stringResource(R.string.home_status_nohw_desc),
                tone = StatusTone.Danger,
                iconRes = R.drawable.ic_status_blocked,
                showSettingsAction = false
            )
        }
    }
}
