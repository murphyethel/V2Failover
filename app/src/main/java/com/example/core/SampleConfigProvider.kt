package com.example.core

/**
 * Provides the exact anonymized Custom Xray JSON structure shared by the user
 * ONLY when explicitly requested via the "Загрузить ваш пример JSON" button.
 */
object SampleConfigProvider {

    val userExampleJson: String = """
{
  "dns": {
    "servers": [
      {
        "address": "https://77.88.8.8/dns-query",
        "domains": [
          "domain:101hotels.com",
          "domain:2gis.com",
          "domain:4pda.to",
          "domain:alfabank.com",
          "domain:aviasales.com",
          "domain:avito.com",
          "domain:boosty.to",
          "domain:cdek.com",
          "domain:dodois.com",
          "domain:habr.com",
          "domain:kaspersky.com",
          "domain:litres.com",
          "domain:magnit.com",
          "domain:megafon.com",
          "domain:moex.com",
          "domain:ozon.com",
          "domain:perekrestok.com",
          "domain:ru",
          "domain:sberbank.com",
          "domain:selectel.com",
          "domain:speedtest.net",
          "domain:su",
          "domain:tbank-online.com",
          "domain:timeweb.cloud",
          "domain:vk.com",
          "domain:vtb.com",
          "domain:wildberries.com",
          "domain:yandex.com",
          "domain:yandex.net",
          "domain:zvuk.com"
        ],
        "skipFallback": true
      },
      "1.1.1.1",
      "1.0.0.1"
    ],
    "queryStrategy": "UseIP"
  },
  "routing": {
    "rules": [
      {
        "type": "field",
        "ruleTag": "",
        "domain": [
          "domain:2ip.io",
          "domain:2ip.ru",
          "domain:2ip.ua"
        ],
        "outboundTag": "proxy"
      },
      {
        "type": "field",
        "ruleTag": "pro1-cashera-direct-v1",
        "domain": [
          "domain:cashera.cash",
          "domain:payform.cloud",
          "full:status.pro1reports.ru"
        ],
        "outboundTag": "direct"
      },
      {
        "type": "field",
        "protocol": [
          "bittorrent"
        ],
        "outboundTag": "direct"
      },
      {
        "type": "field",
        "ruleTag": "",
        "domain": [
          "domain:mcs.mail.ru",
          "domain:cloud.vk.com"
        ],
        "outboundTag": "proxy"
      },
      {
        "type": "field",
        "ruleTag": "pro1-ru-direct-v1",
        "domain": [
          "domain:101hotels.com",
          "domain:2gis.com",
          "domain:4pda.to",
          "domain:alfabank.com",
          "domain:aviasales.com",
          "domain:avito.com",
          "domain:boosty.to",
          "domain:habr.com",
          "domain:kaspersky.com",
          "domain:ozon.com",
          "domain:ru",
          "domain:sberbank.com",
          "domain:su",
          "domain:vk.com",
          "domain:wildberries.com",
          "domain:yandex.com"
        ],
        "outboundTag": "direct"
      },
      {
        "type": "field",
        "ruleTag": "",
        "ip": [
          "",
          ""
        ],
        "outboundTag": "direct"
      }
    ],
    "domainMatcher": "hybrid",
    "domainStrategy": "IPOnDemand",
    "balancers": []
  },
  "inbounds": [
    {
      "tag": "socks",
      "port": 10808,
      "listen": "127.0.0.1",
      "protocol": "socks",
      "settings": {
        "udp": true,
        "auth": "noauth"
      },
      "sniffing": {
        "enabled": true,
        "routeOnly": true,
        "destOverride": [
          "http",
          "tls",
          "quic"
        ]
      }
    },
    {
      "tag": "http",
      "port": 10809,
      "listen": "127.0.0.1",
      "protocol": "http",
      "settings": {
        "allowTransparent": false
      },
      "sniffing": {
        "enabled": true,
        "routeOnly": true,
        "destOverride": [
          "http",
          "tls",
          "quic"
        ]
      }
    }
  ],
  "outbounds": [
    {
      "tag": "proxy",
      "protocol": "vless",
      "settings": {
        "vnext": [
          {
            "address": "example.invalid",
            "port": 443,
            "users": [
              {
                "id": "00000000-0000-0000-0000-000000000000",
                "encryption": "none",
                "flow": ""
              }
            ]
          }
        ]
      },
      "streamSettings": {
        "network": "xhttp",
        "xhttpSettings": {
          "mode": "packet-up",
          "host": "",
          "path": "/v180158-ip2-xhttp-entry/"
        },
        "security": "tls",
        "tlsSettings": {
          "serverName": "example.invalid",
          "fingerprint": "firefox"
        }
      }
    },
    {
      "tag": "fragment",
      "protocol": "freedom",
      "settings": {
        "noises": [
          {
            "type": "rand",
            "delay": "10-16",
            "packet": "10-20"
          }
        ],
        "fragment": {
          "length": "50-100",
          "packets": "tlshello",
          "interval": "5"
        }
      }
    },
    {
      "tag": "direct",
      "protocol": "freedom"
    },
    {
      "tag": "block",
      "protocol": "blackhole"
    }
  ],
  "remarks": "🇺🇸 США · VK Cloud #6"
}
""".trimIndent()
}
