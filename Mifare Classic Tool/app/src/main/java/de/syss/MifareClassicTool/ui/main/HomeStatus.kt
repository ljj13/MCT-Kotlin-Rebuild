package de.syss.MifareClassicTool.ui.main

import android.content.Context
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.os.Build
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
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
    @StringRes val iconRes: Int,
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

/**
 * 设备与 NFC 信息。全部取自 Android 公开 API，不依赖 root、危险权限或私有接口。
 */
data class DeviceNfcInfo(
    val deviceName: String,
    val androidVersion: String,
    val nfcStatus: String,
    val capability: String
)

@Composable
fun rememberDeviceNfcInfo(nfcState: NfcHardwareState): DeviceNfcInfo {
    val context = LocalContext.current
    return remember(nfcState) {
        val adapter = NfcAdapter.getDefaultAdapter(context)
        val features = context.packageManager
        val readerReady = adapter != null
        val hceReady = features.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)

        val nfcStatus = when {
            adapter == null -> context.getString(R.string.home_info_nfc_absent)
            adapter.isEnabled -> context.getString(R.string.home_info_nfc_on)
            else -> context.getString(R.string.home_info_nfc_off)
        }

        val capability = listOf(
            context.getString(
                if (readerReady) R.string.home_cap_reader_on else R.string.home_cap_reader_off
            ),
            context.getString(
                if (hceReady) R.string.home_cap_hce_on else R.string.home_cap_hce_off
            ),
            // MIFARE Classic 没有可靠的静态 API，统一提示以实测为准。
            context.getString(R.string.home_cap_m1_pending)
        ).joinToString(" · ")

        DeviceNfcInfo(
            deviceName = resolveDeviceName(context),
            androidVersion = "Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}",
            nfcStatus = nfcStatus,
            capability = capability
        )
    }
}

/**
 * 优先取系统"设备名称"（ColorOS / MIUI 等通常存的是营销名），
 * 取不到再退回 `品牌 + 型号`。系统名称读取失败时静默降级。
 */
private fun resolveDeviceName(context: Context): String {
    val manufacturer = Build.MANUFACTURER.orEmpty().trim()
    val model = Build.MODEL.orEmpty().trim()

    val systemName = runCatching {
        Settings.Global.getString(context.contentResolver, "device_name")
    }.getOrNull()?.trim()

    if (!systemName.isNullOrBlank()) return systemName
    if (model.isBlank()) return manufacturer.ifBlank { "Android" }
    if (manufacturer.isBlank()) return model
    if (model.startsWith(manufacturer, ignoreCase = true)) return model
    return "$manufacturer $model"
}
