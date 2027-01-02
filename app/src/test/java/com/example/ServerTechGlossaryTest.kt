package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.example.data.db.CustomServerEntity
import com.example.ui.MainUiState
import com.example.ui.components.ServerTechGlossary
import com.example.ui.screens.MonitorScreen
import com.example.ui.screens.ServersScreen
import com.example.ui.theme.V2FailoverTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ServerTechGlossaryTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleServer(
        id: Long = 7L,
        protocol: String = "vless",
        network: String = "xhttp",
        security: String = "reality",
        hasFragment: Boolean = true
    ) = CustomServerEntity(
        id = id,
        subscriptionId = 1L,
        remarks = "DE Test Node",
        countryCode = "DE",
        countryFlag = "🇩🇪",
        routeGroup = null,
        protocol = protocol,
        network = network,
        networkMode = "packet-up",
        security = security,
        hasFragment = hasFragment,
        socksHost = "127.0.0.1",
        socksPort = 10808,
        ruDomainsCount = 0,
        emptyIpEntriesCount = 0,
        rawJson = """{"outbounds":[]}""",
        isActive = true
    )

    @Test
    fun lookup_resolvesAllSupportedSettingTypesWithRussianExplanations() {
        val keys = listOf(
            "xhttp", "splithttp", "grpc", "ws", "websocket", "httpupgrade",
            "tcp", "raw", "kcp", "mkcp", "h2", "http", "hysteria",
            "reality", "tls", "none",
            "vless", "vmess", "trojan", "shadowsocks", "ss",
            "hysteria2", "hy2", "wireguard", "wg", "socks", "socks5",
            "fragment", "noises", "salamander", "packet-up", "stream-up", "stream-one"
        )
        keys.forEach { key ->
            val info = ServerTechGlossary.lookup(key)
            assertNotNull("Expected explanation for '$key'", info)
            assertTrue("Title blank for '$key'", info!!.title.isNotBlank())
            assertTrue("Category blank for '$key'", info.category.isNotBlank())
            assertTrue("Summary blank for '$key'", info.summary.isNotBlank())
            assertTrue("bestFor empty for '$key'", info.bestFor.isNotEmpty())
        }
        assertEquals("xhttp", ServerTechGlossary.lookup("splithttp")?.key)
        assertEquals("ws", ServerTechGlossary.lookup("websocket")?.key)
        assertEquals("tcp", ServerTechGlossary.lookup("raw")?.key)
        assertEquals("kcp", ServerTechGlossary.lookup("mkcp")?.key)
        assertEquals("shadowsocks", ServerTechGlossary.lookup("ss")?.key)
        assertEquals("hysteria2", ServerTechGlossary.lookup("hy2")?.key)
        assertEquals("wireguard", ServerTechGlossary.lookup("wg")?.key)
    }

    @Test
    fun buildServerBadges_skipsNoneSecurityAndDeduplicatesWireGuardAndHysteria() {
        val vlessBadges = ServerTechGlossary.buildServerBadges("vless", "xhttp", "reality", true)
        assertEquals(listOf("vless", "xhttp", "reality", "fragment"), vlessBadges.map { it.key })

        val ssBadges = ServerTechGlossary.buildServerBadges("shadowsocks", "tcp", "none", false)
        assertEquals(listOf("shadowsocks", "tcp"), ssBadges.map { it.key })
        assertFalse(ssBadges.any { it.key == "none" })
        assertFalse(ssBadges.any { it.key == "fragment" })

        val wgBadges = ServerTechGlossary.buildServerBadges("wireguard", "wireguard", "none", false)
        assertEquals(listOf("wireguard"), wgBadges.map { it.key })

        val hy2Badges = ServerTechGlossary.buildServerBadges("hysteria2", "hysteria", "tls", false)
        assertEquals(listOf("hysteria2", "hysteria", "tls"), hy2Badges.map { it.key })
        assertEquals("QUIC", hy2Badges[1].label)
    }

    @Test
    fun serversScreen_tappingTechBadgeOpensAndClosesExplanationDialog() {
        val server = sampleServer(id = 7L, protocol = "vless", network = "xhttp", security = "reality", hasFragment = true)
        composeRule.setContent {
            V2FailoverTheme(darkTheme = false) {
                ServersScreen(
                    state = MainUiState(servers = listOf(server), activeServer = server),
                    onScanAll = {},
                    onScanService = { _, _ -> },
                    onProbeServer = {},
                    onStopScan = {},
                    onSelectBestGemini = {},
                    onRefreshSubscriptions = {},
                    onImportText = { _, _ -> },
                    onImportUrl = { _, _ -> },
                    onImportFile = {},
                    onLoadSample = {},
                    onSetActive = {},
                    onInspectPatch = {},
                    onDismissPatch = {},
                    onUnban = {},
                    onDelete = {},
                    onShowMessage = {}
                )
            }
        }

        composeRule.onNode(hasScrollToIndexAction())
            .performScrollToNode(hasTestTag("server_tech_7_xhttp"))
        composeRule.onNodeWithTag("server_tech_7_xhttp").performClick()

        composeRule.onNodeWithText("XHTTP (SplitHTTP)").assertIsDisplayed()
        composeRule.onNodeWithText("Для чего подходит лучше всего").assertIsDisplayed()

        composeRule.onNodeWithTag("tech_info_dialog_close").performClick()
        composeRule.onNodeWithText("XHTTP (SplitHTTP)").assertDoesNotExist()
    }

    @Test
    fun monitorScreen_tappingHeroRealityBadgeOpensExplanationDialog() {
        val server = sampleServer(id = 9L, protocol = "vless", network = "grpc", security = "reality", hasFragment = false)
        composeRule.setContent {
            V2FailoverTheme(darkTheme = false) {
                MonitorScreen(
                    state = MainUiState(servers = listOf(server), activeServer = server),
                    onCheckNow = {},
                    onScanAll = {},
                    onScanGeminiAll = {},
                    onStopScan = {},
                    onSelectBestGemini = {},
                    onToggleRequireGemini = {},
                    onToggleVpn = {},
                    onToggleService = {},
                    onLoadSample = {},
                    onOpenServers = {},
                    onOpenSplitTunnel = {},
                    onSelectServer = {},
                    onInspectPatch = {}
                )
            }
        }

        composeRule.onNodeWithTag("monitor_tech_reality").performClick()
        composeRule.onNodeWithText("Для чего подходит лучше всего").assertIsDisplayed()
        composeRule.onNodeWithText("Продвинутая маскировка TLS", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("tech_info_dialog_close").performClick()
        composeRule.onNodeWithText("Для чего подходит лучше всего").assertDoesNotExist()
    }
}
