package com.mobile.call.tracking.tracking.di

import com.mobile.call.tracking.tracking.AndroidCallLogObserverRegistrar
import com.mobile.call.tracking.tracking.AndroidCallLogReader
import com.mobile.call.tracking.tracking.AndroidSimInfoProvider
import com.mobile.call.tracking.tracking.CallLogObserverRegistrar
import com.mobile.call.tracking.tracking.CallLogReader
import com.mobile.call.tracking.tracking.SimInfoProvider
import com.mobile.call.tracking.tracking.SyncStatusStore
import com.mobile.call.tracking.tracking.WebhookSyncRecorder
import com.mobile.call.tracking.tracking.location.AndroidCallLocationProvider
import com.mobile.call.tracking.tracking.location.CallLocationProvider
import com.mobile.call.tracking.worker.CallLogWorkScheduler
import com.mobile.call.tracking.worker.CallSyncScheduler
import com.mobile.call.tracking.worker.WorkManagerCallLogScheduler
import com.mobile.call.tracking.worker.WorkManagerCallSyncScheduler
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt module binding call-tracking and WorkManager system integrations.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class TrackingModule {

    @Binds
    @Singleton
    abstract fun bindCallLogReader(impl: AndroidCallLogReader): CallLogReader

    @Binds
    @Singleton
    abstract fun bindCallLogObserverRegistrar(
        impl: AndroidCallLogObserverRegistrar
    ): CallLogObserverRegistrar

    @Binds
    @Singleton
    abstract fun bindCallLogWorkScheduler(
        impl: WorkManagerCallLogScheduler
    ): CallLogWorkScheduler

    @Binds
    @Singleton
    abstract fun bindCallLocationProvider(
        impl: AndroidCallLocationProvider
    ): CallLocationProvider

    @Binds
    @Singleton
    abstract fun bindCallSyncScheduler(
        impl: WorkManagerCallSyncScheduler
    ): CallSyncScheduler

    @Binds
    @Singleton
    abstract fun bindWebhookSyncRecorder(
        impl: SyncStatusStore
    ): WebhookSyncRecorder

    @Binds
    @Singleton
    abstract fun bindSimInfoProvider(
        impl: AndroidSimInfoProvider
    ): SimInfoProvider
}
