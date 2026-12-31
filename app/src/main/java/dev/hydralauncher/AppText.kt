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

class SearchTerms(label: String, packageName: String) {
    private val text = foldText(label)
    private val words = text.split(Regex("[^\\p{L}\\p{N}]+")).filter(String::isNotEmpty)
    private val sounds = phonetic(label)
    private val soundWords = words.map(::phonetic)
    private val packageParts = packageName.lowercase(Locale.ROOT).split('.').filterNot(GENERIC_PACKAGE_PARTS::contains)

    /** Lower is better; null means no match. */
    fun rank(query: SearchQuery): Int? {
        val typed = query.folded
        val sound = query.phonetic
        return when {
            typed.isNotEmpty() && text.startsWith(typed) -> 0
            typed.isNotEmpty() && words.any { it.startsWith(typed) } -> 1
            typed.isNotEmpty() && typed in text -> 2
            sound.isEmpty() -> null
            sounds.startsWith(sound) || soundWords.any { it.startsWith(sound) } -> 3
            sound.length >= 3 && sound in sounds -> 4
            typed.length >= 3 && packageParts.any { typed in it } -> 5
            else -> null
        }
    }
}
