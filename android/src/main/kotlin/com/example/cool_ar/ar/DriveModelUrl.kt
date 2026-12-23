package com.example.cool_ar.ar

import java.net.URL
import java.net.URLDecoder

/** Resolves Drive file links without enabling redirects for other model hosts. */
internal object DriveModelUrl {
    private const val DRIVE = "drive.google.com"
    private const val CONTENT = "drive.usercontent.google.com"
    private val sharePath = Regex("/file/d/([A-Za-z0-9_-]+)(?:/(?:view|preview|edit))?/?")
    private val token = Regex("[A-Za-z0-9_-]+")
    private val contentHost = Regex("doc-[a-z0-9-]+-docs\\.googleusercontent\\.com", RegexOption.IGNORE_CASE)

    fun download(url: URL): URL? {
        if (!url.host.equals(DRIVE, true) && !url.host.equals(CONTENT, true)) return null
        require(isSecure(url)) { "Use an HTTPS Google Drive file link." }
        val id = if (url.host.equals(DRIVE, true)) {
            sharePath.matchEntire(url.path)?.groupValues?.get(1)
                ?: url.takeIf { it.path == "/open" || it.path == "/uc" }?.parameter("id")
        } else url.takeIf { it.path == "/download" }?.parameter("id")
        require(id != null && token.matches(id)) { "Use a Google Drive link to a GLB file." }
        val key = url.parameter("resourcekey")
        require(key == null || token.matches(key)) { "The Google Drive resource key is invalid." }
        val resourceKey = key?.let { "&resourcekey=$it" }.orEmpty()
        return URL("https://$DRIVE/uc?export=download&id=$id$resourceKey")
    }

    fun redirect(from: URL, location: String): URL {
        val target = URL(from, location)
        require(isSecure(target) && (target.host.equals(DRIVE, true) ||
            target.host.equals(CONTENT, true) || contentHost.matches(target.host))) {
            "Google Drive did not provide a supported download link."
        }
        return target
    }

    private fun isSecure(url: URL) = url.protocol == "https" && url.userInfo == null &&
        (url.port == -1 || url.port == 443)

    private fun URL.parameter(name: String): String? = query?.split('&')?.firstNotNullOfOrNull { part ->
        val (key, value) = part.split('=', limit = 2).let { it[0] to it.getOrNull(1) }
        if (key.equals(name, ignoreCase = true) && value != null) URLDecoder.decode(value, "UTF-8") else null
    }
}
