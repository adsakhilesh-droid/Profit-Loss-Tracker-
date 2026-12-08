package com.tradetracker.app

import android.app.Application
import com.tradetracker.app.data.AppDatabase
import com.tradetracker.app.data.Repository
import com.tradetracker.app.data.SettingsStore

/** Simple manual dependency container. */
class TradeTrackerApp : Application() {
    val repository: Repository by lazy { Repository(AppDatabase.create(this), SettingsStore(this)) }
}
