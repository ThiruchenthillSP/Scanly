package com.scanly.app

import android.app.Application
import com.scanly.app.data.Prefs
import com.scanly.app.data.Repo
import org.opencv.android.OpenCVLoader

class ScanlyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        OpenCVLoader.initLocal()
        Prefs.init(this)
        Repo.init(this)
    }
}
