package com.storemanager.afada.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        UserAccountEntity::class,
        StoreDatabaseEntity::class,
        ProductEntity::class,
        ProductUnitEntity::class,
        CustomerEntity::class,
        OrderEntity::class,
        OrderItemEntity::class,
        DebtTransactionEntity::class,
        CashflowTransactionEntity::class,
        EmployeeEntity::class,
        AttendanceRecordEntity::class,
        StoreShareInviteEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun storeDao(): StoreDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cashflow_transactions` (
                        `transId` TEXT NOT NULL,
                        `dbId` TEXT NOT NULL,
                        `date` INTEGER NOT NULL,
                        `type` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `amount` REAL NOT NULL,
                        `paymentMethod` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        `refOrderId` TEXT NOT NULL,
                        PRIMARY KEY(`transId`)
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `store_databases` ADD COLUMN `isOwner` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `store_databases` ADD COLUMN `canSell` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `store_databases` ADD COLUMN `canSettings` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `store_databases` ADD COLUMN `canDatabase` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `store_databases` ADD COLUMN `sharedByEmail` TEXT NOT NULL DEFAULT ''")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `employees` (
                        `employeeId` TEXT NOT NULL,
                        `dbId` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `phone` TEXT NOT NULL,
                        `role` TEXT NOT NULL,
                        `dailyWage` REAL NOT NULL,
                        `isActive` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`employeeId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `attendance_records` (
                        `recordId` TEXT NOT NULL,
                        `dbId` TEXT NOT NULL,
                        `employeeId` TEXT NOT NULL,
                        `employeeName` TEXT NOT NULL,
                        `dateKey` TEXT NOT NULL,
                        `checkInTime` TEXT NOT NULL,
                        `checkOutTime` TEXT NOT NULL,
                        `workUnits` REAL NOT NULL,
                        `overtimeHours` REAL NOT NULL,
                        `note` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`recordId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `store_share_invites` (
                        `shareId` TEXT NOT NULL,
                        `spreadsheetId` TEXT NOT NULL,
                        `spreadsheetUrl` TEXT NOT NULL,
                        `dbName` TEXT NOT NULL,
                        `ownerEmail` TEXT NOT NULL,
                        `targetEmail` TEXT NOT NULL,
                        `shareCode` TEXT NOT NULL,
                        `canSell` INTEGER NOT NULL,
                        `canSettings` INTEGER NOT NULL,
                        `canDatabase` INTEGER NOT NULL,
                        `expiresAt` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`shareId`)
                    )
                    """.trimIndent()
                )

                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_orders_db_date` ON `orders` (`dbId`, `orderDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_order_items_db_order` ON `order_items` (`dbId`, `orderId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_cashflow_db_date` ON `cashflow_transactions` (`dbId`, `date`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_employees_db` ON `employees` (`dbId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_attendance_db_date` ON `attendance_records` (`dbId`, `dateKey`)")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "afada_beverage_store.db"
                ).addMigrations(MIGRATION_3_4, MIGRATION_4_5)
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
