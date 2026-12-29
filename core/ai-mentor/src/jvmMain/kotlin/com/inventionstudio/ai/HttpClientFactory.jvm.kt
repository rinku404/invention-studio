package com.inventionstudio.ai

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout

actual fun createDefaultHttpClient(): HttpClient = HttpClient(OkHttp) {
    install(HttpTimeout) {
        requestTimeoutMillis = 45_000L
        connectTimeoutMillis = 15_000L
        socketTimeoutMillis = 45_000L
    }
}
