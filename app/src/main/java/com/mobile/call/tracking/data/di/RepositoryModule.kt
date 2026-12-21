package com.mobile.call.tracking.data.di

import com.mobile.call.tracking.data.repository.AppSettingsRepositoryImpl
import com.mobile.call.tracking.data.repository.CallLogRepositoryImpl
import com.mobile.call.tracking.data.repository.CallSyncRepositoryImpl
import com.mobile.call.tracking.data.repository.RecordingRepositoryImpl
import com.mobile.call.tracking.domain.repository.AppSettingsRepository
import com.mobile.call.tracking.domain.repository.CallLogRepository
import com.mobile.call.tracking.domain.repository.CallSyncRepository
import com.mobile.call.tracking.domain.repository.RecordingRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt bindings connecting domain repository interfaces to their implementations.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindCallLogRepository(
        impl: CallLogRepositoryImpl
    ): CallLogRepository

    @Binds
    @Singleton
    abstract fun bindRecordingRepository(
        impl: RecordingRepositoryImpl
    ): RecordingRepository

    @Binds
    @Singleton
    abstract fun bindAppSettingsRepository(
        impl: AppSettingsRepositoryImpl
    ): AppSettingsRepository

    @Binds
    @Singleton
    abstract fun bindCallSyncRepository(
        impl: CallSyncRepositoryImpl
    ): CallSyncRepository
}
