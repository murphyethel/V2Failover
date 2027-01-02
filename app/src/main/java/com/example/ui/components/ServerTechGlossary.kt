package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale

data class TechExplanation(
    val key: String,
    val title: String,
    val category: String,
    val summary: String,
    val bestFor: List<String>,
    val tradeoff: String? = null
)

enum class TechBadgeTone {
    PROTOCOL,
    TRANSPORT,
    SECURITY,
    ANTI_DPI
}

data class ServerTechBadge(
    val label: String,
    val key: String,
    val tone: TechBadgeTone
)

object ServerTechGlossary {

    private val entries: Map<String, TechExplanation> = mapOf(
        // Transports
        "xhttp" to TechExplanation(
            key = "xhttp",
            title = "XHTTP (SplitHTTP)",
            category = "Транспорт",
            summary = "Современный способ маскировки VPN-трафика под обычные HTTP/2 и HTTP/3 запросы, которые разбиваются на мелкие части и выглядят как загрузка сайтов.",
            bestFor = listOf(
                "Сложных блокировок и жёсткой фильтрации провайдеров (DPI)",
                "Стабильной работы через CDN и обратные прокси (например, Cloudflare)",
                "Замены старых WebSocket и gRPC, когда они начинают резаться"
            ),
            tradeoff = "Иногда даёт чуть выше задержку и расход трафика на заголовки, чем чистый TCP."
        ),
        "grpc" to TechExplanation(
            key = "grpc",
            title = "gRPC",
            category = "Транспорт",
            summary = "Передаёт трафик внутри HTTP/2-соединений — точно так же общаются между собой многие мобильные приложения и облачные сервисы.",
            bestFor = listOf(
                "Мобильных сетей, где важна устойчивость при смене Wi‑Fi ↔ 4G/5G",
                "Обхода провайдеров, которые режут обычные долгие TCP-сессии",
                "Работы через CDN и балансировщики с поддержкой HTTP/2"
            ),
            tradeoff = "Немного выше накладные расходы и пинг, чем у прямого TCP + REALITY; на некоторых сетях может ограничиваться скорость."
        ),
        "ws" to TechExplanation(
            key = "ws",
            title = "WebSocket (WS)",
            category = "Транспорт",
            summary = "Классический транспорт поверх HTTP/1.1, который открывает постоянный двусторонний канал — как в онлайн-чатах и биржах.",
            bestFor = listOf(
                "Серверов за CDN (Cloudflare и аналоги), чтобы скрыть реальный IP",
                "Старых клиентов и универсальной совместимости",
                "Мягких ограничений, когда достаточно базовой маскировки под сайт"
            ),
            tradeoff = "Считается менее скрытным, чем XHTTP и REALITY; на сетях с сильным DPI чаще замедляется или блокируется."
        ),
        "httpupgrade" to TechExplanation(
            key = "httpupgrade",
            title = "HTTPUpgrade",
            category = "Транспорт",
            summary = "Облегчённая альтернатива WebSocket: использует стандартный HTTP-переход на прямое соединение без лишнего обёртывания каждого пакета.",
            bestFor = listOf(
                "Работы через Nginx / CDN с более высокой скоростью, чем у WebSocket",
                "Стриминга видео и загрузки файлов без лишних задержек",
                "Серверов, где нужен простой HTTP-транспорт вместо сложного gRPC"
            ),
            tradeoff = "Нужна поддержка на стороне сервера и прокси; против сильной фильтрации уступает XHTTP и REALITY."
        ),
        "tcp" to TechExplanation(
            key = "tcp",
            title = "TCP (RAW)",
            category = "Транспорт",
            summary = "Прямое соединение без лишней обёртки и посредников. Максимально простой и быстрый путь данных до сервера.",
            bestFor = listOf(
                "Максимальной скорости, YouTube в 4K и скачивания больших файлов",
                "Онлайн-игр и звонков, где важен минимальный пинг",
                "Работы в связке с REALITY или XTLS-Vision"
            ),
            tradeoff = "Без REALITY/TLS легко определяется; лучше всего работает именно вместе с современной защитой."
        ),
        "kcp" to TechExplanation(
            key = "kcp",
            title = "mKCP (UDP)",
            category = "Транспорт",
            summary = "Передача данных поверх UDP с ускоренным восстановлением потерянных пакетов.",
            bestFor = listOf(
                "Плохой связи с высокой потерей пакетов (слабый 3G/4G, загруженный Wi‑Fi)",
                "Ускорения загрузки сайтов там, где TCP постоянно «тормозит»"
            ),
            tradeoff = "Расходует больше трафика и чаще ограничивается провайдерами, которые режут неизвестный UDP."
        ),
        "h2" to TechExplanation(
            key = "h2",
            title = "HTTP/2 (H2)",
            category = "Транспорт",
            summary = "Мультиплексирование трафика внутри одного HTTP/2-соединения поверх TLS.",
            bestFor = listOf(
                "Обхода простых блокировок через маскировку под HTTPS-сайт",
                "Одновременной загрузки множества вкладок и медиа без повторных подключений"
            ),
            tradeoff = "Устаревает в пользу XHTTP и gRPC; на плохих каналах с потерей пакетов может подтормаживать."
        ),
        "hysteria" to TechExplanation(
            key = "hysteria",
            title = "QUIC / Hysteria2",
            category = "Транспорт",
            summary = "Скоростной транспорт на базе UDP/QUIC с агрессивным алгоритмом контроля перегрузки, рассчитанный на нестабильные каналы.",
            bestFor = listOf(
                "Максимальной скорости на слабом, дальнем или «шумном» интернете",
                "Просмотра видео в высоком качестве и быстрых загрузок",
                "Обхода ограничений скорости, которые бьют по TCP"
            ),
            tradeoff = "Если оператор полностью блокирует или сильно режет UDP (часто в мобильных сетях), может не подключиться."
        ),

        // Security
        "reality" to TechExplanation(
            key = "reality",
            title = "REALITY",
            category = "Защита",
            summary = "Продвинутая маскировка TLS: сервер «притворяется» настоящим популярным сайтом без собственного домена и сертификата, защищаясь от активной проверки цензором.",
            bestFor = listOf(
                "Самой надёжной маскировки от блокировок и DPI",
                "Ежедневной работы в сетях с жёсткой фильтрацией",
                "Быстрого соединения (особенно в паре с TCP/Vision или XHTTP)"
            ),
            tradeoff = "Работает напрямую с сервером (не через Cloudflare CDN) и требует точной настройки SNI и ключей."
        ),
        "tls" to TechExplanation(
            key = "tls",
            title = "TLS",
            category = "Защита",
            summary = "Стандартное шифрование интернета (как значок замка в браузере), защищающее соединение по домену и сертификату сервера.",
            bestFor = listOf(
                "Надёжного шифрования трафика между телефоном и сервером",
                "Работы через CDN, Nginx и собственные домены",
                "Сочетаний с WS, gRPC, HTTPUpgrade и XHTTP"
            ),
            tradeoff = "Для максимальной скрытности важно, чтобы у сервера был свой домен и современный отпечаток браузера (uTLS)."
        ),
        "none" to TechExplanation(
            key = "none",
            title = "Без TLS",
            category = "Защита",
            summary = "Отдельный слой TLS не используется — шифрование либо встроено в сам протокол (например, WireGuard / Shadowsocks), либо отсутствует (SOCKS5).",
            bestFor = listOf(
                "Протоколов со своим шифрованием (WireGuard, Shadowsocks)",
                "Локальных или внутренних корпоративных сетей"
            ),
            tradeoff = "Не подходит для открытого интернета без шифрования на уровне протокола."
        ),

        // Protocols
        "vless" to TechExplanation(
            key = "vless",
            title = "VLESS",
            category = "Протокол",
            summary = "Лёгкий и быстрый современный протокол без лишнего двойного шифрования: вся защита обычно ложится на TLS или REALITY.",
            bestFor = listOf(
                "Почти любых задач: YouTube, мессенджеры, работа, игры",
                "Экономии батареи и ресурсов смартфона",
                "Максимальной совместимости с REALITY, XHTTP, gRPC и Vision"
            ),
            tradeoff = "Без включённого TLS/REALITY сам по себе трафик не шифрует."
        ),
        "vmess" to TechExplanation(
            key = "vmess",
            title = "VMess",
            category = "Протокол",
            summary = "Проверенный протокол предыдущего поколения из экосистемы V2Ray со встроенным шифрованием и проверкой времени.",
            bestFor = listOf(
                "Совместимости со старыми подписками и корпоративными серверами",
                "Работы через WebSocket / CDN там, где ещё не перешли на VLESS"
            ),
            tradeoff = "Тяжелее и чуть медленнее VLESS; критичен к точному времени на телефоне."
        ),
        "trojan" to TechExplanation(
            key = "trojan",
            title = "Trojan",
            category = "Протокол",
            summary = "Протокол, созданный специально для маскировки VPN под обычный HTTPS-сайт: при неправильном пароле сервер ведёт себя как простой веб-сервер.",
            bestFor = listOf(
                "Тихого и стабильного обхода классических блокировок",
                "Серверов с собственным доменом и TLS-сертификатом",
                "Повседневного серфинга и просмотра видео"
            ),
            tradeoff = "Против самых современных систем анализа (DPI) обычно уступает связке VLESS + REALITY."
        ),
        "shadowsocks" to TechExplanation(
            key = "shadowsocks",
            title = "Shadowsocks (SS)",
            category = "Протокол",
            summary = "Очень быстрый и лёгкий шифрованный прокси, который широко используется как запасной или высокоскоростной вариант.",
            bestFor = listOf(
                "Максимальной скорости и минимальной нагрузки на батарею",
                "Загрузок, стриминга и сетей с мягкой фильтрацией",
                "Дополнительной защиты поверх обфускации (v2ray-plugin)"
            ),
            tradeoff = "В чистом виде без плагинов легче распознаётся жёстким DPI; чаще хорош как быстрый сервер."
        ),
        "hysteria2" to TechExplanation(
            key = "hysteria2",
            title = "Hysteria2",
            category = "Протокол",
            summary = "Высокоскоростной протокол на основе UDP/QUIC с маскировкой под обычный веб-трафик и поддержкой обфускации Salamander.",
            bestFor = listOf(
                "Очень быстрого видео, скачиваний и тяжёлого трафика",
                "Плохого или нестабильного сигнала, где TCP сильно проседает",
                "Обхода провайдеров, которые замедляют TCP-соединения"
            ),
            tradeoff = "Может хуже работать в сетях, где оператор жестко ограничивает UDP (например, часть мобильных вышек)."
        ),
        "wireguard" to TechExplanation(
            key = "wireguard",
            title = "WireGuard",
            category = "Протокол",
            summary = "Сверхлёгкий и очень быстрый современный VPN-протокол с минимальным кодом и низким расходом заряда.",
            bestFor = listOf(
                "Высокой скорости, онлайн-игр и торрентов в странах без блокировок UDP",
                "Долгая работа от батареи на смартфоне",
                "Домашних и офисных VPN-туннелей"
            ),
            tradeoff = "Не маскирует трафик под сайты, поэтому легко блокируется системами DPI."
        ),
        "socks" to TechExplanation(
            key = "socks",
            title = "SOCKS5",
            category = "Протокол",
            summary = "Простой сетевой прокси-протокол без собственного шифрования и маскировки.",
            bestFor = listOf(
                "Проброса трафика через уже защищённый локальный туннель или доверенный сервер",
                "Тестирования, отладки и совместимости со специализированными приложениями"
            ),
            tradeoff = "Не шифрует трафик сам по себе и не обходит серьёзные блокировки."
        ),

        // Anti-DPI / Modes
        "fragment" to TechExplanation(
            key = "fragment",
            title = "Fragment (Фрагментация)",
            category = "Анти-DPI",
            summary = "Нарезает первый пакет рукопожатия (TLS ClientHello) на несколько мелких кусочков с небольшой паузой, мешая фильтрам провайдера прочитать имя сайта (SNI).",
            bestFor = listOf(
                "Обхода блокировок по домену (SNI), когда обычный TLS не подключается",
                "Усиления стабильности WS, gRPC и других TLS-серверов на мобильной связи",
                "Замедленного YouTube и сайтов, которые «подвисают» на старте"
            ),
            tradeoff = "Добавляет миллисекунды на установку соединения; для уже работающего REALITY обычно не требуется."
        ),
        "noises" to TechExplanation(
            key = "noises",
            title = "Noises (Шумовые пакеты)",
            category = "Анти-DPI",
            summary = "Отправляет небольшие случайные UDP-пакеты перед основным соединением, чтобы сбить с толку сигнатурные фильтры.",
            bestFor = listOf(
                "Стабилизации UDP-подключений в сетях с жёстким DPI",
                "Ситуаций, когда чистый QUIC/WireGuard перестаёт проходить"
            ),
            tradeoff = "Немного увеличивает стартовую задержку и расход трафика."
        ),
        "salamander" to TechExplanation(
            key = "salamander",
            title = "Salamander (Обфускация)",
            category = "Анти-DPI",
            summary = "Встроенная маскировка пакетов Hysteria2: делает трафик непохожим на стандартный QUIC, превращая его в случайный поток байтов.",
            bestFor = listOf(
                "Использования Hysteria2 в сетях, где обычный QUIC распознаётся и блокируется"
            ),
            tradeoff = "Чуть снижает максимальную пропускную способность на слабых процессорах."
        ),
        "packet-up" to TechExplanation(
            key = "packet-up",
            title = "packet-up (режим XHTTP)",
            category = "Режим XHTTP",
            summary = "Отправляет данные клиента сериями отдельных HTTP-запросов, а получает поток назад — максимально похоже на обычный браузер.",
            bestFor = listOf(
                "Обхода самых строгих фильтров и работы через привередливые CDN"
            ),
            tradeoff = "Выше нагрузка и задержка, чем у stream-one."
        ),
        "stream-up" to TechExplanation(
            key = "stream-up",
            title = "stream-up (режим XHTTP)",
            category = "Режим XHTTP",
            summary = "Держит отдельный поток на отправку и отдельный на получение — хороший баланс скорости и совместимости с прокси.",
            bestFor = listOf(
                "Ежедневной работы через Nginx / CDN с высокой скоростью"
            )
        ),
        "stream-one" to TechExplanation(
            key = "stream-one",
            title = "stream-one (режим XHTTP)",
            category = "Режим XHTTP",
            summary = "Использует один двунаправленный HTTP-поток для отправки и получения данных — самый быстрый режим XHTTP.",
            bestFor = listOf(
                "Максимальной скорости и минимальной задержки в XHTTP при прямом подключении"
            ),
            tradeoff = "Некоторые CDN и старые обратные прокси не поддерживают этот режим."
        )
    )

    private val aliases: Map<String, String> = mapOf(
        "splithttp" to "xhttp",
        "websocket" to "ws",
        "raw" to "tcp",
        "mkcp" to "kcp",
        "http" to "h2",
        "http2" to "h2",
        "ss" to "shadowsocks",
        "shadowsocks2022" to "shadowsocks",
        "hy2" to "hysteria2",
        "quic" to "hysteria",
        "wg" to "wireguard",
        "socks5" to "socks",
        "socks4" to "socks",
        "fragmentation" to "fragment"
    )

    fun normalizeKey(rawKey: String): String {
        val cleaned = rawKey.trim().lowercase(Locale.US)
        return aliases[cleaned] ?: cleaned
    }

    fun lookup(rawKey: String): TechExplanation? {
        val key = normalizeKey(rawKey)
        return entries[key]
    }

    fun buildServerBadges(
        protocol: String,
        network: String,
        security: String,
        hasFragment: Boolean
    ): List<ServerTechBadge> {
        val badges = mutableListOf<ServerTechBadge>()
        val protoNorm = protocol.trim().lowercase(Locale.US)
        val netNorm = network.trim().lowercase(Locale.US)
        val secNorm = security.trim().lowercase(Locale.US)

        if (protoNorm.isNotBlank() && protoNorm != "unknown") {
            val label = when (normalizeKey(protoNorm)) {
                "shadowsocks" -> "SS"
                "hysteria2" -> "HYSTERIA2"
                "wireguard" -> "WIREGUARD"
                "socks" -> "SOCKS5"
                else -> protoNorm.uppercase(Locale.US)
            }
            badges.add(ServerTechBadge(label = label, key = normalizeKey(protoNorm), tone = TechBadgeTone.PROTOCOL))
        }

        val skipDuplicateNetwork =
            netNorm.isBlank() ||
                netNorm == "unknown" ||
                (normalizeKey(netNorm) == "wireguard" && normalizeKey(protoNorm) == "wireguard") ||
                (normalizeKey(netNorm) == "socks" && normalizeKey(protoNorm) == "socks")

        if (!skipDuplicateNetwork) {
            val netKey = normalizeKey(netNorm)
            val label = when {
                netKey == "hysteria" && normalizeKey(protoNorm) == "hysteria2" -> "QUIC"
                netKey == "httpupgrade" -> "HTTPUPGRADE"
                netKey == "grpc" -> "gRPC"
                else -> netKey.uppercase(Locale.US)
            }
            badges.add(ServerTechBadge(label = label, key = netKey, tone = TechBadgeTone.TRANSPORT))
        }

        if (secNorm.isNotBlank() && secNorm != "none" && secNorm != "unknown") {
            val secKey = normalizeKey(secNorm)
            badges.add(
                ServerTechBadge(
                    label = secKey.uppercase(Locale.US),
                    key = secKey,
                    tone = TechBadgeTone.SECURITY
                )
            )
        }

        if (hasFragment) {
            badges.add(ServerTechBadge(label = "FRAGMENT", key = "fragment", tone = TechBadgeTone.ANTI_DPI))
        }

        return badges
    }
}

@Composable
fun techBadgeColor(tone: TechBadgeTone): Color = when (tone) {
    TechBadgeTone.PROTOCOL -> MaterialTheme.colorScheme.primary
    TechBadgeTone.TRANSPORT -> MaterialTheme.colorScheme.secondary
    TechBadgeTone.SECURITY -> Color(0xFF00897B)
    TechBadgeTone.ANTI_DPI -> MaterialTheme.colorScheme.tertiary
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ServerTechBadgesRow(
    protocol: String,
    network: String,
    security: String,
    hasFragment: Boolean,
    onTechClick: (String) -> Unit,
    modifier: Modifier = Modifier,
    testTagPrefix: String? = null
) {
    val badges = ServerTechGlossary.buildServerBadges(
        protocol = protocol,
        network = network,
        security = security,
        hasFragment = hasFragment
    )
    if (badges.isEmpty()) return

    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        badges.forEach { badge ->
            val hasInfo = ServerTechGlossary.lookup(badge.key) != null
            val tagModifier = if (testTagPrefix != null) {
                Modifier.testTag("${testTagPrefix}_${badge.key}")
            } else {
                Modifier
            }
            TechBadge(
                text = badge.label,
                color = techBadgeColor(badge.tone),
                onClick = if (hasInfo) ({ onTechClick(badge.key) }) else null,
                modifier = tagModifier
            )
        }
    }
}

@Composable
fun TechInfoDialog(
    explanation: TechExplanation,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill(
                    label = explanation.category,
                    tone = StatusTone.INFO,
                    showDot = false
                )
                Text(
                    text = explanation.title,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = explanation.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Для чего подходит лучше всего",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        explanation.bestFor.forEach { item ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircleOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .size(16.dp)
                                )
                                Text(
                                    text = item,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                explanation.tradeoff?.let { note ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "Важно:",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        Text(
                            text = note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("tech_info_dialog_close"),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Понятно")
            }
        }
    )
}
