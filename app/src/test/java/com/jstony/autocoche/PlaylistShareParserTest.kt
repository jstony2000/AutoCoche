package com.jstony.autocoche

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistShareParserTest {

    @Test
    fun `extractFromSharedText parses Amazon Music shared text with Spanish filler`() {
        val shared = "Escucha mi lista Rock Coche en Amazon Music https://music.amazon.es/user-playlists/abc123?ref=dm_sh_xyz."
        val parsed = PlaylistShareParser.extractFromSharedText(shared)
        assertNotNull(parsed)
        assertEquals("https://music.amazon.es/user-playlists/abc123?ref=dm_sh_xyz", parsed?.url)
        assertEquals("Rock Coche", parsed?.suggestedName)
        assertEquals(PlaylistShareParser.MusicProvider.AMAZON_MUSIC, parsed?.provider)

        val genericShared = "Escucha esta lista en Amazon Music https://music.amazon.es/user-playlists/abc123"
        val genericParsed = PlaylistShareParser.extractFromSharedText(genericShared)
        assertNotNull(genericParsed)
        assertEquals("", genericParsed?.suggestedName)
        assertEquals(PlaylistShareParser.MusicProvider.AMAZON_MUSIC, genericParsed?.provider)
    }

    @Test
    fun `extractFromSharedText parses Metrolist and YouTube Music URLs`() {
        val shared = "https://music.youtube.com/playlist?list=PL1234567890"
        val parsed = PlaylistShareParser.extractFromSharedText(shared, subject = "Viaje 2026")
        assertNotNull(parsed)
        assertEquals("https://music.youtube.com/playlist?list=PL1234567890", parsed?.url)
        assertEquals("Viaje 2026", parsed?.suggestedName)
        assertEquals(PlaylistShareParser.MusicProvider.METROLIST_OR_YT_MUSIC, parsed?.provider)
    }

    @Test
    fun `extractFromSharedText parses Spotify deep links and English filler`() {
        val shared = "Check out my playlist \"Gym Mix\" on Spotify: https://open.spotify.com/playlist/37i9dQZF1DX76Wlfdnj7AP"
        val parsed = PlaylistShareParser.extractFromSharedText(shared)
        assertNotNull(parsed)
        assertEquals("https://open.spotify.com/playlist/37i9dQZF1DX76Wlfdnj7AP", parsed?.url)
        assertEquals("Gym Mix", parsed?.suggestedName)
        assertEquals(PlaylistShareParser.MusicProvider.SPOTIFY, parsed?.provider)

        val deepLinkParsed = PlaylistShareParser.extractFromSharedText("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M")
        assertNotNull(deepLinkParsed)
        assertEquals(PlaylistShareParser.MusicProvider.SPOTIFY, deepLinkParsed?.provider)
    }

    @Test
    fun `extractFromSharedText returns null when no valid link is present`() {
        assertNull(PlaylistShareParser.extractFromSharedText("Texto cualquiera sin enlace"))
        assertNull(PlaylistShareParser.extractFromSharedText("   ", null))
    }

    @Test
    fun `resolveBestSavedAppPkg prioritizes Metrolist fork for YouTube Music links and Amazon for Amazon links`() {
        val savedApps = listOf(
            "com.amazon.mp3" to "Amazon Music",
            "com.google.android.apps.youtube.music" to "YouTube Music",
            "com.metrolist.fork.mcklaus" to "Metrolist v14.1.0 @McKlaus"
        )

        val ytResolved = PlaylistShareParser.resolveBestSavedAppPkg(
            provider = PlaylistShareParser.MusicProvider.METROLIST_OR_YT_MUSIC,
            savedApps = savedApps,
            fallbackPkg = "com.amazon.mp3"
        )
        assertEquals("com.metrolist.fork.mcklaus", ytResolved)

        val amznResolved = PlaylistShareParser.resolveBestSavedAppPkg(
            provider = PlaylistShareParser.MusicProvider.AMAZON_MUSIC,
            savedApps = savedApps,
            fallbackPkg = "com.metrolist.fork.mcklaus"
        )
        assertEquals("com.amazon.mp3", amznResolved)
    }

    @Test
    fun `extractHtmlTitle handles og title, title tag, entities, and strips service suffixes`() {
        val ogHtml = """
            <html><head>
            <meta content="Rock &amp; Blues &#39;90s - YouTube Music" property="og:title">
            <title>YouTube Music</title>
            </head></html>
        """.trimIndent()
        assertEquals("Rock & Blues '90s", PlaylistShareParser.extractHtmlTitle(ogHtml))

        val titleOnlyHtml = "<html><head><title>Carretera Manta | Amazon Music</title></head></html>"
        assertEquals("Carretera Manta", PlaylistShareParser.extractHtmlTitle(titleOnlyHtml))

        val genericHtml = "<html><head><title>Amazon Music</title></head></html>"
        assertNull(PlaylistShareParser.extractHtmlTitle(genericHtml))
    }

    @Test
    fun `search target helpers build, detect, and extract query`() {
        val target = PlaylistShareParser.buildSearchTarget("Descargado")
        assertEquals("search:Descargado", target)
        assertTrue(PlaylistShareParser.isSearchTarget(target))
        assertTrue(PlaylistShareParser.isSearchTarget("SEARCH:Canciones que me gustan"))
        assertEquals("Descargado", PlaylistShareParser.searchQueryFromTarget(target))
        assertEquals("Canciones que me gustan", PlaylistShareParser.searchQueryFromTarget("SEARCH: Canciones que me gustan "))
        assertFalse(PlaylistShareParser.isSearchTarget("search:   "))
        assertFalse(PlaylistShareParser.isSearchTarget("https://music.youtube.com/playlist?list=123"))
    }
}
