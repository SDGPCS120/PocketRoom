package com.example.cool_ar.ar

import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class DriveModelUrlTest {
    @Test fun `file link keeps its resource key`() {
        val link = URL("https://drive.google.com/file/d/example_123/view?usp=sharing&resourcekey=0-driveKey")
        assertEquals("https://drive.google.com/uc?export=download&id=example_123&resourcekey=0-driveKey",
            DriveModelUrl.download(link).toString())
    }

    @Test fun `regular HTTPS assets and Drive folders remain distinct`() {
        assertNull(DriveModelUrl.download(URL("https://example.com/desk.glb")))
        assertThrows(IllegalArgumentException::class.java) {
            DriveModelUrl.download(URL("https://drive.google.com/drive/folders/example_123"))
        }
    }

    @Test fun `redirects stay on approved HTTPS download hosts`() {
        val link = URL("https://drive.google.com/uc?id=example_123")
        assertEquals("drive.usercontent.google.com", DriveModelUrl.redirect(link,
            "https://drive.usercontent.google.com/download?id=example_123").host)
        for (target in listOf("http://drive.google.com/uc", "https://drive.google.com.example.com/model", "https://drive.google.com:8080/uc")) {
            assertThrows(IllegalArgumentException::class.java) { DriveModelUrl.redirect(link, target) }
        }
    }
}
