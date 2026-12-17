/*
 * Copyright 2013 Gerhard Klostermeier
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package de.syss.MifareClassicTool.Activities

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.SharedPreferences.Editor
import android.content.pm.PackageManager
import android.content.pm.PackageManager.NameNotFoundException
import android.content.res.AssetManager
import android.net.Uri
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.method.LinkMovementMethod
import android.util.Log
import android.view.ContextMenu
import android.view.ContextMenu.ContextMenuInfo
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.CheckBox
import android.widget.TextView
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.text.HtmlCompat
import androidx.lifecycle.lifecycleScope
import de.syss.MifareClassicTool.Common
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.editor.diff.Diff2Activity
import de.syss.MifareClassicTool.editor.draft.EditorDraftStore
import de.syss.MifareClassicTool.editor.ui.EditorActivity
import de.syss.MifareClassicTool.library.data.LibraryDatabaseProvider
import de.syss.MifareClassicTool.library.domain.CardType
import de.syss.MifareClassicTool.library.ui.AnalysisCenterIntents
import de.syss.MifareClassicTool.library.ui.CardDetailActivity
import de.syss.MifareClassicTool.ui.main.HomeContinueItem
import de.syss.MifareClassicTool.ui.main.HomeContinueKind
import de.syss.MifareClassicTool.ui.main.MainMenuScreen
import de.syss.MifareClassicTool.ui.main.MctDialogButton
import de.syss.MifareClassicTool.ui.main.MctDialogButtonStyle
import de.syss.MifareClassicTool.ui.main.MctDonateDialog
import de.syss.MifareClassicTool.ui.main.MctMessageDialog
import de.syss.MifareClassicTool.ui.main.MctAboutDialog
import de.syss.MifareClassicTool.ui.main.MctNfcEnableDialog
import de.syss.MifareClassicTool.ui.main.NfcHardwareState
import de.syss.MifareClassicTool.ui.theme.MctTheme
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Main App entry point showing the modernized Material 3 main menu.
 * Retains all original NFC lifecycle, onNewIntent, StartUpNode state machine,
 * and Activity dispatch logic.
 * @author Gerhard Klostermeier
 */
class MainMenu : AppCompatActivity() {

    companion object {
        private val LOG_TAG: String = MainMenu::class.java.simpleName
        private const val FILE_CHOOSER_DUMP_FILE: Int = 1
        private const val FILE_CHOOSER_KEY_FILE: Int = 2
    }

    private var mDonateDialogWasShown = false
    private var mInfoExternalNfcDialogWasShown = false
    private var mHasNoNfc = false
    private var mOldIntent: Intent? = null

    private val mNfcStateReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == NfcAdapter.ACTION_ADAPTER_STATE_CHANGED) {
                mNfcState.value = getNfcHardwareState()
            }
        }
    }

    // Compose observable state
    private val mIsEditorOnlyState = mutableStateOf(false)
    private val mNfcState = mutableStateOf(NfcHardwareState.Ready)
    private val mShowAboutDialogState = mutableStateOf(false)
    private val mShowNfcEnableDialogState = mutableStateOf(false)
    private val mStartupDialog = mutableStateOf<StartupDialog?>(null)
    private val mDonateDontShowAgain = mutableStateOf(false)
    private val mContinueItems = mutableStateOf<List<HomeContinueItem>>(emptyList())

    /**
     * Nodes (states) MCT passes through during its startup.
     */
    private enum class StartUpNode {
        FirstUseDialog, DonateDialog, HasNfc, HasMifareClassicSupport,
        HasNfcEnabled, HasExternalNfc, ExternalNfcServiceRunning,
        HandleNewIntent
    }

    /**
     * Compose-rendered start-up dialogs (replaces the legacy AlertDialog factories).
     */
    private enum class StartupDialog {
        FirstUse, NoMifareSupport, InstallExternalNfc,
        StartExternalNfcService, InfoExternalNfcService, Donate
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme()
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()

        // Restore state.
        if (savedInstanceState != null) {
            mDonateDialogWasShown = savedInstanceState.getBoolean("donate_dialog_was_shown")
            mInfoExternalNfcDialogWasShown = savedInstanceState.getBoolean("info_external_nfc_dialog_was_shown")
            mHasNoNfc = savedInstanceState.getBoolean("has_no_nfc")
            mOldIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                savedInstanceState.getParcelable("old_intent", Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                savedInstanceState.getParcelable("old_intent")
            }
        }

        mIsEditorOnlyState.value = Common.useAsEditorOnly()
        mNfcState.value = getNfcHardwareState()

        setContent {
            MctTheme {
                MainMenuScreen(
                    versionName = Common.getVersionName() ?: "",
                    isEditorOnly = mIsEditorOnlyState.value,
                    nfcState = mNfcState.value,
                    onReadTagClick = { onShowReadTag(null) },
                    onWriteTagClick = { onShowWriteTag(null) },
                    onOpenTagDumpEditorClick = { onOpenTagDumpEditor(null) },
                    onOpenKeyEditorClick = { onOpenKeyEditor(null) },
                    onHelpClick = { onShowHelp(null) },
                    onPreferencesClick = { onShowPreferences() },
                    showAboutDialog = mShowAboutDialogState.value,
                    onAboutClick = { onShowAboutDialog() },
                    onAboutDismiss = { mShowAboutDialogState.value = false },
                    onEnableNfcClick = { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) },
                    onTagInfoClick = { startActivity(Intent(this, TagInfoTool::class.java)) },
                    onCloneUidClick = { startActivity(Intent(this, CloneUidTool::class.java)) },
                    onDiffToolClick = { startActivity(Intent(this, DiffTool::class.java)) },
                    onAccessConditionToolClick = { startActivity(Intent(this, AccessConditionTool::class.java)) },
                    onValueBlockToolClick = { startActivity(Intent(this, ValueBlockTool::class.java)) },
                    onBccToolClick = { startActivity(Intent(this, BccTool::class.java)) },
                    onDataConversionToolClick = { startActivity(Intent(this, DataConversionTool::class.java)) },
                    onUidLogToolClick = { startActivity(Intent(this, UidLogTool::class.java)) },
                    onImportExportToolClick = { startActivity(Intent(this, ImportExportTool::class.java)) },
                    onHceDiagClick = { startActivity(Intent(this, de.syss.MifareClassicTool.ui.hcediag.HceDiagActivity::class.java)) },
                    hceDiagAvailable = isActivityDeclared(de.syss.MifareClassicTool.ui.hcediag.HceDiagActivity::class.java),
                    onLibraryClick = {
                        startActivity(Intent(this, de.syss.MifareClassicTool.library.ui.LibraryActivity::class.java))
                    },
                    onBackupClick = {
                        startActivity(Intent(this, de.syss.MifareClassicTool.library.ui.BackupActivity::class.java))
                    },
                    onMigrateClick = {
                        startActivity(Intent(this, de.syss.MifareClassicTool.library.ui.LegacyImportActivity::class.java))
                    },
                    onTrashClick = {
                        startActivity(Intent(this, de.syss.MifareClassicTool.library.ui.TrashActivity::class.java))
                    },
                    onAnalysisCenterClick = {
                        startActivity(AnalysisCenterIntents.open(this))
                    },
                    onOpenDiff2Click = {
                        startActivity(Intent(this, Diff2Activity::class.java))
                    },
                    onOpenDraftClick = { draftId ->
                        startActivity(EditorActivity.intentForDraft(this, draftId))
                    },
                    onOpenCardClick = { cardId ->
                        CardDetailActivity.start(this, cardId)
                    },
                    continueItems = mContinueItems.value,
                )

                if (mShowNfcEnableDialogState.value) {
                    MctNfcEnableDialog(
                        onGoToSettings = {
                            mShowNfcEnableDialogState.value = false
                            startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
                        },
                        onUseEditorOnly = {
                            mShowNfcEnableDialogState.value = false
                            useAsEditorOnly(true)
                            runStartUpNode(StartUpNode.DonateDialog)
                        },
                        onExitApp = {
                            mShowNfcEnableDialogState.value = false
                            finish()
                        }
                    )
                }
            }

            RenderStartupDialogs()
        }

        initFolders()
        copyStdKeysFiles()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("donate_dialog_was_shown", mDonateDialogWasShown)
        outState.putBoolean("info_external_nfc_dialog_was_shown", mInfoExternalNfcDialogWasShown)
        outState.putBoolean("has_no_nfc", mHasNoNfc)
        outState.putParcelable("old_intent", mOldIntent)
    }

    private fun getNfcHardwareState(): NfcHardwareState {
        val adapter = NfcAdapter.getDefaultAdapter(this)
        Common.setNfcAdapter(adapter)
        return when {
            Common.useAsEditorOnly() -> NfcHardwareState.EditorOnly
            adapter == null -> NfcHardwareState.Unsupported
            !adapter.isEnabled -> NfcHardwareState.Disabled
            !Common.hasMifareClassicSupport() -> NfcHardwareState.Unsupported
            else -> NfcHardwareState.Ready
        }
    }

    private fun runStartUpNode(startUpNode: StartUpNode) {
        val sharedPref = getPreferences(Context.MODE_PRIVATE)
        val sharedEditor = sharedPref.edit()
        when (startUpNode) {
            StartUpNode.FirstUseDialog -> {
                val isFirstRun = sharedPref.getBoolean("is_first_run", true)
                if (isFirstRun) {
                    mStartupDialog.value = StartupDialog.FirstUse
                } else {
                    runStartUpNode(StartUpNode.HasNfc)
                }
            }
            StartUpNode.HasNfc -> {
                Common.setNfcAdapter(NfcAdapter.getDefaultAdapter(this))
                if (Common.getNfcAdapter() == null) {
                    mHasNoNfc = true
                    runStartUpNode(StartUpNode.HasExternalNfc)
                } else {
                    runStartUpNode(StartUpNode.HasMifareClassicSupport)
                }
            }
            StartUpNode.HasMifareClassicSupport -> {
                if (!Common.hasMifareClassicSupport() && !Common.useAsEditorOnly()) {
                    runStartUpNode(StartUpNode.HasExternalNfc)
                } else {
                    runStartUpNode(StartUpNode.HasNfcEnabled)
                }
            }
            StartUpNode.HasNfcEnabled -> {
                Common.setNfcAdapter(NfcAdapter.getDefaultAdapter(this))
                val nfcAdapter = Common.getNfcAdapter()
                if (nfcAdapter == null || !nfcAdapter.isEnabled) {
                    if (!Common.useAsEditorOnly()) {
                        mShowNfcEnableDialogState.value = true
                    } else {
                        runStartUpNode(StartUpNode.DonateDialog)
                    }
                } else {
                    useAsEditorOnly(false)
                    Common.enableNfcForegroundDispatch(this)
                    runStartUpNode(StartUpNode.DonateDialog)
                }
            }
            StartUpNode.HasExternalNfc -> {
                if (!Common.hasExternalNfcInstalled(this) && !Common.useAsEditorOnly()) {
                    if (mHasNoNfc) {
                        mStartupDialog.value = StartupDialog.InstallExternalNfc
                    } else {
                        mStartupDialog.value = StartupDialog.NoMifareSupport
                    }
                } else {
                    runStartUpNode(StartUpNode.ExternalNfcServiceRunning)
                }
            }
            StartUpNode.ExternalNfcServiceRunning -> {
                val isExternalNfcRunning = Common.isExternalNfcServiceRunning(this)
                if (isExternalNfcRunning == 0) {
                    if (!Common.useAsEditorOnly()) {
                        mStartupDialog.value = StartupDialog.StartExternalNfcService
                    } else {
                        runStartUpNode(StartUpNode.DonateDialog)
                    }
                } else if (isExternalNfcRunning == 1) {
                    useAsEditorOnly(false)
                    runStartUpNode(StartUpNode.DonateDialog)
                } else {
                    if (!Common.useAsEditorOnly() && !mInfoExternalNfcDialogWasShown) {
                        mStartupDialog.value = StartupDialog.InfoExternalNfcService
                        mInfoExternalNfcDialogWasShown = true
                    } else {
                        runStartUpNode(StartUpNode.DonateDialog)
                    }
                }
            }
            StartUpNode.DonateDialog -> {
                if (Common.IS_DONATE_VERSION || mDonateDialogWasShown) {
                    runStartUpNode(StartUpNode.HandleNewIntent)
                    return
                }
                var currentVersion = 0
                try {
                    currentVersion = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        PackageInfoCompat.getLongVersionCode(
                            packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
                        ).toInt()
                    } else {
                        @Suppress("DEPRECATION")
                        PackageInfoCompat.getLongVersionCode(
                            packageManager.getPackageInfo(packageName, 0)
                        ).toInt()
                    }
                } catch (e: NameNotFoundException) {
                    Log.d(LOG_TAG, "Version not found.")
                }
                val lastVersion = sharedPref.getInt("mct_version", currentVersion - 1)
                val showDonateDialog = sharedPref.getBoolean("show_donate_dialog", true)

                if (lastVersion < currentVersion || showDonateDialog) {
                    if (lastVersion < currentVersion) {
                        sharedEditor.putInt("mct_version", currentVersion)
                        sharedEditor.putBoolean("show_donate_dialog", true)
                        sharedEditor.apply()
                    }
                    mStartupDialog.value = StartupDialog.Donate
                    mDonateDialogWasShown = true
                } else {
                    runStartUpNode(StartUpNode.HandleNewIntent)
                }
            }
            StartUpNode.HandleNewIntent -> {
                Common.setPendingComponentName(null)
                val intent = intent
                if (intent != null && intent.action != null) {
                    val isIntentWithTag = intent.action == NfcAdapter.ACTION_TECH_DISCOVERED
                    if (isIntentWithTag && intent != mOldIntent) {
                        mOldIntent = intent
                        onNewIntent(intent)
                    }
                }
            }
        }
    }

    private fun useAsEditorOnly(useAsEditorOnly: Boolean) {
        Common.setUseAsEditorOnly(useAsEditorOnly)
        mIsEditorOnlyState.value = useAsEditorOnly
        mNfcState.value = getNfcHardwareState()
    }

    private fun setTheme() {
        val pref = Common.getPreferences()
        val themeID: Int = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            pref.getInt(Preferences.Preference.CustomAppTheme.toString(), 0)
        } else {
            pref.getInt(Preferences.Preference.CustomAppTheme.toString(), 2)
        }
        when (themeID) {
            0 -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
            1 -> AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
        }
    }

    private fun openExternalNfcMarket() {
        val uri = Uri.parse("market://details?id=eu.dedb.nfc.service")
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: ActivityNotFoundException) {
            startActivity(
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=eu.dedb.nfc.service")
                )
            )
        }
    }

    private fun continueAfterFirstRun() {
        val sharedPref = getPreferences(Context.MODE_PRIVATE)
        sharedPref.edit().putBoolean("is_first_run", false).apply()
        runStartUpNode(StartUpNode.HasNfc)
    }

    private fun useEditorOnlyAndContinue() {
        useAsEditorOnly(true)
        runStartUpNode(StartUpNode.DonateDialog)
    }

    private fun finishDonateDialog() {
        if (mDonateDontShowAgain.value) {
            getPreferences(Context.MODE_PRIVATE).edit()
                .putBoolean("show_donate_dialog", false).apply()
        }
        runStartUpNode(StartUpNode.HandleNewIntent)
    }

    @Composable
    private fun RenderStartupDialogs() {
        val primaryAlert = android.R.drawable.ic_dialog_alert
        val primaryInfo = android.R.drawable.ic_dialog_info
        when (mStartupDialog.value) {
            StartupDialog.FirstUse -> MctMessageDialog(
                titleRes = R.string.dialog_first_run_title,
                messageHtml = getString(R.string.dialog_first_run),
                iconRes = primaryAlert,
                testTag = "dialog_first_use",
                buttons = listOf(
                    MctDialogButton(R.string.action_ok, MctDialogButtonStyle.Primary) {
                        closeStartupDialog()
                        continueAfterFirstRun()
                    }
                ),
                onDismissRequest = {
                    closeStartupDialog()
                    continueAfterFirstRun()
                }
            )
            StartupDialog.NoMifareSupport -> MctMessageDialog(
                titleRes = R.string.dialog_no_mfc_support_device_title,
                messageHtml = getString(R.string.dialog_no_mfc_support_device),
                iconRes = primaryAlert,
                testTag = "dialog_no_mfc_support",
                buttons = listOf(
                    MctDialogButton(R.string.action_install_external_nfc, MctDialogButtonStyle.Primary) {
                        openExternalNfcMarket()
                    },
                    MctDialogButton(R.string.action_editor_only) {
                        closeStartupDialog()
                        useEditorOnlyAndContinue()
                    },
                    MctDialogButton(R.string.action_exit_app, MctDialogButtonStyle.Danger) {
                        closeStartupDialog()
                        finish()
                    }
                ),
                onDismissRequest = {
                    closeStartupDialog()
                    finish()
                }
            )
            StartupDialog.InstallExternalNfc -> MctMessageDialog(
                titleRes = R.string.dialog_no_nfc_support_title,
                messageHtml = getString(R.string.dialog_no_nfc_support),
                iconRes = primaryAlert,
                testTag = "dialog_install_external_nfc",
                buttons = listOf(
                    MctDialogButton(R.string.action_install_external_nfc, MctDialogButtonStyle.Primary) {
                        openExternalNfcMarket()
                    },
                    MctDialogButton(R.string.action_editor_only) {
                        closeStartupDialog()
                        useEditorOnlyAndContinue()
                    },
                    MctDialogButton(R.string.action_exit_app, MctDialogButtonStyle.Danger) {
                        closeStartupDialog()
                        finish()
                    }
                ),
                onDismissRequest = {
                    closeStartupDialog()
                    finish()
                }
            )
            StartupDialog.StartExternalNfcService -> MctMessageDialog(
                titleRes = R.string.dialog_start_external_nfc_title,
                messageHtml = getString(R.string.dialog_start_external_nfc),
                iconRes = primaryAlert,
                testTag = "dialog_start_external_nfc",
                buttons = listOf(
                    MctDialogButton(R.string.action_start_external_nfc, MctDialogButtonStyle.Primary) {
                        useAsEditorOnly(true)
                        Common.openApp(this@MainMenu, "eu.dedb.nfc.service")
                    },
                    MctDialogButton(R.string.action_editor_only) {
                        closeStartupDialog()
                        useEditorOnlyAndContinue()
                    },
                    MctDialogButton(R.string.action_exit_app, MctDialogButtonStyle.Danger) {
                        closeStartupDialog()
                        finish()
                    }
                ),
                onDismissRequest = {
                    closeStartupDialog()
                    finish()
                }
            )
            StartupDialog.InfoExternalNfcService -> MctMessageDialog(
                titleRes = R.string.dialog_info_external_nfc_title,
                messageHtml = getString(R.string.dialog_info_external_nfc),
                iconRes = primaryAlert,
                testTag = "dialog_info_external_nfc",
                buttons = listOf(
                    MctDialogButton(R.string.action_external_nfc_is_running, MctDialogButtonStyle.Primary) {
                        closeStartupDialog()
                        runStartUpNode(StartUpNode.DonateDialog)
                    },
                    MctDialogButton(R.string.action_start_external_nfc) {
                        Common.openApp(this@MainMenu, "eu.dedb.nfc.service")
                    },
                    MctDialogButton(R.string.action_editor_only) {
                        closeStartupDialog()
                        useEditorOnlyAndContinue()
                    }
                ),
                onDismissRequest = {
                    closeStartupDialog()
                    useEditorOnlyAndContinue()
                }
            )
            StartupDialog.Donate -> MctDonateDialog(
                showAgainChecked = mDonateDontShowAgain.value,
                onShowAgainChange = { mDonateDontShowAgain.value = it },
                onDismissRequest = {
                    closeStartupDialog()
                    finishDonateDialog()
                }
            )
            null -> Unit
        }
    }

    private fun closeStartupDialog() {
        mStartupDialog.value = null
    }
    @SuppressLint("ApplySharedPref")
    private fun initFolders() {
        var path = Common.getFile(Common.KEYS_DIR)
        if (!path.exists() && !path.mkdirs()) {
            Log.e(LOG_TAG, "Error while creating '" + Common.HOME_DIR + "/" + Common.KEYS_DIR + "' directory.")
            return
        }

        path = Common.getFile(Common.DUMPS_DIR)
        if (!path.exists() && !path.mkdirs()) {
            Log.e(LOG_TAG, "Error while creating '" + Common.HOME_DIR + "/" + Common.DUMPS_DIR + "' directory.")
            return
        }

        path = Common.getFile(Common.TMP_DIR)
        if (!path.exists() && !path.mkdirs()) {
            Log.e(LOG_TAG, "Error while creating '" + Common.HOME_DIR + Common.TMP_DIR + "' directory.")
            return
        }
        val tmpFiles = path.listFiles()
        if (tmpFiles != null) {
            for (file in tmpFiles) {
                file.delete()
            }
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu_functions, menu)
        return true
    }

    override fun onCreateContextMenu(menu: ContextMenu, v: View, menuInfo: ContextMenuInfo?) {
        super.onCreateContextMenu(menu, v, menuInfo)
        val inflater = menuInflater
        menu.setHeaderTitle(R.string.dialog_tools_menu_title)
        menu.setHeaderIcon(android.R.drawable.ic_menu_preferences)
        inflater.inflate(R.menu.tools, menu)
        menu.findItem(R.id.menuMainTagInfo).isEnabled = !Common.useAsEditorOnly()
        menu.findItem(R.id.menuMainCloneUidTool).isEnabled = !Common.useAsEditorOnly()
    }

    override fun onResume() {
        super.onResume()
        useAsEditorOnly(Common.useAsEditorOnly())
        mNfcState.value = getNfcHardwareState()
        refreshContinueItems()
        runStartUpNode(StartUpNode.FirstUseDialog)
        try {
            androidx.core.content.ContextCompat.registerReceiver(
                this,
                mNfcStateReceiver,
                android.content.IntentFilter(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED),
                androidx.core.content.ContextCompat.RECEIVER_EXPORTED
            )
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Failed to register NFC state receiver", e)
        }
    }

    /**
     * P24.4：聚合最近草稿与最近资料卡片，数据只在 IO 线程读取；失败时静默隐藏入口，
     * 不影响首页的 NFC 与其余工作流。
     */
    private fun refreshContinueItems() {
        val appContext = applicationContext
        lifecycleScope.launch {
            val items = withContext(Dispatchers.IO) {
                runCatching { loadContinueItems(appContext) }.getOrDefault(emptyList())
            }
            mContinueItems.value = items
        }
    }

    private suspend fun loadContinueItems(context: Context): List<HomeContinueItem> {
        val timeFormat = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
        val drafts = EditorDraftStore(context).list().map { draft ->
            val title = draft.title.ifBlank { context.getString(R.string.p24_home_continue_draft) }
            val subtitle = context.getString(
                R.string.p24_home_continue_draft_meta,
                draft.blockCount.toString(),
                timeFormat.format(Date(draft.updatedAt))
            )
            TimedContinueItem(
                timestamp = draft.updatedAt,
                item = HomeContinueItem(HomeContinueKind.DRAFT, draft.id, title, subtitle)
            )
        }
        val cards = runCatching {
            LibraryDatabaseProvider.get(context).cardDao().getAllActive()
        }.getOrDefault(emptyList()).filter { it.deletedAt == null }.map { card ->
            val type = CardType.fromName(card.cardType)
            val typeLabel = if (type == CardType.UNKNOWN) {
                context.getString(R.string.p24_card_kind_unknown)
            } else {
                type.label
            }
            val subtitle = if (card.sectorCount != null) {
                context.getString(
                    R.string.p24_home_continue_card_meta,
                    typeLabel,
                    card.sectorCount.toString()
                )
            } else {
                context.getString(
                    R.string.p24_home_continue_card_meta_unknown,
                    typeLabel
                )
            }
            TimedContinueItem(
                timestamp = maxOf(card.lastAccessedAt ?: 0L, card.updatedAt),
                item = HomeContinueItem(HomeContinueKind.CARD, card.id, card.name, subtitle)
            )
        }
        return (drafts + cards)
            .sortedByDescending { it.timestamp }
            .take(2)
            .map { it.item }
    }

    private data class TimedContinueItem(
        val timestamp: Long,
        val item: HomeContinueItem
    )

    override fun onPause() {
        super.onPause()
        Common.disableNfcForegroundDispatch(this)
        try {
            unregisterReceiver(mNfcStateReceiver)
        } catch (e: Exception) {
            // Receiver might not be registered
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val pendingTarget = Common.getPendingComponentName()
        if (pendingTarget != null) {
            // Never forward an externally supplied Intent object. Rebuild the one
            // NFC dispatch we support and retain only the Parcelable Tag extra.
            if (pendingTarget.packageName == packageName) {
                val tag = IntentCompat.getParcelableExtra(
                    intent, NfcAdapter.EXTRA_TAG, Tag::class.java
                )
                if (tag != null) {
                    val forwarded = Intent(NfcAdapter.ACTION_TECH_DISCOVERED)
                        .setComponent(pendingTarget)
                        .putExtra(NfcAdapter.EXTRA_TAG, tag)
                    startActivity(forwarded)
                }
            }
        } else {
            val typeCheck = Common.treatAsNewTag(intent, this)
            if (typeCheck == -1 || typeCheck == -2) {
                val i = Intent(this, TagInfoTool::class.java)
                startActivity(i)
            }
        }
    }

    @Suppress("UNUSED_PARAMETER")
    fun onShowReadTag(view: View? = null) {
        val intent = Intent(this, ReadTag::class.java)
        startActivity(intent)
    }

    @Suppress("UNUSED_PARAMETER")
    fun onShowWriteTag(view: View? = null) {
        val intent = Intent(this, WriteTag::class.java)
        startActivity(intent)
    }

    @Suppress("UNUSED_PARAMETER")
    fun onShowHelp(view: View? = null) {
        val intent = Intent(this, HelpAndInfo::class.java)
        startActivity(intent)
    }


    @Suppress("UNUSED_PARAMETER")
    fun onOpenTagDumpEditor(view: View? = null) {
        val file = Common.getFile(Common.DUMPS_DIR)
        val files = file.listFiles()
        if (file.isDirectory && (files == null || files.isEmpty())) {
            Toast.makeText(this, R.string.info_no_dumps, Toast.LENGTH_LONG).show()
        }
        val intent = Intent(this, FileChooser::class.java)
        intent.putExtra(FileChooser.EXTRA_DIR, file.absolutePath)
        intent.putExtra(FileChooser.EXTRA_TITLE, getString(R.string.text_open_dump_title))
        intent.putExtra(FileChooser.EXTRA_BUTTON_TEXT, getString(R.string.action_open_dump_file))
        @Suppress("DEPRECATION")
        startActivityForResult(intent, FILE_CHOOSER_DUMP_FILE)
    }

    @Suppress("UNUSED_PARAMETER")
    fun onOpenKeyEditor(view: View? = null) {
        val intent = Intent(this, FileChooser::class.java)
        intent.putExtra(FileChooser.EXTRA_DIR, Common.getFile(Common.KEYS_DIR).absolutePath)
        intent.putExtra(FileChooser.EXTRA_TITLE, getString(R.string.text_open_key_file_title))
        intent.putExtra(FileChooser.EXTRA_BUTTON_TEXT, getString(R.string.action_open_key_file))
        intent.putExtra(FileChooser.EXTRA_ALLOW_NEW_FILE, true)
        @Suppress("DEPRECATION")
        startActivityForResult(intent, FILE_CHOOSER_KEY_FILE)
    }

    private fun onShowPreferences() {
        val intent = Intent(this, Preferences::class.java)
        startActivity(intent)
    }

    /** Release 变体通过清单覆盖剔除实验组件，此时不展示对应入口。 */
    private fun isActivityDeclared(clazz: Class<*>): Boolean = try {
        packageManager.getActivityInfo(android.content.ComponentName(this, clazz), 0)
        true
    } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
        false
    }

    private fun onShowAboutDialog() {
        mShowAboutDialogState.value = true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.menuMainPreferences -> {
                onShowPreferences()
                true
            }
            R.id.menuMainAbout -> {
                onShowAboutDialog()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    override fun onContextItemSelected(item: MenuItem): Boolean {
        val intent: Intent
        when (item.itemId) {
            R.id.menuMainTagInfo -> {
                intent = Intent(this, TagInfoTool::class.java)
                startActivity(intent)
                return true
            }
            R.id.menuMainValueBlockTool -> {
                intent = Intent(this, ValueBlockTool::class.java)
                startActivity(intent)
                return true
            }
            R.id.menuMainAccessConditionTool -> {
                intent = Intent(this, AccessConditionTool::class.java)
                startActivity(intent)
                return true
            }
            R.id.menuMainDiffTool -> {
                intent = Intent(this, DiffTool::class.java)
                startActivity(intent)
                return true
            }
            R.id.menuMainBccTool -> {
                intent = Intent(this, BccTool::class.java)
                startActivity(intent)
                return true
            }
            R.id.menuMainCloneUidTool -> {
                intent = Intent(this, CloneUidTool::class.java)
                startActivity(intent)
                return true
            }
            R.id.menuMainImportExportTool -> {
                intent = Intent(this, ImportExportTool::class.java)
                startActivity(intent)
                return true
            }
            R.id.menuMainUidLogTool -> {
                intent = Intent(this, UidLogTool::class.java)
                startActivity(intent)
                return true
            }
            R.id.menuMainDataConversionTool -> {
                intent = Intent(this, DataConversionTool::class.java)
                startActivity(intent)
                return true
            }
            else -> return super.onContextItemSelected(item)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            FILE_CHOOSER_DUMP_FILE -> {
                if (resultCode == Activity.RESULT_OK && data != null) {
                    val intent = Intent(this, DumpEditor::class.java)
                    intent.putExtra(FileChooser.EXTRA_CHOSEN_FILE, data.getStringExtra(FileChooser.EXTRA_CHOSEN_FILE))
                    startActivity(intent)
                }
            }
            FILE_CHOOSER_KEY_FILE -> {
                if (resultCode == Activity.RESULT_OK && data != null) {
                    val intent = Intent(this, KeyEditor::class.java)
                    intent.putExtra(FileChooser.EXTRA_CHOSEN_FILE, data.getStringExtra(FileChooser.EXTRA_CHOSEN_FILE))
                    startActivity(intent)
                }
            }
        }
    }

    private fun copyStdKeysFiles() {
        val assetManager = assets
        try {
            val keyList = assetManager.list(Common.KEYS_DIR) ?: return
            for (file in keyList) {
                val filePath = Common.KEYS_DIR + "/" + file
                val target = Common.getFile(filePath)
                // 只补缺失的内置密钥文件：用户可能在 KeyEditor 里编辑过
                // std.keys 等文件，每次冷启动都覆盖会丢掉用户的修改。
                if (target.exists()) {
                    continue
                }
                val `in` = assetManager.open(filePath)
                val out: OutputStream = FileOutputStream(target)
                Common.copyFile(`in`, out)
                `in`.close()
                out.flush()
                out.close()
            }
        } catch (e: IOException) {
            Log.e(LOG_TAG, "Error while copying files from assets.")
        }
    }
}
