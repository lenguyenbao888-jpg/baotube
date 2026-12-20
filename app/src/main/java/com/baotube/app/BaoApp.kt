package com.baotube.app

import android.app.Application
import java.util.Locale

class BaoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        SavedStore.init(this)
        // Để WebView gửi Accept-Language tiếng Việt
        Locale.setDefault(VI)
    }
}
