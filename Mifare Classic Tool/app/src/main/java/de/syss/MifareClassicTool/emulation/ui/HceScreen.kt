package de.syss.MifareClassicTool.emulation.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.emulation.hce.HceLogItem
import de.syss.MifareClassicTool.emulation.hce.HceManager
import de.syss.MifareClassicTool.emulation.protocol.ApduDispatcher
import de.syss.MifareClassicTool.ui.components.MctActionButton
import de.syss.MifareClassicTool.ui.components.MctEmptyState
import de.syss.MifareClassicTool.ui.components.MctInfoCard
import de.syss.MifareClassicTool.ui.components.MctSectionCard
import de.syss.MifareClassicTool.ui.components.MctSettingGroup
import de.syss.MifareClassicTool.ui.components.MctSettingItem
import de.syss.MifareClassicTool.ui.components.MctStatusCard
import de.syss.MifareClassicTool.ui.components.MctTopAppBar

@Composable
fun HceScreen(
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    val isEnabled = HceManager.isEmulationEnabled.value
    val logs = HceManager.apduLogs

    val lastSelect = HceManager.lastSelectResult.value
    val lastGetData = HceManager.lastGetDataResult.value
    val lastEcho = HceManager.lastEchoResult.value

    val nfcAdapter = remember {
        try { NfcAdapter.getDefaultAdapter(context) } catch (_: Exception) { null }
    }
    val hasHceFeature = remember {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)
    }
    val isNfcHardwareEnabled = nfcAdapter?.isEnabled == true

    Scaffold(
        topBar = {
            MctTopAppBar(
                title = stringResource(R.string.title_activity_hce),
                onBackClick = onBackClick
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 14.dp, vertical = 6.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. Technical Boundary & Experimental Warning (Prominent MFC Incompatibility statement)
            MctInfoCard(
                text = stringResource(R.string.hce_notice_text),
                isWarning = true,
                modifier = Modifier.testTag("card_hce_notice")
            )

            // 1.1 NFC Hardware Disabled Warning (if device has NFC but it's turned off)
            if (nfcAdapter != null && !isNfcHardwareEnabled) {
                MctInfoCard(
                    text = stringResource(R.string.hce_nfc_disabled_warning),
                    isWarning = true,
                    modifier = Modifier.testTag("card_hce_nfc_disabled")
                )
            }

            // 2. Status & Master Toggle Hero Card
            MctStatusCard(
                title = if (isEnabled) stringResource(R.string.hce_status_active) else stringResource(R.string.hce_status_dormant),
                subtitle = if (isEnabled) stringResource(R.string.hce_status_active_desc) else stringResource(R.string.hce_status_dormant_desc),
                isReady = isEnabled && isNfcHardwareEnabled,
                isWarning = !isEnabled || !isNfcHardwareEnabled,
                iconPainter = painterResource(R.drawable.ic_nfc_scan),
                modifier = Modifier.testTag("card_hce_status")
            )

            // 3. Android HCE Compatibility & Hardware Support
            MctSettingGroup(
                title = stringResource(R.string.hce_compat_title),
                modifier = Modifier.testTag("group_hce_compat")
            ) {
                MctSettingItem(
                    title = "NFC 硬件状态",
                    valueText = when {
                        nfcAdapter == null -> "无 NFC 硬件"
                        isNfcHardwareEnabled -> "已开启"
                        else -> "未开启 (需在设置中启用)"
                    },
                    enabled = true
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f)
                )
                MctSettingItem(
                    title = "Android HCE 支持",
                    valueText = if (hasHceFeature) "支持 (ISO-DEP)" else "不支持",
                    description = if (hasHceFeature) stringResource(R.string.hce_compat_supported) else stringResource(R.string.hce_compat_unsupported),
                    enabled = true
                )
            }

            // 4. Service Control Group
            MctSettingGroup(
                title = "HCE 服务控制",
                modifier = Modifier.testTag("group_hce_control")
            ) {
                MctSettingItem(
                    title = stringResource(R.string.hce_toggle_title),
                    description = if (isEnabled) "服务已动态注册至系统路由表并监听 APDU" else "点击开启标准 ISO-DEP 实验服务",
                    enabled = true,
                    testTag = "switch_hce_toggle",
                    onClick = { HceManager.setEnabled(context, !isEnabled) },
                    trailingContent = {
                        Switch(
                            checked = isEnabled,
                            onCheckedChange = { HceManager.setEnabled(context, it) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.primary,
                                checkedTrackColor = MaterialTheme.colorScheme.primaryContainer
                            )
                        )
                    }
                )
            }

            // 5. Protocol Specification Card
            MctSettingGroup(
                title = "协议参数与测试规范",
                modifier = Modifier.testTag("group_hce_specs")
            ) {
                MctSettingItem(
                    title = "射频传输层协议",
                    valueText = "ISO/IEC 14443-4 (ISO-DEP)",
                    enabled = true
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f)
                )
                MctSettingItem(
                    title = "专有测试 AID",
                    valueText = ApduDispatcher.DEFAULT_TEST_AID,
                    description = "类别 F0 (Proprietary) · ASCII: MCT · Category: other",
                    enabled = true
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f)
                )
                MctSettingItem(
                    title = "支持指令集",
                    description = "SELECT AID (00 A4 04 00), GET DATA (00 CA), ECHO (80 00)",
                    enabled = true
                )
            }

            // 6. Recent Command Results Group
            MctSettingGroup(
                title = stringResource(R.string.hce_recent_results_title),
                modifier = Modifier.testTag("group_hce_recent_results")
            ) {
                MctSettingItem(
                    title = stringResource(R.string.hce_last_select),
                    valueText = lastSelect?.statusWord ?: stringResource(R.string.hce_no_record),
                    description = lastSelect?.let { "${it.detail} · ${it.timeFormatted}" },
                    enabled = true
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f)
                )
                MctSettingItem(
                    title = stringResource(R.string.hce_last_get_data),
                    valueText = lastGetData?.statusWord ?: stringResource(R.string.hce_no_record),
                    description = lastGetData?.let { "${it.detail} · ${it.timeFormatted}" },
                    enabled = true
                )
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f)
                )
                MctSettingItem(
                    title = stringResource(R.string.hce_last_echo),
                    valueText = lastEcho?.statusWord ?: stringResource(R.string.hce_no_record),
                    description = lastEcho?.let { "${it.detail} · ${it.timeFormatted}" },
                    enabled = true
                )
            }

            // 7. Copy Sanitized Diagnostics Action
            MctActionButton(
                text = stringResource(R.string.hce_copy_diagnostics),
                onClick = {
                    val diag = HceManager.getSanitizedDiagnostics(context)
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("MCT_HCE_DIAGNOSTICS", diag))
                    Toast.makeText(context, context.getString(R.string.hce_diagnostics_copied), Toast.LENGTH_SHORT).show()
                },
                iconPainter = painterResource(R.drawable.ic_clone_uid),
                testTag = "btn_copy_diagnostics"
            )

            // 8. APDU Live Inspector / Transaction Log
            MctSectionCard(
                title = stringResource(R.string.hce_logs_title),
                modifier = Modifier.testTag("card_hce_logs")
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "捕获指令: ${logs.size} 条",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (logs.isNotEmpty()) {
                        TextButton(
                            onClick = { HceManager.clearLogs() },
                            modifier = Modifier.testTag("btn_clear_hce_logs")
                        ) {
                            Text(
                                text = stringResource(R.string.hce_clear_logs),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                if (logs.isEmpty()) {
                    MctEmptyState(
                        message = stringResource(R.string.hce_logs_empty),
                        iconPainter = painterResource(R.drawable.ic_nfc_scan)
                    )
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        logs.asReversed().forEach { log ->
                            ApduLogItemView(log)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ApduLogItemView(item: HceLogItem) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.timeFormatted,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${item.latencyMs} ms",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = ">> ${item.commandHex}",
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "<< ${item.responseHex}",
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (item.isSuccess) Color(0xFF10B981) else MaterialTheme.colorScheme.error
            )
        }
    }
}
