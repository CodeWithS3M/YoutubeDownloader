package com.example.youtubedownloader

import android.app.Application
import com.example.youtubedownloader.data.YoutubeDlEngine

class YoutubeDownloaderApp : Application() {
    override fun onCreate() {
        super.onCreate()
        YoutubeDlEngine.initAsync(this)
    }
}
