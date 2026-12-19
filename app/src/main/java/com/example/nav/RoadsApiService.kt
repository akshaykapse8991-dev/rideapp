package com.example.nav

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query

@JsonClass(generateAdapter = true)
data class SpeedLimitsResponse(
    val speedLimits: List<RoadSpeedLimitDto>? = null,
    val snappedPoints: List<SnappedPointDto>? = null
)

@JsonClass(generateAdapter = true)
data class RoadSpeedLimitDto(
    val placeId: String? = null,
    val speedLimit: Double? = null,
    val units: String? = null
)

@JsonClass(generateAdapter = true)
data class SnappedPointDto(
    val location: SnappedLocationDto? = null,
    val originalIndex: Int? = null,
    val placeId: String? = null
)

@JsonClass(generateAdapter = true)
data class SnappedLocationDto(
    val latitude: Double? = null,
    val longitude: Double? = null
)

/**
 * Google Maps Roads API (Speed Limits) Retrofit client.
 * https://roads.googleapis.com/v1/speedLimits?path=lat,lng&units=KPH|MPH&key=API_KEY
 */
interface RoadsApiService {

    @GET("v1/speedLimits")
    suspend fun getSpeedLimits(
        @Query("path") path: String,
        @Query("units") units: String = "KPH",
        @Query("key") apiKey: String
    ): SpeedLimitsResponse

    companion object {
        fun create(): RoadsApiService {
            val moshi = Moshi.Builder()
                .addLast(KotlinJsonAdapterFactory())
                .build()
            val client = OkHttpClient.Builder()
                .addInterceptor(
                    HttpLoggingInterceptor().apply {
                        level = HttpLoggingInterceptor.Level.BASIC
                    }
                )
                .build()
            return Retrofit.Builder()
                .baseUrl("https://roads.googleapis.com/")
                .client(client)
                .addConverterFactory(MoshiConverterFactory.create(moshi))
                .build()
                .create(RoadsApiService::class.java)
        }
    }
}
