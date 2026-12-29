package com.mobile.call.tracking.data.remote.api

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EndpointReachabilityCheckerTest {

    private lateinit var server: MockWebServer
    private lateinit var checker: OkHttpEndpointReachabilityChecker

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        checker = OkHttpEndpointReachabilityChecker(
            okHttpClient = OkHttpClient(),
            ioDispatcher = UnconfinedTestDispatcher()
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun returnsNullWhenBothWebhookAndAudioEndpointsExist() = runTest {
        server.enqueue(MockResponse().setResponseCode(405)) // GET on POST-only PHP endpoint
        server.enqueue(MockResponse().setResponseCode(200))

        val error = checker.checkEndpoints(
            webhookUrl = server.url("/r1demo/salesmax-webhook.php").toString(),
            audioUploadUrl = server.url("/r1demo/upload-audio.php").toString()
        )
        assertNull(error)
    }

    @Test
    fun returnsErrorWhenWebhookOrAudioEndpointReturns404Or500() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))

        val webhookError = checker.checkEndpoints(
            webhookUrl = server.url("/r1demo/wrong-webhook.php").toString(),
            audioUploadUrl = server.url("/r1demo/upload-audio.php").toString()
        )
        assertNotNull(webhookError)
        assertTrue(webhookError!!.contains("404"))

        server.enqueue(MockResponse().setResponseCode(405))
        server.enqueue(MockResponse().setResponseCode(404))

        val audioError = checker.checkEndpoints(
            webhookUrl = server.url("/r1demo/salesmax-webhook.php").toString(),
            audioUploadUrl = server.url("/r1demo/wrong-audio.php").toString()
        )
        assertNotNull(audioError)
        assertTrue(audioError!!.contains("Audio Upload API"))
    }
}
