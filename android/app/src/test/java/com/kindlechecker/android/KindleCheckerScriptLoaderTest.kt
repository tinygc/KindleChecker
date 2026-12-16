package com.kindlechecker.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KindleCheckerScriptLoaderTest {

    @Test
    fun isWishlistUrl_matchesDesktopAndMobileWishlistUrls() {
        assertTrue(KindleCheckerScriptLoader.isWishlistUrl("https://www.amazon.co.jp/hz/wishlist/ls/ABC123"))
        assertTrue(KindleCheckerScriptLoader.isWishlistUrl("https://amazon.co.jp/hz/wishlist/ls"))
        assertTrue(KindleCheckerScriptLoader.isWishlistUrl("https://www.amazon.co.jp/wishlist/ABC123?sort=date"))
        assertTrue(KindleCheckerScriptLoader.isWishlistUrl("https://www.amazon.co.jp/gp/registry/wishlist/ABC123"))
    }

    @Test
    fun isWishlistUrl_rejectsNonWishlistOrExternalUrls() {
        assertFalse(KindleCheckerScriptLoader.isWishlistUrl("https://www.amazon.co.jp/dp/B000000001"))
        assertFalse(KindleCheckerScriptLoader.isWishlistUrl("https://www.amazon.com/hz/wishlist/ls"))
        assertFalse(KindleCheckerScriptLoader.isWishlistUrl("https://example.com/hz/wishlist/ls"))
        assertFalse(KindleCheckerScriptLoader.isWishlistUrl(null))
        assertFalse(KindleCheckerScriptLoader.isWishlistUrl(""))
    }

    @Test
    fun isInAppAllowedUrl_allowsAmazonJpAndAuthPathsOnly() {
        assertTrue(KindleCheckerScriptLoader.isInAppAllowedUrl("https://www.amazon.co.jp/hz/wishlist/ls"))
        assertTrue(KindleCheckerScriptLoader.isInAppAllowedUrl("https://amzn.asia/d/example"))
        assertTrue(KindleCheckerScriptLoader.isInAppAllowedUrl("https://amzn.to/3abcXYZ"))
        assertTrue(KindleCheckerScriptLoader.isInAppAllowedUrl("https://www.amazon.com/ap/signin?openid.pape.max_auth_age=0"))

        assertFalse(KindleCheckerScriptLoader.isInAppAllowedUrl("https://www.amazon.com/dp/B000000001"))
        assertFalse(KindleCheckerScriptLoader.isInAppAllowedUrl("http://www.amazon.co.jp/hz/wishlist/ls"))
        assertFalse(KindleCheckerScriptLoader.isInAppAllowedUrl("https://example.com"))
        assertFalse(KindleCheckerScriptLoader.isInAppAllowedUrl("javascript:alert(1)"))
    }

    @Test
    fun normalizeInputUrl_normalizesAndRejectsUnsafeSchemes() {
        assertEquals(
            "https://www.amazon.co.jp/hz/wishlist/ls",
            KindleCheckerScriptLoader.normalizeInputUrl("  www.amazon.co.jp/hz/wishlist/ls ")
        )
        assertEquals(
            "https://www.amazon.co.jp/hz/wishlist/ls",
            KindleCheckerScriptLoader.normalizeInputUrl("http://www.amazon.co.jp/hz/wishlist/ls")
        )
        assertNull(KindleCheckerScriptLoader.normalizeInputUrl(""))
        assertNull(KindleCheckerScriptLoader.normalizeInputUrl("javascript:alert(1)"))
        assertNull(KindleCheckerScriptLoader.normalizeInputUrl("file:///etc/passwd"))
        assertNull(KindleCheckerScriptLoader.normalizeInputUrl("data:text/html,<script>"))
    }

    @Test
    fun extractAmazonUrlFromSharedText_extractsAmazonUrlsFromSharePayload() {
        assertEquals(
            "https://www.amazon.co.jp/hz/wishlist/ls/XYZ123",
            KindleCheckerScriptLoader.extractAmazonUrlFromSharedText("https://www.amazon.co.jp/hz/wishlist/ls/XYZ123")
        )
        assertEquals(
            "https://www.amazon.co.jp/hz/wishlist/ls/XYZ123?ref_=wl_share",
            KindleCheckerScriptLoader.extractAmazonUrlFromSharedText(
                "Amazonのほしい物リストをチェック！ https://www.amazon.co.jp/hz/wishlist/ls/XYZ123?ref_=wl_share。"
            )
        )
        assertEquals(
            "https://amzn.asia/d/9xYz123",
            KindleCheckerScriptLoader.extractAmazonUrlFromSharedText("共有リンク: https://amzn.asia/d/9xYz123")
        )
        assertNull(KindleCheckerScriptLoader.extractAmazonUrlFromSharedText("https://example.com/list"))
        assertNull(KindleCheckerScriptLoader.extractAmazonUrlFromSharedText(null))
    }

    @Test
    fun extractFallbackUrlFromIntentUri_decodesAllowedAmazonFallbackOnly() {
        val validIntent =
            "intent://www.amazon.co.jp/hz/wishlist/ls/ABC#Intent;scheme=https;package=com.amazon.mShop.android.shopping;S.browser_fallback_url=https%3A%2F%2Fwww.amazon.co.jp%2Fhz%2Fwishlist%2Fls%2FABC;end"
        assertEquals(
            "https://www.amazon.co.jp/hz/wishlist/ls/ABC",
            KindleCheckerScriptLoader.extractFallbackUrlFromIntentUri(validIntent)
        )

        val externalIntent =
            "intent://example.com#Intent;scheme=https;S.browser_fallback_url=https%3A%2F%2Fexample.com%2Fphish;end"
        assertNull(KindleCheckerScriptLoader.extractFallbackUrlFromIntentUri(externalIntent))
    }

    @Test
    fun buildBootstrapAndRunScript_passesForceFlag() {
        val forceScript = KindleCheckerScriptLoader.buildBootstrapAndRunScript("/*bundle*/", force = true)
        assertTrue(forceScript.contains("/*bundle*/"))
        assertTrue(forceScript.contains("window.__kindleCheckerRun({ force: true });"))

        val autoScript = KindleCheckerScriptLoader.buildBootstrapAndRunScript("/*bundle*/", force = false)
        assertTrue(autoScript.contains("window.__kindleCheckerRun({ force: false });"))
    }
}
