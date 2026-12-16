package com.kindlechecker.android

import android.content.Context
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

object KindleCheckerScriptLoader {
    const val DEFAULT_WISHLIST_URL = "https://www.amazon.co.jp/hz/wishlist/ls"
    const val SIGN_IN_URL = "https://www.amazon.co.jp/gp/sign-in.html"
    const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"

    private const val ASSET_SCRIPT_NAME = "kindle_checker.js"

    private val BLOCKED_SCHEMES = setOf("javascript", "file", "data", "vbscript", "content")
    private val URL_IN_TEXT_REGEX = Regex("""https://[^\s<>"'\]）】]+""", RegexOption.IGNORE_CASE)
    private val FALLBACK_URL_REGEX = Regex("""S\.browser_fallback_url=([^;]+)""")

    @Volatile
    private var cachedScript: String? = null

    fun loadScript(context: Context): String {
        cachedScript?.let { return it }
        val loaded = context.assets.open(ASSET_SCRIPT_NAME).bufferedReader(StandardCharsets.UTF_8).use {
            it.readText()
        }
        cachedScript = loaded
        return loaded
    }

    fun buildBootstrapAndRunScript(bundleScript: String, force: Boolean): String {
        val forceLiteral = if (force) "true" else "false"
        return buildString {
            appendLine("(function() {")
            appendLine("  if (typeof window.__kindleCheckerRun !== 'function') {")
            appendLine(bundleScript)
            appendLine("  }")
            appendLine("  if (typeof window.__kindleCheckerRun === 'function') {")
            appendLine("    window.__kindleCheckerRun({ force: $forceLiteral });")
            appendLine("  }")
            appendLine("})();")
        }
    }

    fun isWishlistUrl(url: String?): Boolean {
        val uri = parseHttpUri(url) ?: return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        if (!isAmazonJpHost(host)) return false
        val path = uri.path?.lowercase(Locale.ROOT) ?: return false
        return path.startsWith("/hz/wishlist") ||
            path.startsWith("/wishlist") ||
            path.startsWith("/gp/registry/wishlist")
    }

    fun isAllowedAmazonHost(host: String?): Boolean {
        val normalized = host?.lowercase(Locale.ROOT)?.trimEnd('.') ?: return false
        return isAmazonJpHost(normalized) ||
            normalized == "amzn.asia" ||
            normalized == "amzn.to"
    }

    fun isInAppAllowedUrl(url: String?): Boolean {
        val uri = parseHttpUri(url) ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return false
        if (scheme != "https") return false
        val host = uri.host?.lowercase(Locale.ROOT)?.trimEnd('.') ?: return false
        if (isAllowedAmazonHost(host)) return true

        // Allow Amazon auth / 2FA redirects on amazon.com
        val path = uri.path?.lowercase(Locale.ROOT) ?: ""
        if ((host == "amazon.com" || host.endsWith(".amazon.com")) && path.startsWith("/ap/")) {
            return true
        }
        return false
    }

    fun normalizeInputUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        val lower = trimmed.lowercase(Locale.ROOT)
        val schemeMatch = Regex("""^([a-z][a-z0-9+\-.]*):""").find(lower)
        if (schemeMatch != null) {
            val scheme = schemeMatch.groupValues[1]
            if (scheme in BLOCKED_SCHEMES) return null
            if (scheme != "http" && scheme != "https") return null
        }

        val withScheme = when {
            lower.startsWith("https://") -> trimmed
            lower.startsWith("http://") -> "https://" + trimmed.substring("http://".length)
            else -> "https://$trimmed"
        }

        val uri = parseHttpUri(withScheme) ?: return null
        val host = uri.host ?: return null
        if (host.isBlank()) return null
        return withScheme
    }

    fun extractAmazonUrlFromSharedText(sharedText: String?): String? {
        if (sharedText.isNullOrBlank()) return null
        for (match in URL_IN_TEXT_REGEX.findAll(sharedText)) {
            val candidate = match.value.trimEnd('.', ',', ')', ']', '}', '。', '、', '」', '』')
            if (isInAppAllowedUrl(candidate)) {
                return candidate
            }
        }
        return null
    }

    fun extractFallbackUrlFromIntentUri(intentUri: String): String? {
        if (!intentUri.startsWith("intent://", ignoreCase = true)) return null
        val match = FALLBACK_URL_REGEX.find(intentUri) ?: return null
        val encoded = match.groupValues[1]
        val decoded = try {
            URLDecoder.decode(encoded, StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            return null
        }
        return decoded.takeIf { isInAppAllowedUrl(it) }
    }

    private fun isAmazonJpHost(host: String): Boolean {
        return host == "amazon.co.jp" || host.endsWith(".amazon.co.jp")
    }

    private fun parseHttpUri(url: String?): URI? {
        if (url.isNullOrBlank()) return null
        return try {
            val uri = URI(url.trim())
            val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
            if (scheme != "http" && scheme != "https") return null
            uri
        } catch (_: Exception) {
            null
        }
    }
}
