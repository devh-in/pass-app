package dev.sexywallet.services.idqr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Real QR payloads are personal, so they are never committed: tests that need one read it from a path
 * given by a system property (or the default under /tmp) and are skipped when it isn't there.
 */
class IdQrTest {
    private fun sample(property: String, default: String): String {
        val f = File(System.getProperty(property) ?: default)
        assumeTrue("no sample at ${f.path}", f.exists())
        return f.readText()
    }

    @Test
    fun aadhaarSecureQr() {
        val r = IdQr.decode(sample("qr.aadhaar", "/tmp/aqr.txt"))
        assertEquals("Aadhaar", r.docType)
        assertTrue(r.format.startsWith("Aadhaar Secure QR"))
        assertTrue(r.partialNumber)
        assertTrue("last 4 digits", r.fields["number"].orEmpty().matches(Regex("\\d{4}")))
        assertTrue(r.fields["name"].orEmpty().isNotBlank())
        assertTrue(r.fields["dob"].orEmpty().matches(Regex("\\d{2}/\\d{2}/\\d{4}")))
        assertTrue(r.fields["gender"] in setOf("Male", "Female", "Transgender"))
        assertTrue(r.fields["address"].orEmpty().length > 10)
        assertNull("not checked offline", r.verified)

        val photo = assertNotNull(r.photo).let { r.photo!! }
        assertEquals(QrPhoto.Type.JPEG2000, photo.type)
        val img = Jp2Decoder.decode(photo.bytes)
        assertTrue("photo ${img.width}x${img.height}", img.width in 40..400 && img.height in 40..400)
        assertTrue("photo has detail, not a flat colour", img.pixels.toSet().size > 200)

        System.getProperty("qr.dumpPhoto")?.let { dumpPng(img, File(it)) }
    }

    @Test
    fun panSecureQr() {
        val r = IdQr.decode(sample("qr.pan", "/tmp/scanned.txt"))
        assertEquals("PAN", r.docType)
        assertTrue(r.fields["number"].orEmpty().matches(Regex("[A-Z]{5}\\d{4}[A-Z]")))
        assertTrue(r.fields["name"].orEmpty().isNotBlank())
        assertTrue(r.fields["fatherName"].orEmpty().isNotBlank())
        assertTrue(r.fields["dob"].orEmpty().matches(Regex("\\d{2}/\\d{2}/\\d{4}")))
        assertEquals("ECDSA signature", true, r.verified)
        val photo = r.photo!!
        assertEquals(QrPhoto.Type.WEBP, photo.type)
        assertEquals("RIFF", String(photo.bytes, 0, 4))
        assertEquals("WEBP", String(photo.bytes, 8, 4))
    }

    @Test
    fun panTamperedFailsVerification() {
        val text = sample("qr.pan", "/tmp/scanned.txt").trim()
        // flip one digit inside the signed message
        val i = 40
        val tampered = text.substring(0, i) + ((text[i] - '0' + 1) % 10) + text.substring(i + 1)
        val r = runCatching { IdQr.decode(tampered) }.getOrNull()
        if (r != null) assertFalse(r.verified == true)
    }

    @Test
    fun aadhaarXmlQr() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?> <PrintLetterBarcodeData uid="123456789012" name="Test Person" """ +
            """gender="F" yob="1990" co="D/O: Parent Name" house="12" street="MG Road" lm="Near Park" loc="Indiranagar" """ +
            """vtc="Bengaluru" po="HAL" dist="Bengaluru" subdist="East" state="Karnataka" pc="560038" dob="01/02/1990"/>"""
        val r = IdQr.decode(xml)
        assertEquals("Aadhaar", r.docType)
        assertEquals("123456789012", r.fields["number"])
        assertEquals("Test Person", r.fields["name"])
        assertEquals("Female", r.fields["gender"])
        assertEquals("01/02/1990", r.fields["dob"])
        assertEquals(
            "D/O: Parent Name, 12, MG Road, Near Park, Indiranagar, Bengaluru, HAL, East, Bengaluru, Karnataka, 560038",
            r.fields["address"],
        )
        assertFalse(r.partialNumber)
        assertNull(r.photo)
    }

    @Test
    fun rejectsOtherQrCodes() {
        for (text in listOf("upi://pay?pa=someone@okaxis", "https://example.com", "1234567890")) {
            assertTrue(runCatching { IdQr.decode(text) }.isFailure)
        }
    }

    private fun dumpPng(img: ArgbImage, out: File) {
        val bi = java.awt.image.BufferedImage(img.width, img.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        bi.setRGB(0, 0, img.width, img.height, img.pixels, 0, img.width)
        javax.imageio.ImageIO.write(bi, "png", out)
    }
}
