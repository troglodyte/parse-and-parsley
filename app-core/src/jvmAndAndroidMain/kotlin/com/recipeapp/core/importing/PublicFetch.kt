package com.recipeapp.core.importing

import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/** Decides whether a URL may be requested at all: http(s) only, and every address its host resolves to must be public. */
internal class PublicHostGuard(
    private val resolve: suspend (host: String) -> List<InetAddress> = { host ->
        withContext(Dispatchers.IO) { InetAddress.getAllByName(host).toList() }
    },
) {
    suspend fun allows(url: Url): Boolean {
        if (url.protocol.name !in SCHEMES) return false
        val host = url.host
        if (host.isEmpty() || host.equals("localhost", ignoreCase = true)) return false
        val addresses = try { resolve(host.removePrefix("[").removeSuffix("]")) } catch (e: java.net.UnknownHostException) { return false }
        return addresses.isNotEmpty() && addresses.none(::isPrivate)
    }

    private fun isPrivate(a: InetAddress): Boolean {
        val b = a.address.map { it.toInt() and 0xff }
        return when (a) {
            is Inet4Address -> !isPublicV4(b[0], b[1], b[2])
            is Inet6Address -> !isPublicV6(b)
            else -> true
        }
    }

    /** IPv4 is public unless it is in one of the special-purpose blocks (RFC 6890). */
    private fun isPublicV4(b0: Int, b1: Int, b2: Int): Boolean = when {
        b0 == 0 || b0 == 10 || b0 == 127 -> false              // 0/8 "this network", private, loopback
        b0 == 100 && (b1 and 0xc0) == 64 -> false               // 100.64/10 carrier NAT
        b0 == 169 && b1 == 254 -> false                         // link-local, cloud metadata
        b0 == 172 && (b1 and 0xf0) == 16 -> false              // 172.16/12
        b0 == 192 && b1 == 0 && b2 == 0 -> false                // 192.0.0/24 IETF protocol assignments
        b0 == 192 && b1 == 168 -> false
        b0 == 198 && (b1 and 0xfe) == 18 -> false              // 198.18/15 benchmarking
        b0 >= 224 -> false                                      // multicast, 240/4 reserved, broadcast
        else -> true
    }

    /**
     * IPv6 is public only inside global unicast 2000::/3, and addresses that carry an IPv4 address are judged by it.
     * Everything outside 2000::/3 is refused: ::/8 (unspecified, loopback, IPv4-compatible ::/96; SIIT ::ffff:0:0/96 is judged by its embedded IPv4),
     * 64:ff9b::/16 except the NAT64 well-known /96, which is judged by its embedded IPv4; 64:ff9b:1::/48
     * (local-use NAT64, not globally routable), fc00::/7, fe80::/10, fec0::/10 and ff00::/8.
     * Inside 2000::/3, 6to4 (2002::/16) is judged by the IPv4 in bytes 2-5, and Teredo (2001::/32) and
     * documentation (2001:db8::/32) space are refused.
     */
    private fun isPublicV6(b: List<Int>): Boolean {
        fun v4At(i: Int) = isPublicV4(b[i], b[i + 1], b[i + 2])
        // 64:ff9b::/96 is bytes 00 64 ff 9b, then 8 zero bytes, then the IPv4 address.
        if (b[0] == 0x00 && b[1] == 0x64 && b[2] == 0xff && b[3] == 0x9b) {
            val wellKnown = (4 until 12).all { b[it] == 0 }
            return wellKnown && v4At(12)
        }
        // ::ffff:0:0/96 (SIIT): bytes 0-7 zero, 8-9 ff ff, 10-11 zero, then the IPv4 address.
        if ((0 until 8).all { b[it] == 0 } && b[8] == 0xff && b[9] == 0xff && b[10] == 0 && b[11] == 0) return v4At(12)
        if ((b[0] and 0xe0) != 0x20) return false                               // not 2000::/3
        if (b[0] == 0x20 && b[1] == 0x02) return v4At(2)                        // 6to4
        if (b[0] == 0x20 && b[1] == 0x01 && b[2] == 0 && b[3] == 0) return false // Teredo 2001::/32
        if (b[0] == 0x20 && b[1] == 0x01 && b[2] == 0x0d && b[3] == 0xb8) return false // documentation
        return true
    }

    private companion object { val SCHEMES = setOf("http", "https") }
}

/** Result of [guardedGet]. */
internal sealed interface Guarded<out T> {
    /** The start URL or a redirect target was refused by the guard (or was not a URL). */
    data object Blocked : Guarded<Nothing>
    data object TooManyRedirects : Guarded<Nothing>
    data class Done<T>(val value: T) : Guarded<T>
}

/**
 * GET [start], following redirects by hand so that [guard] checks the first request and every hop (a public page
 * must not be able to bounce us to an internal address). [handle] sees the first non-redirect response while its
 * body is still open. [client] must not follow redirects itself.
 * DNS can still change between the check and the connect (rebinding); that residual risk is accepted.
 */
internal suspend fun <T> guardedGet(
    client: HttpClient, guard: PublicHostGuard, start: String, maxRedirects: Int = 3, handle: suspend (HttpResponse) -> T,
): Guarded<T> {
    var url = start
    repeat(maxRedirects + 1) {
        val target = runCatching { Url(url) }.getOrNull() ?: return Guarded.Blocked
        if (!guard.allows(target)) return Guarded.Blocked
        val next = client.prepareGet(target).execute { response ->
            val location = response.headers[HttpHeaders.Location]
            if (response.status.value in 300..399 && location != null) Redirect(java.net.URI(target.toString()).resolve(location).toString())
            else Final(handle(response))
        }
        @Suppress("UNCHECKED_CAST")
        when (next) {
            is Redirect -> url = next.url
            is Final<*> -> return Guarded.Done(next.value as T)
        }
    }
    return Guarded.TooManyRedirects
}

private class Redirect(val url: String)
private class Final<T>(val value: T)
