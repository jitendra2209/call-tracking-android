package com.mobile.call.tracking.recording.di

import com.mobile.call.tracking.recording.AndroidAudioUploadPreparer
import com.mobile.call.tracking.recording.AndroidRecordingFileValidator
import com.mobile.call.tracking.recording.AudioUploadPreparer
import com.mobile.call.tracking.recording.CallRecordingAutoImporter
import com.mobile.call.tracking.recording.CallRecordingProvider
import com.mobile.call.tracking.recording.RecordingDiscoveryManager
import com.mobile.call.tracking.recording.RecordingFileManager
import com.mobile.call.tracking.recording.RecordingFileStorage
import com.mobile.call.tracking.recording.RecordingFileValidator
import com.mobile.call.tracking.recording.providers.AndroidDialerInfoProvider
import com.mobile.call.tracking.recording.providers.DialerInfoProvider
import com.mobile.call.tracking.recording.providers.UnsupportedRecordingProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt module providing recording capability detection, validation,
 * and provider abstractions.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class RecordingModule {

    @Binds
    @Singleton
    abstract fun bindRecordingFileValidator(
        impl: AndroidRecordingFileValidator
    ): RecordingFileValidator

    @Binds
    @Singleton
    abstract fun bindCallRecordingProvider(
        impl: UnsupportedRecordingProvider
    ): CallRecordingProvider

    @Binds
    @Singleton
    abstract fun bindRecordingFileStorage(
        impl: RecordingFileManager
    ): RecordingFileStorage

    @Binds
    @Singleton
    abstract fun bindDialerInfoProvider(
        impl: AndroidDialerInfoProvider
    ): DialerInfoProvider

    @Binds
    @Singleton
    abstract fun bindCallRecordingAutoImporter(
        impl: RecordingDiscoveryManager
    ): CallRecordingAutoImporter

    @Binds
    @Singleton
    abstract fun bindAudioUploadPreparer(
        impl: AndroidAudioUploadPreparer
    ): AudioUploadPreparer
}
