package fr.penpenic.babyphone.core.network.lan

import java.net.InetAddress

/**
 * Adresse du téléphone bébé sur le Wi-Fi, telle qu'il la donne lui-même (« 192.168.1.20:41234 »).
 * Seule une adresse IPv4 privée est admise : jamais de nom à résoudre, jamais d'adresse d'Internet.
 */
data class LanAddress(val host: String, val port: Int) {
    override fun toString(): String = "$host:$port"

    companion object {
        private val FORMAT = Regex("""(\d{1,3}(?:\.\d{1,3}){3}):(\d{1,5})""")

        fun parse(text: String?): LanAddress? {
            val (host, port) = FORMAT.matchEntire(text.orEmpty())?.destructured ?: return null
            if (host.split('.').any { it.toInt() > 255 } || port.toInt() !in 1..65_535) return null
            val address = InetAddress.getByAddress(host.split('.').map { it.toInt().toByte() }.toByteArray())
            return if (address.isSiteLocalAddress) LanAddress(host, port.toInt()) else null
        }
    }
}
