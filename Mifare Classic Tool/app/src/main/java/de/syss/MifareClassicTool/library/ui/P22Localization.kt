package de.syss.MifareClassicTool.library.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import de.syss.MifareClassicTool.R
import de.syss.MifareClassicTool.library.domain.CardSort
import de.syss.MifareClassicTool.library.domain.CardType
import de.syss.MifareClassicTool.library.domain.DateFilter
import de.syss.MifareClassicTool.library.domain.SnapshotSource
import de.syss.MifareClassicTool.library.domain.SizeFilter

/** Resolves user-facing P22 text from resources in the active locale. */
@Composable
internal fun tr(@StringRes id: Int, vararg args: Any): String =
    LocalContext.current.resources.getString(id, *args)

@Composable
internal fun cardCapacitySummary(cardTypeName: String?, sectorCount: Int?): String {
    val type = CardType.fromName(cardTypeName)
    val sectors = sectorCount ?: type.sectors
    return when {
        sectors == null -> tr(R.string.p22_capacity_unknown_type)
        type == CardType.UNKNOWN -> tr(R.string.p22_capacity_sectors_unconfirmed, sectors)
        else -> tr(R.string.p22_capacity_summary, type.label, sectors, type.blocks ?: 0)
    }
}

@Composable
internal fun snapshotSourceLabel(rawName: String?): String = when (SnapshotSource.entries.firstOrNull { it.name == rawName }) {
    SnapshotSource.LIBRARY_CREATE -> tr(R.string.p24_snapshot_source_library_create)
    SnapshotSource.IMPORT_FILE -> tr(R.string.p24_snapshot_source_import_file)
    SnapshotSource.MIGRATION -> tr(R.string.p24_snapshot_source_migration)
    SnapshotSource.MANUAL_SNAPSHOT -> tr(R.string.p24_snapshot_source_manual_snapshot)
    SnapshotSource.SAVE_VERSION -> tr(R.string.p24_snapshot_source_save_version)
    SnapshotSource.RESTORE -> tr(R.string.p24_snapshot_source_restore)
    null -> rawName.orEmpty()
}

@Composable
internal fun cardSortLabel(sort: CardSort): String = when (sort) {
    CardSort.UPDATED_DESC -> tr(R.string.p22_sort_updated_desc)
    CardSort.CREATED_DESC -> tr(R.string.p22_sort_created_desc)
    CardSort.ACCESSED_DESC -> tr(R.string.p22_sort_accessed_desc)
    CardSort.NAME_ASC -> tr(R.string.p22_sort_name_asc)
    CardSort.NAME_DESC -> tr(R.string.p22_sort_name_desc)
    CardSort.SIZE_DESC -> tr(R.string.p22_sort_size_desc)
    CardSort.SIZE_ASC -> tr(R.string.p22_sort_size_asc)
    CardSort.TYPE_ASC -> tr(R.string.p22_sort_type_asc)
    CardSort.UPDATED_ASC -> tr(R.string.p22_sort_updated_asc)
}

@Composable
internal fun sizeFilterLabel(filter: SizeFilter): String = when (filter) {
    SizeFilter.ANY -> tr(R.string.p22_size_any)
    SizeFilter.TINY -> tr(R.string.p22_size_tiny)
    SizeFilter.SMALL -> tr(R.string.p22_size_small)
    SizeFilter.MEDIUM -> tr(R.string.p22_size_medium)
    SizeFilter.LARGE -> tr(R.string.p22_size_large)
}

@Composable
internal fun dateFilterLabel(filter: DateFilter): String = when (filter) {
    DateFilter.ANY -> tr(R.string.p22_date_any)
    DateFilter.LAST_DAY -> tr(R.string.p22_date_day)
    DateFilter.LAST_WEEK -> tr(R.string.p22_date_week)
    DateFilter.LAST_MONTH -> tr(R.string.p22_date_month)
    DateFilter.LAST_QUARTER -> tr(R.string.p22_date_quarter)
}
