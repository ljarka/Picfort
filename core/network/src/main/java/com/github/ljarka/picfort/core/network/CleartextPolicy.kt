package com.github.ljarka.picfort.core.network

import java.io.IOException
import okhttp3.Interceptor
import okhttp3.Response

class CleartextNotAllowedException(host: String) : IOException(cleartextNotAllowedMessage(host))

/**
 * Self-hosted servers often live on http://192.168.x.x, so cleartext can't be
 * disabled globally (and Android's network security config can't express IP
 * ranges). Instead, plain HTTP is refused for anything that isn't a LAN,
 * loopback or VPN address, so passwords and tokens never cross the internet
 * unencrypted.
 */
class CleartextPolicyInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        if (!url.isHttps && !isLocalNetworkHost(url.host)) {
            throw CleartextNotAllowedException(url.host)
        }
        return chain.proceed(chain.request())
    }
}
