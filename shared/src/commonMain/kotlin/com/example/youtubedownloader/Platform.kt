package com.example.youtubedownloader

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform
