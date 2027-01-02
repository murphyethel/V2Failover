package com.example

import com.example.core.ClashYamlParser
import com.example.core.ServerConfigSummaryExtractor
import com.example.core.ShareLinkConverter
import com.example.core.SubscriptionParser
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ShareLinkAndClashParserTest {

    @Test
    fun hysteria2Link_parsesWithSalamanderObfsAndPortHopping() {
        val link = "hysteria2://secret-auth@hy.example.com:443,8000-9000/?sni=cdn.example.com&obfs=salamander&obfs-password=salpass&insecure=1#HY2%20DE"
        assertTrue(ShareLinkConverter.isSupportedLink(link))
        val jsonStr = ShareLinkConverter.convertToXrayJson(link)
        assertNotNull(jsonStr)

        val root = JSONObject(jsonStr!!)
        assertEquals("HY2 DE", root.getString("remarks"))
        val proxy = root.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("hysteria", proxy.getString("protocol"))
        assertEquals(2, proxy.getJSONObject("settings").getInt("version"))
        assertEquals("hy.example.com", proxy.getJSONObject("settings").getString("address"))
        assertEquals(443, proxy.getJSONObject("settings").getInt("port"))

        val stream = proxy.getJSONObject("streamSettings")
        assertEquals("hysteria", stream.getString("network"))
        assertEquals("tls", stream.getString("security"))
        assertEquals("cdn.example.com", stream.getJSONObject("tlsSettings").getString("serverName"))
        assertTrue(stream.getJSONObject("tlsSettings").getBoolean("allowInsecure"))
        assertEquals("h3", stream.getJSONObject("tlsSettings").getJSONArray("alpn").getString(0))
        assertEquals("secret-auth", stream.getJSONObject("hysteriaSettings").getString("auth"))

        val udpMask = stream.getJSONObject("finalmask").getJSONArray("udp").getJSONObject(0)
        assertEquals("salamander", udpMask.getString("type"))
        assertEquals("salpass", udpMask.getJSONObject("settings").getString("password"))

        val summary = ServerConfigSummaryExtractor.extract(jsonStr)
        assertEquals("hysteria", summary.protocol)
        assertEquals("secret-auth", summary.credentialValue)
        assertEquals("salamander", summary.obfsType)
        assertEquals("salpass", summary.obfsPassword)
    }

    @Test
    fun wireguardLink_parsesWithNoKernelTunAndReserved() {
        val link = "wireguard://privKey123@wg.example.com:51820?publickey=pubKey456&address=172.16.0.2/32,fd00::2/128&reserved=1,2,3&mtu=1280&presharedkey=psk789#WG%20FI"
        val jsonStr = ShareLinkConverter.convertToXrayJson(link)
        assertNotNull(jsonStr)

        val root = JSONObject(jsonStr!!)
        val proxy = root.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("wireguard", proxy.getString("protocol"))
        val settings = proxy.getJSONObject("settings")
        assertTrue(settings.getBoolean("noKernelTun"))
        assertEquals("privKey123", settings.getString("secretKey"))
        assertEquals(1280, settings.getInt("mtu"))
        assertEquals(2, settings.getJSONArray("address").length())
        assertEquals(3, settings.getJSONArray("reserved").length())

        val peer = settings.getJSONArray("peers").getJSONObject(0)
        assertEquals("pubKey456", peer.getString("publicKey"))
        assertEquals("wg.example.com:51820", peer.getString("endpoint"))
        assertEquals("psk789", peer.getString("preSharedKey"))

        val summary = ServerConfigSummaryExtractor.extract(jsonStr)
        assertEquals("wireguard", summary.protocol)
        assertEquals("wg.example.com", summary.address)
        assertEquals(51820, summary.port)
        assertEquals("1,2,3", summary.wgReserved)
        assertEquals(1280, summary.wgMtu)
    }

    @Test
    fun socks5Link_parsesCredentialsAndAddress() {
        val link = "socks5://alice:bobpass@198.51.100.10:1080#SOCKS%20NL"
        val jsonStr = ShareLinkConverter.convertToXrayJson(link)
        assertNotNull(jsonStr)

        val root = JSONObject(jsonStr!!)
        val proxy = root.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("socks", proxy.getString("protocol"))
        val srv = proxy.getJSONObject("settings").getJSONArray("servers").getJSONObject(0)
        assertEquals("198.51.100.10", srv.getString("address"))
        assertEquals(1080, srv.getInt("port"))
        val user = srv.getJSONArray("users").getJSONObject(0)
        assertEquals("alice", user.getString("user"))
        assertEquals("bobpass", user.getString("pass"))
    }

    @Test
    fun vmessUriStyle_parsesLikeV2Box() {
        val link = "vmess://11111111-2222-3333-4444-555555555555@vm.example.com:443?type=ws&security=tls&path=/vm&host=cdn.vm.example.com&sni=cdn.vm.example.com&ed=2048#VM%20URI"
        val jsonStr = ShareLinkConverter.convertToXrayJson(link)
        assertNotNull(jsonStr)

        val root = JSONObject(jsonStr!!)
        assertEquals("VM URI", root.getString("remarks"))
        val proxy = root.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("vmess", proxy.getString("protocol"))
        val ws = proxy.getJSONObject("streamSettings").getJSONObject("wsSettings")
        assertEquals("/vm?ed=2048", ws.getString("path"))
        assertEquals("cdn.vm.example.com", ws.getJSONObject("headers").getString("Host"))
    }

    @Test
    fun shadowsocksV2rayPlugin_parsesWsTls() {
        val link = "ss://YWVzLTI1Ni1nY206bXlwYXNz@ss.example.com:443?plugin=v2ray-plugin%3Bmode%3Dwebsocket%3Btls%3Bhost%3Dss.cdn.example.com%3Bpath%3D%2Fss#SS%20WS"
        val jsonStr = ShareLinkConverter.convertToXrayJson(link)
        assertNotNull(jsonStr)

        val root = JSONObject(jsonStr!!)
        val proxy = root.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("shadowsocks", proxy.getString("protocol"))
        val stream = proxy.getJSONObject("streamSettings")
        assertEquals("ws", stream.getString("network"))
        assertEquals("tls", stream.getString("security"))
        assertEquals("/ss", stream.getJSONObject("wsSettings").getString("path"))
        assertEquals("ss.cdn.example.com", stream.getJSONObject("tlsSettings").getString("serverName"))
    }

    @Test
    fun vlessRealityPqvAndKcp_preserveParameters() {
        val realityLink = "vless://aaaa-bbbb@r.example.com:443?type=tcp&security=reality&pbk=PUBKEY&sid=01ab&sni=yahoo.com&pqv=MLDSA_VAL#VLESS%20PQV"
        val realityJson = ShareLinkConverter.convertToXrayJson(realityLink)!!
        val summary = ServerConfigSummaryExtractor.extract(realityJson)
        assertEquals("MLDSA_VAL", summary.realityMldsa65Verify)
        assertEquals("PUBKEY", summary.realityPublicKey)
        assertEquals("01ab", summary.realityShortId)

        val kcpLink = "vless://cccc-dddd@k.example.com:8443?type=mkcp&headerType=srtp&seed=myseed#VLESS%20KCP"
        val kcpJson = ShareLinkConverter.convertToXrayJson(kcpLink)!!
        val kcpStream = JSONObject(kcpJson).getJSONArray("outbounds").getJSONObject(0).getJSONObject("streamSettings")
        assertEquals("kcp", kcpStream.getString("network"))
        assertEquals("srtp", kcpStream.getJSONObject("kcpSettings").getJSONObject("header").getString("type"))
        assertEquals("myseed", kcpStream.getJSONObject("kcpSettings").getString("seed"))
    }

    @Test
    fun clashYamlParser_handlesBlockAndFlowStyleProxies() {
        val yaml = """
            port: 7890
            proxies:
              - name: DE Reality
                type: vless
                server: de.example.com
                port: 443
                uuid: 11111111-1111-1111-1111-111111111111
                tls: true
                servername: example.org
                reality-opts:
                  public-key: rpk123
                  short-id: ab12
              - {name: HY2 NL, type: hysteria2, server: nl.example.com, port: 443, password: pw, sni: nl.example.com, obfs: salamander, obfs-password: opw, skip-cert-verify: true}
            proxy-groups:
              - name: Auto
                type: select
        """.trimIndent()

        assertTrue(ClashYamlParser.looksLikeClashYaml(yaml))
        val parsed = SubscriptionParser.parse(yaml)
        assertEquals(2, parsed.size)
        assertEquals("DE Reality", JSONObject(parsed[0].rawJson).getString("remarks"))
        assertEquals("reality", JSONObject(parsed[0].rawJson).getJSONArray("outbounds").getJSONObject(0).getJSONObject("streamSettings").getString("security"))
        assertEquals("HY2 NL", JSONObject(parsed[1].rawJson).getString("remarks"))
        assertEquals("hysteria", JSONObject(parsed[1].rawJson).getJSONArray("outbounds").getJSONObject(0).getString("protocol"))
    }

    @Test
    fun unsupportedSchemes_reportHonestMessage() {
        val desc = SubscriptionParser.describeUnrecognized("tuic://uuid:pass@host:443#TUIC")
        assertTrue(desc.contains("tuic://", ignoreCase = true) || desc.contains("libXray", ignoreCase = true))
        assertFalse(ShareLinkConverter.isSupportedLink("tuic://uuid:pass@host:443#TUIC"))
        assertFalse(ShareLinkConverter.isSupportedLink("ssr://abc123"))
    }
}
