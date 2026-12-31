package dev.hydralauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppTextTest {
    @Test
    fun foldsWidthCaseAndKana() {
        assertEquals("かめら", foldText("カメラ"))
        assertEquals("かめら", foldText(" ｶﾒﾗ "))
        assertEquals("youtube", foldText("ＹｏｕＴｕｂｅ"))
    }

    @Test
    fun ignoresUnfinishedRomaji() {
        assertEquals("か", foldQuery("かｍ"))
        assertEquals("こーひ", foldQuery("コーヒｓｈ"))
        assertEquals("k", foldQuery("ｋ"))
        assertEquals("かめらplus", foldText("カメラPlus"))
    }

    @Test
    fun assignsSections() {
        assertEquals("C", sectionOf("Chrome"))
        assertEquals("E", sectionOf("Évernote"))
        assertEquals("か", sectionOf("ガレージ"))
        assertEquals("あ", sectionOf("ヴォイス"))
        assertEquals("わ", sectionOf("ワオン"))
        assertEquals(KANJI_SECTION, sectionOf("設定"))
        assertEquals(SYMBOL_SECTION, sectionOf("7-Eleven"))
        assertEquals(SYMBOL_SECTION, sectionOf("!!!"))
        assertEquals("X", sectionOf("“X”"))
    }

    @Test
    fun ordersSections() {
        val sections = listOf("漢", "か", "あ", "Б", "Z", "A", "#")
        assertEquals(listOf("#", "A", "Z", "Б", "あ", "か", "漢"), sections.sortedWith(sectionOrder))
    }

    @Test
    fun ranksPrefixAboveWordAboveSubstringAbovePackage() {
        fun rank(label: String, query: String) = SearchTerms(label, "com.google.android.calendar").rank(SearchQuery(query))
        assertEquals(0, rank("Maps", "ma"))
        assertEquals(1, rank("Google Maps", "ma"))
        assertEquals(2, rank("Gmail", "ma"))
        assertEquals(5, rank("予定表", "calen"))
        assertNull(rank("予定表", "google"))
        assertEquals(0, rank("カメラ", "かめ"))
        assertTrue(rank("Maps", "xyz") == null)
    }

    private fun finds(label: String, query: String) =
        assertTrue("$query -> $label", SearchTerms(label, "x.y").rank(SearchQuery(query)) != null)

    @Test
    fun findsLatinNamesTypedOnAJapaneseKeyboard() {
        finds("LINE", "ぃね")
        finds("YouTube", "ようつべ")
        finds("Gmail", "gまいl")
        finds("Chrome", "chろめ")
        finds("Slack", "sぁck")
        finds("Discord", "ぢsこrd")
        finds("Calendar", "かぇんだr")
        finds("Facebook", "ふぁせぼおk")
        finds("Netflix", "ねtfぃx")
        finds("Messages", "めっさげs")
        finds("Files", "ふぃぇs")
        finds("ChatGPT", "ちゃt")
        finds("Google Maps", "まps")
    }

    @Test
    fun findsKanjiNamesByReading() {
        finds("設定", "せって")
        finds("設定", "settei")
        finds("三井住友銀行", "ginko")
        finds("Google 翻訳", "honyaku")
        finds("乗換案内", "のりかえ")
        assertNull(SearchTerms("設定", "x.y").rank(SearchQuery("denwa")))
    }

    @Test
    fun usageFollowsHabits() {
        var usage = emptyMap<String, Float>()
        repeat(5) { usage = fadeUsage(usage, "old") }
        repeat(20) { usage = fadeUsage(usage, "new") }
        assertTrue(usage.getValue("new") > usage.getValue("old"))
        repeat(200) { usage = fadeUsage(usage, "new") }
        assertEquals(setOf("new"), usage.keys)
    }

    @Test
    fun findsKanaNamesTypedInLatinLetters() {
        finds("カメラ", "kame")
        finds("カレンダー", "karenda-")
        finds("フォト", "foto")
        finds("メッセージ", "messe-ji")
        finds("ショッピング", "shopping")
        finds("ショッピング", "syoppingu")
        finds("ジャーナル", "ja-naru")
        finds("ツイッター", "tsuitta")
        assertNull(SearchTerms("カメラ", "x.y").rank(SearchQuery("maps")))
    }
}
