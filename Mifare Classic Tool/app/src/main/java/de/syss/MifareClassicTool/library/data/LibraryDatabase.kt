package de.syss.MifareClassicTool.library.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 卡片资料库数据库。
 *
 * 版本策略：
 * - v1：初始 schema（资料条目、快照、标签、分组、交叉表、元数据）。
 * - v2：`cards.last_backup_at`，记录卡片最近一次纳入加密备份的时间。
 *
 * 迁移必须是可执行的真实迁移，**不使用** fallbackToDestructiveMigration。
 */
@Database(
    entities = [
        CardEntity::class,
        SnapshotEntity::class,
        TagEntity::class,
        CardTagCrossRef::class,
        FolderEntity::class,
        MetaEntity::class
    ],
    version = LibraryDatabase.VERSION,
    exportSchema = true
)
abstract class LibraryDatabase : RoomDatabase() {

    abstract fun cardDao(): CardDao
    abstract fun snapshotDao(): SnapshotDao
    abstract fun tagDao(): TagDao
    abstract fun folderDao(): FolderDao
    abstract fun cardTagDao(): CardTagDao
    abstract fun metaDao(): MetaDao

    companion object {
        const val VERSION = 2
        const val DB_NAME = "card-library.db"

        /** v1 → v2：新增 `cards.last_backup_at`。 */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cards ADD COLUMN last_backup_at INTEGER")
            }
        }

        fun build(context: Context): LibraryDatabase =
            Room.databaseBuilder(context.applicationContext, LibraryDatabase::class.java, DB_NAME)
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}

/**
 * 进程内单例持有者。使用应用 Context，避免 Activity 泄漏。
 */
object LibraryDatabaseProvider {

    @Volatile
    private var instance: LibraryDatabase? = null

    fun get(context: Context): LibraryDatabase =
        instance ?: synchronized(this) {
            instance ?: LibraryDatabase.build(context).also { instance = it }
        }

    /** 仅供测试注入（内存数据库 / 临时文件库）。 */
    fun overrideForTest(db: LibraryDatabase?) {
        instance = db
    }
}
