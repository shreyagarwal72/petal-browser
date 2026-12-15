package dev.vis.ark

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vis.ark.browser.Engine
import dev.vis.ark.browser.Search
import dev.vis.ark.browser.Summarizer
import dev.vis.ark.data.Prefs
import dev.vis.ark.data.Saved
import dev.vis.ark.data.Vault
import dev.vis.ark.ui.MenuLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Address bar, Secure DNS, summaries and password import/export: the logic that decides what a page or setting does. */
@RunWith(AndroidJUnit4::class)
class LogicTest {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before fun setUp() {
        Prefs.init(ctx)
        Vault.init(ctx)
    }

    @Test fun typedAddressesBecomeUrls() {
        assertEquals("https://example.com", Search.resolve("example.com"))
        assertEquals("https://example.com/a?b=c", Search.resolve("  example.com/a?b=c "))
        assertEquals("http://localhost:8080", Search.resolve("localhost:8080"))
        assertEquals("http://192.168.1.1", Search.resolve("192.168.1.1"))
        assertEquals("https://kagi.com/x", Search.resolve("https://kagi.com/x"))
        assertEquals("about:config", Search.resolve("about:config"))
        assertTrue(Search.isUrlLike("sub.domain.co.uk"))
        assertFalse(Search.isUrlLike("hello world"))
        assertFalse(Search.isUrlLike("word"))
    }

    @Test fun searchesGoToTheSearchEngineAndBack() {
        val url = Search.resolve("how fast is ark?")
        assertTrue(url, url.startsWith(Search.engine.template.substringBefore("%s")))
        assertEquals("how fast is ark?", Search.queryOf(url))
        assertNull(Search.queryOf("https://example.com/?q=nope"))
    }

    @Test fun secureDnsAddressesAreValidated() {
        assertTrue(Engine.validDoh("https://dns.quad9.net/dns-query"))
        assertTrue(Engine.validDoh("  https://1.1.1.1/dns-query "))
        assertFalse(Engine.validDoh("http://dns.quad9.net/dns-query"))
        assertFalse(Engine.validDoh("dns.quad9.net"))
        assertFalse(Engine.validDoh(""))
        assertFalse(Engine.validDoh("https://"))
    }

    @Test fun onDeviceSummaryPicksSentences() {
        val text = (1..12).joinToString(" ") { "Sentence number $it talks about the Ark browser engine and how quickly pages render on phones." } +
            "\nAn unrelated closing remark about weather."
        val s = Summarizer.summarize(text, listOf("Speed"), links = 3)
        assertTrue(s.bullets.isNotEmpty())
        assertTrue(s.bullets.size <= 6)
        assertTrue(s.words > 100)
        assertTrue(s.keywords.isNotEmpty())
        assertTrue(Summarizer.summarize("").bullets.isEmpty())
    }

    @Test fun passwordCsvRoundTrip() {
        val site = "ark-test-${System.nanoTime()}.invalid"
        try {
            val csv = "url,username,password\r\nhttps://$site/login,alice,\"p,w\"\"1\"\r\n$site,,skipped-no-user-ok\r\nhttps://$site,bob,\r\n"
            assertEquals(2, Vault.importCsv(csv))
            val mine = Vault.logins.filter { it.host == site }
            assertEquals(setOf("alice", ""), mine.map { it.username }.toSet())
            assertEquals("p,w\"1", mine.first { it.username == "alice" }.password)
            assertEquals("https://$site", mine.first { it.username == "alice" }.origin)
            val out = Vault.exportCsv()
            assertTrue(out.contains("\"https://$site\",\"alice\",\"p,w\"\"1\""))
            // Importing the export again updates in place instead of duplicating.
            Vault.importCsv(out)
            assertEquals(2, Vault.logins.count { it.host == site })
        } finally {
            Vault.logins.filter { it.host == site }.map { it.guid }.forEach { Vault.deleteLogin(it) }
        }
    }

    @Test fun bookmarkFilesAreReadAndWritten() {
        val html = """<!DOCTYPE NETSCAPE-Bookmark-file-1><H1>Bookmarks</H1>
            <DL><p>
              <DT><H3 ADD_DATE="1">Work &amp; play</H3>
              <DL><p>
                <DT><A HREF="https://a.example/?x=1&amp;y=2" ADD_DATE="1">A &lt;one&gt;</A>
                <DT><H3>Deep</H3>
                <DL><p><DT><A ICON="data:x" HREF="http://b.example/">B&#39;s</A></DL><p>
              </DL><p>
              <DT><A HREF="https://c.example/">Loose</A>
              <DT><A HREF="javascript:alert(1)">Script</A>
            </DL>"""
        val got = Saved.parse(html)
        assertEquals(listOf("https://a.example/?x=1&y=2", "http://b.example/", "https://c.example/"), got.map { it.url })
        assertEquals(listOf("Work & play", "Work & play / Deep", ""), got.map { it.folder })
        assertEquals(listOf("A <one>", "B's", "Loose"), got.map { it.title })
        // What Ark writes, Ark (and every other browser) reads back.
        assertEquals(got.map { Triple(it.url, it.title, it.folder) }.toSet(), Saved.parse(Saved.html(got)).map { Triple(it.url, it.title, it.folder) }.toSet())
    }

    @Test fun menuTilesFillTheirRows() {
        assertEquals(listOf(4, 4, 4, 4), MenuLayout.even((1..16).toList()).map { it.size })
        assertEquals(listOf(4, 3, 3, 3), MenuLayout.even((1..13).toList()).map { it.size })
        assertEquals((1..13).toList(), MenuLayout.even((1..13).toList()).flatten())
        assertTrue(MenuLayout.even(emptyList<Int>()).isEmpty())
    }

    @Test fun menuLayoutIsKeptAndReset() {
        val rows = Prefs.menuRows
        try {
            MenuLayout.rows = emptyList()
            assertTrue(MenuLayout.rows.isEmpty())
            MenuLayout.rows = listOf("find", "translate")
            assertEquals(listOf("find", "translate"), MenuLayout.rows)
            MenuLayout.rows = MenuLayout.ROWS
            assertEquals("", Prefs.menuRows)
        } finally { Prefs.menuRows = rows }
    }
}
