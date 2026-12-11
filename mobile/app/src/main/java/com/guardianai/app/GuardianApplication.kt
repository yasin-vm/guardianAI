package com.guardianai.app

import android.app.Application
import com.guardianai.app.data.TelemetryDatabase
import com.guardianai.app.data.TokenStore
import com.guardianai.app.network.ApiClient

class GuardianApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        val tokenStore = TokenStore(this)
        container = AppContainer(
            tokenStore = tokenStore,
            database = TelemetryDatabase.create(this, tokenStore.databasePassphrase()),
            api = ApiClient(tokenStore).service,
        )
    }
}

data class AppContainer(
    val tokenStore: TokenStore,
    val database: TelemetryDatabase,
    val api: com.guardianai.app.network.ApiService,
)
