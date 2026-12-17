package com.anilibertytv.box

import com.anilibertytv.box.core.ads.AdsRepository
import org.junit.Assert.assertEquals
import org.junit.Test

/** Текст VAST декодируется, как у сайта: заголовок, потом `<?xml encoding?>`, потом UTF-8. */
class AdsNetworkTest {
    private val xml = """<?xml version="1.0" encoding="windows-1251"?><VAST><Ad><InLine><AdTitle>Реклама</AdTitle></InLine></Ad></VAST>"""

    @Test fun encodingFromXmlDeclaration() {
        val bytes = xml.toByteArray(charset("windows-1251"))
        assertEquals(xml, AdsRepository.decodeXml(bytes, null))
    }

    @Test fun headerWinsOverDeclaration() {
        val text = xml.replace("windows-1251", "utf-8")
        assertEquals(text, AdsRepository.decodeXml(text.toByteArray(Charsets.UTF_8), Charsets.UTF_8))
    }

    @Test fun utf8ByDefaultAndBomDropped() {
        val text = "<VAST>Реклама</VAST>"
        assertEquals(text, AdsRepository.decodeXml(("\uFEFF" + text).toByteArray(Charsets.UTF_8), null))
    }
}
