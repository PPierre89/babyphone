package fr.penpenic.babyphone.core.media

/**
 * Réglages Opus d'un babyphone, écrits dans la description de session (SDP) que l'on envoie : ils
 * s'appliquent à ce que l'**autre** téléphone nous transmet. L'offre du parent règle donc le son de la chambre.
 *
 * Par défaut, WebRTC envoie un paquet toutes les 20 ms même dans le silence : 50 paquets par seconde,
 * toute la nuit, qui gardent la radio (Wi-Fi, 4G/5G) et le processeur éveillés des deux côtés.
 * - `usedtx=1` : dans le silence, un paquet de bruit de confort toutes les 400 ms seulement. Dès qu'un son
 *   dépasse le seuil d'Opus, l'envoi normal reprend. La détection des pleurs (sur le téléphone bébé) et les
 *   alertes n'en dépendent pas.
 *   En écoute renforcée, DTX est coupé : le bruit de confort remplacerait justement la respiration
 *   et les sons très faibles que le parent cherche à entendre.
 * - `a=ptime:60` : des paquets de 60 ms, trois fois moins nombreux quand il y a du son (+40 ms de délai).
 * - `maxaveragebitrate` : 24 kbit/s, largement assez pour la voix et les pleurs, moins de données mobiles.
 */
object OpusTuning {
    const val MAX_AVERAGE_BITRATE = 24_000
    const val PTIME_MS = 60

    private val RTPMAP = Regex("""^a=rtpmap:(\d+) opus/48000""", RegexOption.IGNORE_CASE)

    /** @param everySound transmettre aussi ce qu'Opus prend pour du silence. */
    fun apply(sdp: String, everySound: Boolean = false): String {
        val eol = if (sdp.contains("\r\n")) "\r\n" else "\n"
        val lines = sdp.split(eol).toMutableList()
        val audioStart = lines.indexOfFirst { it.startsWith("m=audio") }
        if (audioStart < 0) return sdp
        var audioEnd = lines.subList(audioStart + 1, lines.size).indexOfFirst { it.startsWith("m=") }
        audioEnd = if (audioEnd < 0) lines.size else audioStart + 1 + audioEnd

        val rtpmapIndex = (audioStart until audioEnd).firstOrNull { RTPMAP.containsMatchIn(lines[it]) } ?: return sdp
        val payloadType = RTPMAP.find(lines[rtpmapIndex])?.groupValues?.get(1) ?: return sdp
        val fmtpPrefix = "a=fmtp:$payloadType "

        val fmtpIndex = (audioStart until audioEnd).firstOrNull { lines[it].startsWith(fmtpPrefix) }
        val params = LinkedHashMap<String, String>()
        fmtpIndex?.let { i ->
            lines[i].removePrefix(fmtpPrefix).split(';').map { it.trim() }.filter { it.isNotEmpty() }.forEach { p ->
                val key = p.substringBefore('=').trim()
                params[key] = p.substringAfter('=', "").trim()
            }
        }
        params["usedtx"] = if (everySound) "0" else "1"
        params["useinbandfec"] = "1"
        params["maxaveragebitrate"] = MAX_AVERAGE_BITRATE.toString()
        val fmtp = fmtpPrefix + params.entries.joinToString(";") { (k, v) -> if (v.isEmpty()) k else "$k=$v" }
        val fmtpAt = if (fmtpIndex != null) {
            lines[fmtpIndex] = fmtp
            fmtpIndex
        } else {
            lines.add(rtpmapIndex + 1, fmtp)
            audioEnd++
            rtpmapIndex + 1
        }

        // Une durée maximale plus courte imposée ailleurs l'emporte : on n'y touche pas.
        val maxPtime = (audioStart until audioEnd).map { lines[it] }
            .firstOrNull { it.startsWith("a=maxptime:") }
            ?.removePrefix("a=maxptime:")?.trim()?.toIntOrNull()
        if (maxPtime == null || maxPtime >= PTIME_MS) {
            val ptimeIndex = (audioStart until audioEnd).firstOrNull { lines[it].startsWith("a=ptime:") }
            if (ptimeIndex != null) lines[ptimeIndex] = "a=ptime:$PTIME_MS" else lines.add(fmtpAt + 1, "a=ptime:$PTIME_MS")
        }
        return lines.joinToString(eol)
    }
}
