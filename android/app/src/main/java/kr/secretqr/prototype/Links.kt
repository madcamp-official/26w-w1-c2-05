package kr.secretqr.prototype

import java.net.IDN
import java.net.URI
import java.util.Locale

internal enum class LinkRisk { UNVERIFIED, CAUTION, DEMO_BLOCK }
internal enum class OpenMode { NORMAL, TEMPORARY, ASK }

internal data class LinkPreview(
    val url: String,
    val host: String,
    val risk: LinkRisk,
    val findings: List<String>,
    val kind: String,
    val mode: OpenMode,
    val guidance: String
)

internal object Links {
    private val webLink = Regex("(?i)https?://[^\\s<>\"\\u0000-\\u001f]+")
    private val controls = Regex("[\\p{Cc}\\p{Cf}\\s\\\\]")
    private val hostPort = Regex("^(\\[[0-9A-Fa-f:.]+]|[^:%@\\[\\]]+)(?::([0-9]{1,5}))?$")
    private val shorteners = setOf("bit.ly", "tinyurl.com", "t.co", "is.gd", "han.gl", "naver.me", "forms.gle", "goo.gl", "cutt.ly", "shorturl.at")
    private val signInHosts = setOf("accounts.google.com", "login.microsoftonline.com", "login.live.com", "appleid.apple.com", "nid.naver.com", "accounts.kakao.com")

    fun fromSharedText(text: String): String? {
        if (text.length > 16000) return null
        if (parse(text) != null) return text.trim()
        return webLink.findAll(text).map { it.value }.distinct().take(2).toList().singleOrNull()
    }

    fun parse(raw: String): LinkPreview? {
        val candidate = raw.trim()
        if (candidate.length !in 8..4096 || controls.containsMatchIn(candidate)) return null
        val uri = try { URI(candidate) } catch (_: Exception) { return null }
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "http" && scheme != "https") return null
        val match = hostPort.matchEntire(uri.rawAuthority ?: return null) ?: return null
        val inputHost = match.groupValues[1]
        val ipv6 = inputHost.startsWith('[')
        val host = try {
            if (ipv6) inputHost.lowercase(Locale.ROOT)
            else IDN.toASCII(inputHost.trimEnd('.'), IDN.USE_STD3_ASCII_RULES).lowercase(Locale.ROOT)
        } catch (_: IllegalArgumentException) { return null }
        if (host.isEmpty() || (!ipv6 && (host.length > 253 || host.startsWith('.')))) return null
        val port = match.groupValues[2]
        if (port.isNotEmpty() && port.toIntOrNull() !in 1..65535) return null
        val url = buildString {
            append(scheme).append("://").append(host)
            if (port.isNotEmpty()) append(':').append(port)
            append(uri.rawPath.orEmpty())
            uri.rawQuery?.let { append('?').append(it) }
            uri.rawFragment?.let { append('#').append(it) }
        }
        val asciiUrl = try { URI(url).toASCIIString() } catch (_: Exception) { return null }
        if (host == "warning.secretqr.example") {
            return LinkPreview(asciiUrl, host, LinkRisk.DEMO_BLOCK,
                listOf("경고 동작을 확인하는 예약 테스트 주소예요."), "경고 테스트", OpenMode.ASK,
                "테스트 주소로 이동하지 않아요.")
        }

        val findings = mutableListOf<String>()
        if (scheme == "http") findings += "HTTP 주소예요. 연결이 암호화되지 않을 수 있어요."
        if (host in shorteners) findings += "단축 링크예요. 최종 목적지를 확인하지 않았어요."
        if (host.split('.').any { it.startsWith("xn--") }) findings += "국제화 도메인이에요. 표시된 주소가 기대한 곳인지 확인하세요."
        if (ipv6 || host.all { it.isDigit() || it == '.' } || '.' !in host || host.endsWith(".local")) {
            findings += "IP 또는 로컬 주소예요. 대상이 맞는지 확인하세요."
        }
        if (port.isNotEmpty() && port != "443" && port != "80") findings += "일반 웹 주소와 다른 포트($port)를 사용해요."

        val path = uri.path.orEmpty()
        val kind: String
        val mode: OpenMode
        val guidance: String
        when {
            host == "forms.gle" || (host == "docs.google.com" && path.startsWith("/forms/")) -> {
                kind = "설문·양식 링크로 보임"
                mode = OpenMode.TEMPORARY
                guidance = "일회성이고 로그인할 필요가 없다면 임시 탭을 추천해요. 로그인 여부나 익명성은 확인되지 않았어요."
            }
            host in signInHosts -> {
                kind = "로그인 페이지로 보임"
                mode = OpenMode.NORMAL
                guidance = "예상한 로그인 주소가 맞고 기존 계정을 써야 한다면 일반 브라우저를 추천해요."
            }
            else -> {
                kind = "웹 링크"
                mode = OpenMode.ASK
                guidance = "기존 로그인이 필요하면 일반, 일회성 열람이라면 임시 탭을 선택하세요."
            }
        }
        return LinkPreview(asciiUrl, host, if (findings.isEmpty()) LinkRisk.UNVERIFIED else LinkRisk.CAUTION,
            findings.toList(), kind, mode, guidance)
    }
}
