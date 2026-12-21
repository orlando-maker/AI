package com.orlandonell.tailtrack.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Flights and aircraft are stored as JSON documents with just enough columns to sort. */
@Entity(tableName = "flights")
data class FlightRow(@PrimaryKey val id: String, val sortTime: Long, val json: String)

@Entity(tableName = "aircraft")
data class AircraftRow(@PrimaryKey val id: String, val sortKey: String, val json: String)

@Dao
interface FlightDao {
    @Query("SELECT * FROM flights ORDER BY sortTime DESC")
    fun observeAll(): Flow<List<FlightRow>>

    @Query("SELECT * FROM flights ORDER BY sortTime DESC")
    suspend fun all(): List<FlightRow>

    @Upsert suspend fun upsert(row: FlightRow)
    @Query("DELETE FROM flights WHERE id = :id") suspend fun delete(id: String)
    @Query("DELETE FROM flights") suspend fun deleteAll()
}

@Dao
interface AircraftDao {
    @Query("SELECT * FROM aircraft ORDER BY sortKey COLLATE NOCASE")
    fun observeAll(): Flow<List<AircraftRow>>

    @Upsert suspend fun upsert(row: AircraftRow)
    @Query("DELETE FROM aircraft WHERE id = :id") suspend fun delete(id: String)
    @Query("DELETE FROM aircraft") suspend fun deleteAll()
}

@Database(entities = [FlightRow::class, AircraftRow::class], version = 1, exportSchema = false)
abstract class TailTrackDatabase : RoomDatabase() {
    abstract fun flights(): FlightDao
    abstract fun aircraft(): AircraftDao

    companion object {
        fun create(context: Context): TailTrackDatabase =
            Room.databaseBuilder(context, TailTrackDatabase::class.java, "tailtrack.db")
                .fallbackToDestructiveMigration(false)
                .build()
    }
}
