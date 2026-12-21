package com.example

import android.app.Application
import com.example.data.api.TapLinkApiClient
import com.example.data.preferences.AppSettingsStore
import com.example.data.repository.CourierRepository
import com.example.data.security.SecureTokenStore
import com.example.push.NotificationHelper

class AppContainer(application: Application) {
    val tokenStore = SecureTokenStore(application)
    val settingsStore = AppSettingsStore(application)
    val apiClient = TapLinkApiClient()
    val repository = CourierRepository(
        apiClient = apiClient,
        tokenStore = tokenStore,
        settingsStore = settingsStore,
    )
}

class TapLinkApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        NotificationHelper.createChannels(this)
    }
}
