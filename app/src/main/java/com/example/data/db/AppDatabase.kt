package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SubscriptionEntity::class,
        CustomServerEntity::class,
        ProbeLogEntity::class
    ],
    version = 7,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun subscriptionDao(): SubscriptionDao
    abstract fun customServerDao(): CustomServerDao
    abstract fun probeLogDao(): ProbeLogDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE custom_servers ADD COLUMN lastGeminiOk INTEGER")
                db.execSQL("ALTER TABLE custom_servers ADD COLUMN lastGeminiDetail TEXT")
                db.execSQL("ALTER TABLE probe_logs ADD COLUMN geminiOk INTEGER")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE custom_servers ADD COLUMN lastYoutubeLatencyMs INTEGER")
                db.execSQL("ALTER TABLE custom_servers ADD COLUMN lastTelegramLatencyMs INTEGER")
                db.execSQL("ALTER TABLE custom_servers ADD COLUMN lastGeminiLatencyMs INTEGER")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE custom_servers ADD COLUMN isFavorite INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE subscriptions ADD COLUMN uploadBytes INTEGER")
                db.execSQL("ALTER TABLE subscriptions ADD COLUMN downloadBytes INTEGER")
                db.execSQL("ALTER TABLE subscriptions ADD COLUMN totalBytes INTEGER")
                db.execSQL("ALTER TABLE subscriptions ADD COLUMN expireAtSec INTEGER")
                db.execSQL("ALTER TABLE subscriptions ADD COLUMN announce TEXT")
                db.execSQL("ALTER TABLE subscriptions ADD COLUMN announceUrl TEXT")
                db.execSQL("ALTER TABLE subscriptions ADD COLUMN supportUrl TEXT")
                db.execSQL("ALTER TABLE subscriptions ADD COLUMN webPageUrl TEXT")
                db.execSQL("ALTER TABLE subscriptions ADD COLUMN updateIntervalHours INTEGER")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE custom_servers ADD COLUMN isArchived INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE custom_servers ADD COLUMN archivedAtMs INTEGER")
                db.execSQL("ALTER TABLE custom_servers ADD COLUMN lastOkMs INTEGER")
                db.execSQL("ALTER TABLE custom_servers ADD COLUMN consecutiveArchiveFails INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE custom_servers ADD COLUMN lastArchiveFailMs INTEGER")
                db.execSQL("ALTER TABLE custom_servers ADD COLUMN endpointFingerprint TEXT")
                db.execSQL("ALTER TABLE custom_servers ADD COLUMN originSubscriptionName TEXT")
                db.execSQL("ALTER TABLE custom_servers ADD COLUMN isPinnedInArchive INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE custom_servers ADD COLUMN lastAdStatus TEXT")
                db.execSQL("ALTER TABLE custom_servers ADD COLUMN lastGoogleCountry TEXT")
                db.execSQL("ALTER TABLE custom_servers ADD COLUMN lastAdDetail TEXT")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "v2failover.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
