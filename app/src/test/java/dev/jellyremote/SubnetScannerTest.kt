package dev.jellyremote

import dev.jellyremote.data.server.SubnetScanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet4Address
import java.net.InetAddress

class SubnetScannerTest {
    private fun ip(s: String) = InetAddress.getByName(s) as Inet4Address

    @Test fun slash24ListsAllOtherHosts() {
        val hosts = SubnetScanner.hostsInSubnet(ip("192.168.1.37"), 24)
        assertEquals(253, hosts.size)
        assertEquals("192.168.1.1", hosts.first())
        assertEquals("192.168.1.254", hosts.last())
        assertTrue("192.168.1.60" in hosts)
        assertFalse("192.168.1.37" in hosts)
    }

    @Test fun widerSubnetIsNarrowedToOwnSlash24() {
        val hosts = SubnetScanner.hostsInSubnet(ip("10.0.5.9"), 16)
        assertEquals("10.0.5.1", hosts.first())
        assertEquals("10.0.5.254", hosts.last())
    }

    @Test fun highOctetsDoNotOverflow() {
        val hosts = SubnetScanner.hostsInSubnet(ip("192.168.200.1"), 28)
        assertEquals((2..14).map { "192.168.200.$it" }, hosts)
    }

    @Test fun pointToPointHasNoHosts() = assertTrue(SubnetScanner.hostsInSubnet(ip("10.1.1.1"), 31).isEmpty())
}
