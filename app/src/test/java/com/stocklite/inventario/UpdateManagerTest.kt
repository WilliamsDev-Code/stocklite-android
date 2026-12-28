package com.stocklite.inventario

import com.stocklite.inventario.data.UpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateManagerTest {

    @Test
    fun normalizeRepoHandlesUrlsAndShortNames() {
        assertEquals("miusuario/stocklite", UpdateManager.normalizeRepo("miusuario/stocklite"))
        assertEquals("miusuario/stocklite", UpdateManager.normalizeRepo("  https://github.com/miusuario/stocklite  "))
        assertEquals("miusuario/stocklite", UpdateManager.normalizeRepo("https://github.com/miusuario/stocklite.git"))
        assertEquals("miusuario/stocklite", UpdateManager.normalizeRepo("github.com/miusuario/stocklite/releases"))
        assertNull(UpdateManager.normalizeRepo(""))
        assertNull(UpdateManager.normalizeRepo("solo-usuario"))
        assertNull(UpdateManager.normalizeRepo("usuario/repo con espacios"))
    }

    @Test
    fun isNewerVersionComparesSemverNumerically() {
        assertTrue(UpdateManager.isNewerVersion("v1.0.1", "1.0.0"))
        assertTrue(UpdateManager.isNewerVersion("1.10.0", "1.2.0"))
        assertTrue(UpdateManager.isNewerVersion("v2.0.0", "1.9.9"))
        assertTrue(UpdateManager.isNewerVersion("1.1", "1.0.9"))

        assertFalse(UpdateManager.isNewerVersion("v1.0.0", "1.0.0"))
        assertFalse(UpdateManager.isNewerVersion("1.0.0", "v1.0.0"))
        assertFalse(UpdateManager.isNewerVersion("1.0.0", "1.0.1"))
        assertFalse(UpdateManager.isNewerVersion("1.2.0", "1.10.0"))
        assertFalse(UpdateManager.isNewerVersion("", "1.0.0"))
    }

    @Test
    fun formatFileSizeDisplaysKbAndMbCleanly() {
        assertEquals("", UpdateManager.formatFileSize(0))
        assertEquals("512 KB", UpdateManager.formatFileSize(512 * 1024))
        assertEquals("1.8 MB", UpdateManager.formatFileSize((1.8 * 1024 * 1024).toLong()))
    }
}
