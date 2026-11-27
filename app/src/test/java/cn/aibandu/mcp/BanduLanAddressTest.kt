package cn.aibandu.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.Inet4Address
import java.net.InetAddress

class BanduLanAddressTest {
    private fun ip(value: String)=InetAddress.getByName(value) as Inet4Address
    private val wifi=ip("10.0.2.16")
    private val hotspot=ip("192.168.173.1")
    private val mobile=ip("10.23.8.4")

    @Test fun switchesToHotspotAndBackWithoutSelectingMobileData() {
        val upstream=mapOf("wlan0" to listOf(wifi))
        val local=mapOf("wlan0" to listOf(wifi),"ap0" to listOf(hotspot),"rmnet_data0" to listOf(mobile))
        val normal=BanduLanAddress.choose(upstream,local-"ap0",emptySet(),null)
        assertEquals(BanduLanAddress(wifi,false),normal)
        val selected=BanduLanAddress.choose(upstream,local,emptySet(),normal)
        assertEquals(BanduLanAddress(hotspot,true),selected)
        assertEquals(normal,BanduLanAddress.choose(upstream,local-"ap0",emptySet(),selected))
        assertNull(BanduLanAddress.choose(emptyMap(),local.filterKeys { it=="rmnet_data0" },emptySet(),null))
    }

    @Test fun recognisesReusedWifiInterfaceAndSystemReportedVendorInterface() {
        val sameRadio=mapOf("wlan0" to listOf(hotspot))
        assertEquals(BanduLanAddress(hotspot,true),BanduLanAddress.choose(emptyMap(),sameRadio,emptySet(),null))
        val vendor=mapOf("vendor_ap" to listOf(hotspot),"rmnet_data0" to listOf(mobile))
        assertEquals(BanduLanAddress(hotspot,true),BanduLanAddress.choose(emptyMap(),vendor,setOf("vendor_ap"),null))
    }
}
