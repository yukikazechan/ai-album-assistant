package com.example.albumassistant.data.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageDecodeCompatTest {

    @Test
    fun detectsAvifAndHeifContainers() {
        // ISO BMFF ftyp box with major brand "avif"
        val avifHeader = byteArrayOf(
            0x00, 0x00, 0x00, 0x1C,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'a'.code.toByte(), 'v'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(),
            0x00, 0x00, 0x00, 0x00,
            'm'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), '1'.code.toByte()
        )
        assertTrue(ImageDecodeCompat.isAvifOrHeif(avifHeader))
        assertTrue(ImageDecodeCompat.isLikelyValidImageBytes(avifHeader))

        // Compatible brand "heic" after "mif1"
        val heicHeader = byteArrayOf(
            0x00, 0x00, 0x00, 0x18,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'm'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), '1'.code.toByte(),
            0x00, 0x00, 0x00, 0x00,
            'h'.code.toByte(), 'e'.code.toByte(), 'i'.code.toByte(), 'c'.code.toByte()
        )
        assertTrue(ImageDecodeCompat.isAvifOrHeif(heicHeader))
        assertTrue(ImageDecodeCompat.isLikelyValidImageBytes(heicHeader))
    }

    @Test
    fun detectsStandardImageMagicBytes() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 0, 0, 0, 0, 0, 0, 0)
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0)
        val webp = "RIFF\u0000\u0000\u0000\u0000WEBP".toByteArray(Charsets.ISO_8859_1)

        assertTrue(ImageDecodeCompat.isLikelyValidImageBytes(jpeg))
        assertTrue(ImageDecodeCompat.isLikelyValidImageBytes(png))
        assertTrue(ImageDecodeCompat.isLikelyValidImageBytes(webp))
        assertFalse(ImageDecodeCompat.isAvifOrHeif(jpeg))
    }

    @Test
    fun rejectsJsonAndHtmlErrorPayloads() {
        val jsonError = """{"code":403,"message":"invalid sign"}""".toByteArray()
        val htmlError = """<!DOCTYPE html><html><body>403 Forbidden</body></html>""".toByteArray()
        val xmlError = """<?xml version="1.0"?><Error><Code>AccessDenied</Code></Error>""".toByteArray()

        assertTrue(ImageDecodeCompat.looksLikeTextErrorPayload(jsonError))
        assertTrue(ImageDecodeCompat.looksLikeTextErrorPayload(htmlError))
        assertTrue(ImageDecodeCompat.looksLikeTextErrorPayload(xmlError))
        assertFalse(ImageDecodeCompat.isLikelyValidImageBytes(jsonError))
        assertFalse(ImageDecodeCompat.isLikelyValidImageBytes(htmlError))
        assertFalse(ImageDecodeCompat.isLikelyValidImageBytes(xmlError))
    }

    @Test
    fun alistUrlAndHostHelpersWorkAsExpected() {
        assertTrue(AlistService.isSameHost("https://alist.example.com/d/pikpak/a.jpg", "https://alist.example.com"))
        assertFalse(AlistService.isSameHost("https://dl-a10b.mypikpak.com/file.jpg", "https://alist.example.com"))
        assertTrue(AlistService.isBaiduHost("https://d.pcs.baidu.com/file/abc123"))
        assertTrue(AlistService.isBaiduHost("https://thumbnail0.baidupcs.com/thumbnail/abc"))
        assertFalse(AlistService.isBaiduHost("https://dl.mypikpak.com/file/abc"))

        val signed = AlistService.buildDownloadUrl("https://alist.example.com/", "/PikPak/test #1.png", "sig+abc=1")
        assertTrue(signed.startsWith("https://alist.example.com/d/PikPak/test%20%231.png?sign="))
        assertTrue(signed.contains("sig%2Babc%3D1"))

        val unsigned = AlistService.buildDownloadUrl("https://alist.example.com", "/PikPak/a.jpg", null)
        assertEquals("https://alist.example.com/d/PikPak/a.jpg", unsigned)
    }
}
