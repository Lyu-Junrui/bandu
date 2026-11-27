package cn.aibandu.mcp

import java.net.Inet4Address

internal data class BanduLanAddress(val ip: Inet4Address,val hotspot: Boolean) {
    companion object {
        // Older Android versions don't expose the tethering interface to ordinary apps.
        private val apName=Regex("(?:ap_br_)?(?:ap|softap|swlan|wlan)\\d+")

        fun choose(
            wifi: Map<String,List<Inet4Address>>,
            local: Map<String,List<Inet4Address>>,
            tetheredWifi: Set<String>,
            previous: BanduLanAddress?
        ): BanduLanAddress? {
            val tethered=tetheredWifi.flatMap { local[it].orEmpty() }.filter(::usable)
            val fallback=local.asSequence().filter { (name,_) -> name !in wifi && apName.matches(name) }
                .flatMap { it.value.asSequence() }.filter { usable(it) && it.isSiteLocalAddress }.toList()
            val hotspot=tethered.ifEmpty { fallback }
            val hotspotMode=hotspot.isNotEmpty()
            val candidates=hotspot.ifEmpty { wifi.values.flatten().filter(::usable) }
            val ip=previous?.ip?.takeIf { it in candidates }?:candidates.firstOrNull()?:return null
            return BanduLanAddress(ip,hotspotMode)
        }

        private fun usable(ip: Inet4Address)=
            !ip.isAnyLocalAddress && !ip.isLoopbackAddress && !ip.isLinkLocalAddress && !ip.isMulticastAddress
    }
}
