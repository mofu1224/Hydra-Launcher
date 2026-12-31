package dev.hydralauncher

import java.text.Normalizer
import java.util.Locale

private val KANA_ROWS = listOf(
    "あ" to 'ぁ'..'お',
    "か" to 'か'..'ご',
    "さ" to 'さ'..'ぞ',
    "た" to 'た'..'ど',
    "な" to 'な'..'の',
    "は" to 'は'..'ぽ',
    "ま" to 'ま'..'も',
    "や" to 'ゃ'..'よ',
    "ら" to 'ら'..'ろ',
    "わ" to 'ゎ'..'ん',
)

const val SYMBOL_SECTION = "#"
const val KANJI_SECTION = "漢"

/** Width, case and hiragana/katakana differences are ignored when searching and indexing. */
fun foldText(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT)
        .map { if (it in 'ァ'..'ヶ') it - 0x60 else it }
        .joinToString("")
        .trim()

private val UNFINISHED_ROMAJI = Regex("(?<=[ぁ-ゖー])[a-z]+$")

/** Folds a query, ignoring the consonant a Japanese keyboard shows before its vowel is typed. */
fun foldQuery(query: String): String = foldText(query).replace(UNFINISHED_ROMAJI, "")

private val ROMAJI: Map<Char, String> = buildMap {
    fun row(kana: String, consonant: String) = kana.forEachIndexed { i, char -> put(char, consonant + "aiueo"[i]) }
    row("あいうえお", ""); row("かきくけこ", "k"); row("がぎぐげご", "g"); row("さしすせそ", "s"); row("ざじずぜぞ", "z")
    row("たちつてと", "t"); row("だぢづでど", "d"); row("なにぬねの", "n"); row("はひふへほ", "h"); row("ばびぶべぼ", "b")
    row("ぱぴぷぺぽ", "p"); row("まみむめも", "m"); row("らりるれろ", "r")
    // Alone, a small kana is what a Japanese keyboard makes of "la", "li" and so on.
    row("ぁぃぅぇぉ", "l")
    put('や', "ya"); put('ゆ', "yu"); put('よ', "yo"); put('わ', "wa"); put('を', "wo"); put('ん', "n"); put('ゔ', "vu")
}
private val GLIDES = mapOf('ゃ' to "ya", 'ゅ' to "yu", 'ょ' to "yo")
private const val SMALL_VOWELS = "ぁぃぅぇぉ"

private val SPELLINGS = listOf(
    Regex("shi|ci") to "si", Regex("sh(?=[aueo])") to "sy", Regex("ce") to "se",
    Regex("chi") to "ti", Regex("ch(?=[aueo])") to "ty", Regex("tsu") to "tu",
    Regex("ji") to "zi", Regex("j(?=[aueo])") to "zy", Regex("fu") to "hu",
    Regex("c(?=[auo])") to "k", Regex("nn") to "n",
)

/**
 * One spelling for text typed in Latin letters, in kana, or in Latin letters while a Japanese keyboard
 * was on: "camera", "kamera" and "かめら" agree, as do "line" and "ぃね". Only for comparing.
 */
fun phonetic(text: String): String {
    val folded = foldText(text)
    val spelled = StringBuilder()
    var doubled = false
    folded.forEachIndexed { i, char ->
        val previous = folded.getOrNull(i - 1)
        val vowel = SMALL_VOWELS.indexOf(char)
        val sound = when {
            char == 'ー' || char == '-' -> ""
            char == 'っ' -> { doubled = true; "" }
            char in GLIDES -> {
                if (previous != null && ROMAJI[previous]?.endsWith("i") == true) spelled.setLength(spelled.length - 1)
                GLIDES.getValue(char)
            }
            vowel >= 0 && previous != null && previous in "ふゔうてでとどしじち" -> {
                spelled.setLength(spelled.length - (ROMAJI.getValue(previous).length))
                when (previous) {
                    'ふ' -> "f"
                    'ゔ' -> "v"
                    'う' -> "w"
                    'し' -> "sy"
                    'じ' -> "zy"
                    'ち' -> "ty"
                    else -> ROMAJI.getValue(previous).dropLast(1)
                } + "aiueo"[vowel]
            }
            else -> ROMAJI[char] ?: char.toString()
        }
        if (doubled && sound.isNotEmpty()) {
            spelled.append(sound.first())
            doubled = false
        }
        spelled.append(sound)
    }
    return SPELLINGS.fold(spelled.toString()) { result, (from, to) -> result.replace(from, to) }
}

/** What was typed, prepared once for comparing with every app. */
class SearchQuery(text: String) {
    val folded = foldQuery(text)
    val phonetic = phonetic(text)
    val isEmpty get() = folded.isEmpty() && phonetic.isEmpty()
}

fun sectionOf(label: String): String {
    val first = Normalizer.normalize(foldText(label), Normalizer.Form.NFD)
        .firstOrNull(Char::isLetterOrDigit) ?: return SYMBOL_SECTION
    if (first.isDigit()) return SYMBOL_SECTION
    KANA_ROWS.firstOrNull { (_, range) -> first in range }?.let { return it.first }
    if (Character.isIdeographic(first.code)) return KANJI_SECTION
    return first.uppercase(Locale.ROOT)
}

/** Sections run: symbols, Latin, other scripts, kana, kanji. */
fun sectionRank(section: String): Int {
    val kana = KANA_ROWS.indexOfFirst { it.first == section }
    return when {
        section == SYMBOL_SECTION -> 0
        section == KANJI_SECTION -> 4
        kana >= 0 -> 3
        section.first() in 'A'..'Z' -> 1
        else -> 2
    }
}

val sectionOrder: Comparator<String> = compareBy(::sectionRank).thenBy { it }

private val GENERIC_PACKAGE_PARTS = setOf("com", "org", "net", "jp", "co", "android", "google", "app", "apps")

/** Android can't say how a kanji name is read, so the words app names are commonly made of are listed here. */
private val READINGS = mapOf(
    "設定" to "せってい", "電話" to "でんわ", "連絡先" to "れんらくさき", "時計" to "とけい", "電卓" to "でんたく",
    "計算機" to "けいさんき", "天気" to "てんき", "写真" to "しゃしん", "画像" to "がぞう", "動画" to "どうが",
    "地図" to "ちず", "音楽" to "おんがく", "銀行" to "ぎんこう", "証券" to "しょうけん", "翻訳" to "ほんやく",
    "録音" to "ろくおん", "録画" to "ろくが", "予定表" to "よていひょう", "予定" to "よてい", "辞書" to "じしょ",
    "健康" to "けんこう", "歩数計" to "ほすうけい", "乗換案内" to "のりかえあんない", "乗換" to "のりかえ",
    "時刻表" to "じこくひょう", "新聞" to "しんぶん", "書籍" to "しょせき", "読書" to "どくしょ", "郵便" to "ゆうびん",
    "懐中電灯" to "かいちゅうでんとう", "検索" to "けんさく", "端末" to "たんまつ", "管理" to "かんり", "家計簿" to "かけいぼ",
    "日記" to "にっき", "手帳" to "てちょう", "学習" to "がくしゅう", "英語" to "えいご", "買い物" to "かいもの",
    "支払い" to "しはらい", "楽天" to "らくてん", "三井住友" to "みついすみとも", "三菱" to "みつびし", "日本" to "にほん",
    "東京" to "とうきょう", "図書館" to "としょかん", "防災" to "ぼうさい", "緊急" to "きんきゅう", "情報" to "じょうほう",
    "速報" to "そくほう", "通話" to "つうわ", "名刺" to "めいし", "交通" to "こうつう", "駐車場" to "ちゅうしゃじょう",
    "料理" to "りょうり", "宅配" to "たくはい", "診察券" to "しんさつけん", "薬" to "くすり",
).toList().sortedByDescending { it.first.length }

/** [label] with the kanji words that are known written in kana, or null if there are none. */
fun readingOf(label: String): String? =
    READINGS.fold(label) { text, (word, kana) -> text.replace(word, kana) }.takeIf { it != label }

/** [originalName] keeps an app the user renamed findable under the name it came with. */
class SearchTerms(label: String, packageName: String, originalName: String? = null) {
    private class Name(name: String) {
        private val text = foldText(name)
        private val words = text.split(Regex("[^\\p{L}\\p{N}]+")).filter(String::isNotEmpty)
        private val sounds = phonetic(name)
        private val soundWords = words.map(::phonetic)

        fun rank(typed: String, sound: String): Int? = when {
            typed.isNotEmpty() && text.startsWith(typed) -> 0
            typed.isNotEmpty() && words.any { it.startsWith(typed) } -> 1
            typed.isNotEmpty() && typed in text -> 2
            sound.isEmpty() -> null
            sounds.startsWith(sound) || soundWords.any { it.startsWith(sound) } -> 3
            sound.length >= 3 && sound in sounds -> 4
            else -> null
        }
    }

    private val names = listOfNotNull(label, originalName).flatMap { listOfNotNull(it, readingOf(it)) }.map(::Name)
    private val packageParts = packageName.lowercase(Locale.ROOT).split('.').filterNot(GENERIC_PACKAGE_PARTS::contains)

    /** Lower is better; null means no match. */
    fun rank(query: SearchQuery): Int? {
        val typed = query.folded
        return names.mapNotNull { it.rank(typed, query.phonetic) }.minOrNull()
            ?: if (typed.length >= 3 && packageParts.any { typed in it }) 5 else null
    }
}
