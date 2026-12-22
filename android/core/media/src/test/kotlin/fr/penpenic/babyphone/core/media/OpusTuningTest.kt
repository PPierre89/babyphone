package fr.penpenic.babyphone.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpusTuningTest {

    private val offer = listOf(
        "v=0",
        "o=- 1 2 IN IP4 127.0.0.1",
        "s=-",
        "t=0 0",
        "m=audio 9 UDP/TLS/RTP/SAVPF 111 63 9 0 8 13 110 126",
        "c=IN IP4 0.0.0.0",
        "a=sendrecv",
        "a=rtpmap:111 opus/48000/2",
        "a=rtcp-fb:111 transport-cc",
        "a=fmtp:111 minptime=10;useinbandfec=1",
        "a=rtpmap:63 red/48000/2",
        "m=video 9 UDP/TLS/RTP/SAVPF 96",
        "a=rtpmap:96 VP8/90000",
        "a=fmtp:96 x-google-start-bitrate=300",
        "",
    ).joinToString("\r\n")

    @Test
    fun `DTX, débit plafonné et paquets de 60 ms sur la ligne audio`() {
        val tuned = OpusTuning.apply(offer)
        val lines = tuned.split("\r\n")
        assertTrue(lines.contains("a=fmtp:111 minptime=10;useinbandfec=1;usedtx=1;maxaveragebitrate=24000"))
        assertEquals("a=ptime:60", lines[lines.indexOfFirst { it.startsWith("a=fmtp:111") } + 1])
        // La vidéo n'est pas touchée, ni les fins de ligne.
        assertTrue(lines.contains("a=fmtp:96 x-google-start-bitrate=300"))
        assertEquals(1, lines.count { it.startsWith("a=ptime") })
        assertTrue(tuned.endsWith("\r\n"))
        assertFalse(tuned.replace("\r\n", "").contains("\n"))
    }

    @Test
    fun `écoute renforcée, les sons très faibles sont transmis aussi`() {
        val lines = OpusTuning.apply(offer, everySound = true).split("\r\n")
        assertTrue(lines.contains("a=fmtp:111 minptime=10;useinbandfec=1;usedtx=0;maxaveragebitrate=24000"))
    }

    @Test
    fun `idempotent`() {
        val once = OpusTuning.apply(offer)
        assertEquals(once, OpusTuning.apply(once))
    }

    @Test
    fun `ligne fmtp absente ajoutée après rtpmap`() {
        val sdp = "m=audio 9 RTP/SAVPF 109\na=rtpmap:109 OPUS/48000/2\na=ptime:20\n"
        val lines = OpusTuning.apply(sdp).split("\n")
        assertEquals("a=rtpmap:109 OPUS/48000/2", lines[1])
        assertEquals("a=fmtp:109 usedtx=1;useinbandfec=1;maxaveragebitrate=24000", lines[2])
        assertEquals(listOf("a=ptime:60"), lines.filter { it.startsWith("a=ptime") })
    }

    @Test
    fun `une durée maximale plus courte est respectée`() {
        val sdp = "m=audio 9 RTP/SAVPF 111\na=rtpmap:111 opus/48000/2\na=fmtp:111 useinbandfec=1\na=maxptime:40\n"
        val tuned = OpusTuning.apply(sdp)
        assertFalse(tuned.contains("a=ptime"))
        assertTrue(tuned.contains("usedtx=1"))
    }

    @Test
    fun `sans Opus, rien ne change`() {
        val sdp = "m=audio 9 RTP/SAVPF 0\na=rtpmap:0 PCMU/8000\n"
        assertEquals(sdp, OpusTuning.apply(sdp))
        assertEquals("v=0\n", OpusTuning.apply("v=0\n"))
    }
}
