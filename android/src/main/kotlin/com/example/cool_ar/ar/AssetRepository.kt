package com.example.cool_ar.ar

import android.content.Context
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

/** Byte cache used only from the asset worker. GPU resources belong to the renderer. */
internal class AssetRepository(private val context: Context) {
    private val memory = object : LruCache<String, ByteArray>(MAX_MODEL_BYTES) {
        override fun sizeOf(key: String, value: ByteArray): Int = value.size
    }

    fun load(source: String?): ByteArray {
        val url = source?.let { URL(it) }
        require(url == null || (url.protocol == "https" && url.host.isNotBlank() && url.userInfo == null)) {
            "Use an HTTPS model URL."
        }
        val key = source ?: "bundled-chair"
        memory.get(key)?.let { return it }
        val folder = File(context.cacheDir, "cool_ar_models")
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val cached = File(folder, digest.joinToString("") { "%02x".format(it) })
        if (url != null && cached.isFile) {
            val bytes = runCatching { cached.inputStream().use(::readModel) }.getOrNull()
            if (bytes != null) {
                cached.setLastModified(System.currentTimeMillis())
                memory.put(key, bytes)
                return bytes
            }
            cached.delete()
        }

        val bytes = if (url == null) {
            context.assets.open("cool_ar/chair.glb").use(::readModel)
        } else {
            download(url)
        }

        if (url != null) {
            runCatching {
                folder.mkdirs()
                val temporary = File.createTempFile("model-", ".tmp", folder)
                try {
                    temporary.writeBytes(bytes)
                    if (temporary.renameTo(cached)) trim(folder)
                } finally {
                    temporary.delete()
                }
            }
        }
        memory.put(key, bytes)
        return bytes
    }

    private fun download(url: URL): ByteArray {
        val driveDownload = DriveModelUrl.download(url)
        var target = driveDownload ?: url
        for (redirects in 0..MAX_DRIVE_REDIRECTS) {
            val connection = target.openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 8_000
                connection.readTimeout = 8_000
                val status = connection.responseCode
                if (status == 200) {
                    require(connection.contentLengthLong <= MAX_MODEL_BYTES) { "The GLB exceeds 12 MiB." }
                    require(driveDownload == null || !connection.contentType.orEmpty().startsWith("text/html", true)) {
                        "Google Drive returned a page instead of a GLB. Check that the shared file allows downloads."
                    }
                    return connection.inputStream.use(::readModel)
                }
                val location = connection.getHeaderField("Location")
                require(driveDownload != null && status in DRIVE_REDIRECT_CODES && location != null) {
                    "The model server did not return a GLB (HTTP $status)."
                }
                target = DriveModelUrl.redirect(target, location)
            } finally {
                connection.disconnect()
            }
        }
        error("The Google Drive download redirected too many times.")
    }

    private fun readModel(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val size = input.read(buffer)
            if (size < 0) break
            require(output.size() + size <= MAX_MODEL_BYTES) { "The GLB exceeds 12 MiB." }
            output.write(buffer, 0, size)
        }
        val bytes = output.toByteArray()
        require(bytes.size >= 12 && bytes[0] == 0x67.toByte() && bytes[1] == 0x6c.toByte() &&
            bytes[2] == 0x54.toByte() && bytes[3] == 0x46.toByte() && bytes[4] == 2.toByte()) {
            "This file is not a GLB 2 model."
        }
        return bytes
    }

    private fun trim(folder: File) {
        val files = folder.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }
            ?.sortedBy { it.lastModified() } ?: return
        var bytes = files.sumOf { it.length() }
        for (file in files) {
            if (bytes <= MAX_DISK_BYTES) break
            val size = file.length()
            if (file.delete()) bytes -= size
        }
    }

    private companion object {
        const val MAX_MODEL_BYTES = 12 * 1024 * 1024
        const val MAX_DISK_BYTES = 48L * 1024 * 1024
        const val MAX_DRIVE_REDIRECTS = 3
        val DRIVE_REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
