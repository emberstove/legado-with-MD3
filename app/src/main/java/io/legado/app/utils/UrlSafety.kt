package io.legado.app.utils

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 对外部传入 URL 的 SSRF 防护：只接受 http/https，并拒绝回环、私网、链路本地等内网地址。
 * 注意：不做 DNS 解析，域名解析到内网 IP 的情况不在拦截范围内。
 */
object UrlSafety {

    fun isAllowedRemoteUrl(url: String): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        if (parsed.scheme != "http" && parsed.scheme != "https") return false
        return !isPrivateOrLoopbackHost(parsed.host)
    }

    fun isPrivateOrLoopbackHost(host: String): Boolean {
        val h = host.trim().lowercase().trimEnd('.')
        if (h.isEmpty()) return true
        if (h == "localhost" || h.endsWith(".localhost")) return true
        if (h.contains(':')) {
            // IPv6 字面量（OkHttp 返回的主机名不带方括号）
            if (h == "::" || h == "::1") return true
            if (h.startsWith("fc") || h.startsWith("fd")) return true // fc00::/7
            if (h.startsWith("fe8") || h.startsWith("fe9") ||
                h.startsWith("fea") || h.startsWith("feb")
            ) return true // fe80::/10
            if (h.startsWith("::ffff:")) {
                return isPrivateOrLoopbackHost(h.removePrefix("::ffff:"))
            }
            return false
        }
        val parts = h.split('.')
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false
        return when (octets[0]) {
            0, 10, 127 -> true
            100 -> octets[1] in 64..127 // 100.64.0.0/10 CGNAT
            169 -> octets[1] == 254 // 169.254.0.0/16
            172 -> octets[1] in 16..31 // 172.16.0.0/12
            192 -> octets[1] == 168 // 192.168.0.0/16
            else -> false
        }
    }
}
