package com.luisell.bestfiles
import org.junit.Assert.assertEquals
import org.junit.Test
class PruebaWhatsAppTest {
    @Test fun rutas() {
        val r = "/storage/emulated/0"
        val casos = listOf(
            "$r/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/IMG-20261216-WA0005.jpg" to false to TempMedia.Type.WA,
            "$r/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video/VID-20261216-WA0002.mp4" to true to TempMedia.Type.WA,
            "$r/Pictures/WhatsApp/IMG-20261216-WA0001.jpg" to false to TempMedia.Type.WA,
            "$r/Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Images/IMG-1.jpg" to false to TempMedia.Type.WA,
            "$r/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/Sent/IMG-20261216-WA0003.jpg" to false to null,
            "$r/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Stickers/abc.webp" to false to null,
            "$r/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Profile Photos/x.jpg" to false to null,
            "$r/DCIM/Camera/20261216_083500.jpg" to false to TempMedia.Type.PHOTO,
            "$r/Pictures/Screenshots/Screenshot_20261216_083500_WhatsApp.jpg" to false to TempMedia.Type.SHOT,
        )
        for ((pv, want) in casos) { val (p, v) = pv; val got = TempMedia.classify(p, v); println("${p.substringAfter("0/")} → $got"); assertEquals(p, want, got) }
    }
}
