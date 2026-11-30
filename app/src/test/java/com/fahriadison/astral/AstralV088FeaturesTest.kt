package com.fahriadison.astral

import com.fahriadison.astral.feature.settings.CHANGELOG_FALLBACK_TEXT
import com.fahriadison.astral.feature.settings.renderMarkdownLite
import com.fahriadison.astral.feature.settings.sanitizeChangelogMarkdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AstralV088FeaturesTest {

    @Test
    fun sanitizeChangelogMarkdown_returnsFallbackWhenEmptyOrOnlyBadgesAndImages() {
        assertEquals(CHANGELOG_FALLBACK_TEXT, sanitizeChangelogMarkdown(""))
        assertEquals(CHANGELOG_FALLBACK_TEXT, sanitizeChangelogMarkdown("   \n\t  "))
        assertEquals(
            CHANGELOG_FALLBACK_TEXT,
            sanitizeChangelogMarkdown(
                """
                [![Build](https://img.shields.io/badge/ci-pass-green)](https://github.com/FahriAdison/Astral)
                ![preview](https://example.com/screen.png)
                <img src="https://example.com/banner.png" width="120"/>
                ---
                """.trimIndent(),
            ),
        )
        assertEquals(CHANGELOG_FALLBACK_TEXT, renderMarkdownLite("").text)
    }

    @Test
    fun sanitizeAndRenderMarkdownLite_cleansCheckboxesLinksImagesWhileKeepingStructure() {
        val raw = """
            ## Pembaruan v0.8.8
            [![Release](https://img.shields.io/badge/v0.8.8-blue)](https://github.com/FahriAdison/Astral/releases)
            - [x] Changelog scrollable penuh
            * [ ] Kartu profil [GitHub](https://github.com/FahriAdison)
            ![banner](https://example.com/banner.png)
            Catatan singkat **rilis** `v0.8.8`
        """.trimIndent()

        val cleaned = sanitizeChangelogMarkdown(raw)
        assertFalse(cleaned.contains("[x]"))
        assertFalse(cleaned.contains("[ ]"))
        assertFalse(cleaned.contains("https://"))
        assertFalse(cleaned.contains("!["))
        assertTrue(cleaned.contains("## Pembaruan v0.8.8"))
        assertTrue(cleaned.contains("- Changelog scrollable penuh"))
        assertTrue(cleaned.contains("* Kartu profil GitHub"))

        val renderedText = renderMarkdownLite(raw).text
        assertTrue(renderedText.contains("Pembaruan v0.8.8"))
        assertTrue(renderedText.contains("• Changelog scrollable penuh"))
        assertTrue(renderedText.contains("• Kartu profil GitHub"))
        assertTrue(renderedText.contains("Catatan singkat rilis v0.8.8"))
        assertFalse(renderedText.contains("##"))
        assertFalse(renderedText.contains("**"))
        assertFalse(renderedText.contains("`"))
    }
}
