package com.mobile.call.tracking.data.di

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.mobile.call.tracking.data.remote.api.CallWebhookApi
import com.mobile.call.tracking.data.remote.api.EndpointReachabilityChecker
import com.mobile.call.tracking.data.remote.api.OkHttpEndpointReachabilityChecker
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

/**
 * Provides Retrofit/OkHttp networking configured for call webhook JSON requests
 * and multipart audio file uploads.
 * Uses [GsonBuilder.serializeNulls] so nullable location and ref_name fields are
 * explicitly transmitted in the JSON payload.
 */
@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    const val WEBHOOK_BASE_URL = "https://roneglobal.in/"

    @Provides
    @Singleton
    fun provideGson(): Gson = GsonBuilder()
        .serializeNulls()
        .create()

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30L, TimeUnit.SECONDS)
        .readTimeout(120L, TimeUnit.SECONDS)
        .writeTimeout(120L, TimeUnit.SECONDS)
        .build()

    @Provides
    @Singleton
    fun provideRetrofit(
        okHttpClient: OkHttpClient,
        gson: Gson
    ): Retrofit = Retrofit.Builder()
        .baseUrl(WEBHOOK_BASE_URL)
        .client(okHttpClient)
        .addConverterFactory(GsonConverterFactory.create(gson))
        .build()

    @Provides
    @Singleton
    fun provideCallWebhookApi(retrofit: Retrofit): CallWebhookApi =
        retrofit.create(CallWebhookApi::class.java)

    @Provides
    @Singleton
    fun provideEndpointReachabilityChecker(
        impl: OkHttpEndpointReachabilityChecker
    ): EndpointReachabilityChecker = impl
}
