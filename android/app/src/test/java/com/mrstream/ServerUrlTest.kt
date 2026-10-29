package com.mrstream

import com.mrstream.net.normalizeServerUrl
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerUrlTest {
    @Test
    fun bareDomainUsesHttps() {
        assertEquals("https://nonton.mrstream.my.id", normalizeServerUrl(" nonton.mrstream.my.id/ "))
    }

    @Test
    fun tailscaleAddressesStayHttp() {
        assertEquals("http://100.64.12.34:8080", normalizeServerUrl("100.64.12.34:8080"))
        assertEquals("http://100.64.12.34", normalizeServerUrl("100.64.12.34"))
        assertEquals("http://minipc:8080", normalizeServerUrl("minipc:8080"))
        assertEquals("http://minipc", normalizeServerUrl("minipc"))
    }

    @Test
    fun explicitSchemeIsKept() {
        assertEquals("http://nonton.mrstream.my.id", normalizeServerUrl("http://nonton.mrstream.my.id"))
        assertEquals("https://100.64.12.34:8443", normalizeServerUrl("https://100.64.12.34:8443"))
    }
}
