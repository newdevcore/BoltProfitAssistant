package ro.boltprofit.assistant.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [RideRecord::class, HotspotSampleEntity::class, TripRecorderSessionEntity::class, TripRoutePointEntity::class, HotspotWaitSampleEntity::class], version = 9, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun rideDao(): RideDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE rides ADD COLUMN platform TEXT NOT NULL DEFAULT 'BOLT'")
            }
        }
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE rides ADD COLUMN decisionStatus TEXT NOT NULL DEFAULT 'NECONFIRMATA'")
            }
        }
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE rides ADD COLUMN isExclusive INTEGER NOT NULL DEFAULT 0")
            }
        }
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE rides ADD COLUMN pickupAddress TEXT")
                db.execSQL("ALTER TABLE rides ADD COLUMN destinationAddress TEXT")
            }
        }
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE rides ADD COLUMN serviceType TEXT NOT NULL DEFAULT 'STANDARD'")
            }
        }
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS hotspot_samples (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "latitude REAL NOT NULL, longitude REAL NOT NULL, " +
                        "timestamp INTEGER NOT NULL, valueLeiPerKm REAL NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_hotspot_samples_timestamp ON hotspot_samples(timestamp)")
            }
        }


        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS trip_recorder_sessions (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "rideRecordId INTEGER NOT NULL, tripCode TEXT NOT NULL, platform TEXT NOT NULL, " +
                        "pickupAddress TEXT, destinationAddress TEXT, pickupLatitude REAL, pickupLongitude REAL, " +
                        "destinationLatitude REAL, destinationLongitude REAL, consentConfirmedAt INTEGER NOT NULL, " +
                        "startedAt INTEGER, completedAt INTEGER, audioPath TEXT, transcriptPath TEXT, " +
                        "status TEXT NOT NULL, failureReason TEXT)"
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_trip_recorder_sessions_rideRecordId ON trip_recorder_sessions(rideRecordId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_trip_recorder_sessions_startedAt ON trip_recorder_sessions(startedAt)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS trip_route_points (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, sessionId INTEGER NOT NULL, " +
                        "latitude REAL NOT NULL, longitude REAL NOT NULL, accuracyMeters REAL NOT NULL, " +
                        "speedMetersPerSecond REAL, capturedAt INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_trip_route_points_sessionId_capturedAt ON trip_route_points(sessionId, capturedAt)")
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS hotspot_wait_samples (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "latitude REAL NOT NULL, longitude REAL NOT NULL, timestamp INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_hotspot_wait_samples_timestamp ON hotspot_wait_samples(timestamp)")
            }
        }

        @Volatile private var INSTANCE: AppDatabase? = null

        fun get(context: Context): AppDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "bolt_profit.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
                .build().also { INSTANCE = it }
        }
    }
}
