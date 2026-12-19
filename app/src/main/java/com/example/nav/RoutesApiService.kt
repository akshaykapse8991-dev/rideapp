package com.example.nav

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST

@JsonClass(generateAdapter = true)
data class ComputeRoutesRequest(
    val origin: RouteWaypoint,
    val destination: RouteWaypoint,
    val travelMode: String = "TWO_WHEELER",
    val routingPreference: String = "TRAFFIC_AWARE",
    val routeModifiers: RouteModifiers = RouteModifiers(),
    val languageCode: String = "en-US",
    val units: String = "METRIC"
)

@JsonClass(generateAdapter = true)
data class RouteWaypoint(
    val location: RouteLocationWrapper
)

@JsonClass(generateAdapter = true)
data class RouteLocationWrapper(
    val latLng: RouteLatLng
)

@JsonClass(generateAdapter = true)
data class RouteLatLng(
    val latitude: Double,
    val longitude: Double
)

@JsonClass(generateAdapter = true)
data class RouteModifiers(
    val avoidTolls: Boolean = false,
    val avoidHighways: Boolean = false
)

@JsonClass(generateAdapter = true)
data class ComputeRoutesResponse(
    val routes: List<ComputedRoute>? = null
)

@JsonClass(generateAdapter = true)
data class ComputedRoute(
    val distanceMeters: Int? = null,
    val duration: String? = null,
    val polyline: RoutePolyline? = null,
    val legs: List<RouteLeg>? = null
)

@JsonClass(generateAdapter = true)
data class RoutePolyline(
    val encodedPolyline: String? = null
)

@JsonClass(generateAdapter = true)
data class RouteLeg(
    val distanceMeters: Int? = null,
    val duration: String? = null,
    val steps: List<RouteStepDto>? = null
)

@JsonClass(generateAdapter = true)
data class RouteStepDto(
    val distanceMeters: Int? = null,
    val staticDuration: String? = null,
    val polyline: RoutePolyline? = null,
    val startLocation: RouteLocationWrapper? = null,
    val endLocation: RouteLocationWrapper? = null,
    val navigationInstruction: NavigationInstructionDto? = null
)

@JsonClass(generateAdapter = true)
data class NavigationInstructionDto(
    val maneuver: String? = null,
    val instructions: String? = null
)

interface RoutesApiService {
    @POST("directions/v2:computeRoutes")
    suspend fun computeRoutes(
        @Header("X-Goog-Api-Key") apiKey: String,
        @Header("X-Goog-FieldMask") fieldMask: String =
            "routes.duration,routes.distanceMeters,routes.polyline.encodedPolyline,routes.legs.steps.distanceMeters,routes.legs.steps.staticDuration,routes.legs.steps.navigationInstruction,routes.legs.steps.startLocation,routes.legs.steps.endLocation",
        @Body request: ComputeRoutesRequest
    ): ComputeRoutesResponse

    companion object {
        fun create(): RoutesApiService {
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
                .baseUrl("https://routes.googleapis.com/")
                .client(client)
                .addConverterFactory(MoshiConverterFactory.create(moshi))
                .build()
                .create(RoutesApiService::class.java)
        }
    }
}
