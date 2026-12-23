package com.recipeapp.core.importing

import io.ktor.http.Url
import kotlinx.coroutines.test.runTest
import java.net.InetAddress
import kotlin.test.Test
import kotlin.test.assertEquals

class AddressRangesTest {
    private suspend fun allowed(ip: String) = PublicHostGuard({ listOf(InetAddress.getByName(ip)) }).allows(Url("https://host.example/"))

    private val blocked = listOf(
        // IPv4
        "0.0.0.0", "0.1.2.3", "10.0.0.1", "127.0.0.1", "169.254.169.254", "172.16.0.1", "192.168.0.1", "100.64.0.1", "100.127.255.254",
        "192.0.0.5", "198.18.0.1", "198.19.255.255", "240.0.0.1", "255.255.255.255", "224.0.0.1",
        // IPv6 native
        "::", "::1", "fc00::1", "fd00::1", "fe80::1", "fec0::1", "feff::1", "ff02::1", "ff00::",
        // NAT64 embedding private v4
        "64:ff9b::7f00:1", "64:ff9b::a00:1", "64:ff9b::c0a8:101", "64:ff9b::a9fe:a9fe",
        "64:ff9b:1::7f00:1", "64:ff9b:1:0:0:0:a00:1",
        // 6to4
        "2002:7f00:1::", "2002:a00:1::1", "2002:c0a8:101::", "2002:a9fe:a9fe::5",
        // IPv4-compatible and mapped / SIIT
        "::7f00:1", "::a00:1", "::ffff:127.0.0.1", "::ffff:10.0.0.1", "::ffff:0:7f00:1", "::ffff:0:a9fe:a9fe",
    )
    private val publicOnes = listOf("8.8.8.8", "93.184.216.34", "2001:4860:4860::8888", "64:ff9b::808:808", "2002:808:808::1", "::ffff:8.8.8.8", "::ffff:0:808:808")

    @Test fun blocksEveryNonPublicRange() = runTest {
        for (ip in blocked) assertEquals(false, allowed(ip), "should block $ip")
    }

    @Test fun allowsPublicAddresses() = runTest {
        for (ip in publicOnes) assertEquals(true, allowed(ip), "should allow $ip")
    }
}
