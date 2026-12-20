package com.baotube.app

import android.net.Uri

/** Chặn request quảng cáo ở tầng mạng (lớp phòng thủ đầu tiên). */
object AdBlock {
    private val adHosts = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "imasdk.googleapis.com"
    )

    private val adPathsOnYoutube = listOf(
        "/pagead/",
        "/api/stats/ads",
        "/pcs/activeview",
        "/ptracking",
        "/get_midroll_"
    )

    fun shouldBlock(uri: Uri): Boolean {
        val host = uri.host ?: return false
        if (adHosts.any { host == it || host.endsWith(".$it") }) return true
        if (host == "youtube.com" || host.endsWith(".youtube.com")) {
            val path = uri.path ?: return false
            return adPathsOnYoutube.any { path.contains(it) }
        }
        return false
    }
}
