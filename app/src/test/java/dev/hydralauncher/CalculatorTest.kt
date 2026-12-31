package dev.hydralauncher

import org.junit.Assert.assertEquals
import org.junit.Test

class CalculatorTest {
    private fun check(vararg sums: Pair<String, String?>) =
        sums.forEach { (sum, result) -> assertEquals(sum, result, calculate(sum)) }

    @Test
    fun worksOutSums() = check(
        "1+2" to "3", "120*3+50" to "410", "2+3*4" to "14", "(2+3)*4" to "20", "10-4-3" to "3", "100/8" to "12.5",
        "0.1+0.2" to "0.3", "1/3*3" to "1", "10/3" to "3.33333333333", "-5+2" to "-3", "2*-3" to "-6", "5-5" to "0",
        "1000000*1000000" to "1000000000000", "1/8=" to "0.125",
    )

    @Test
    fun takesPercentagesOfWhatCameBefore() = check(
        "2,980 - 20%" to "2384", "1000+10%" to "1100", "200*8%" to "16", "50%" to "0.5", "100+10%*2" to "100.2",
    )

    @Test
    fun readsJapaneseKeyboards() = check("１２０×３＋５０" to "410", "10ー4" to "6", "（1＋2）÷2" to "1.5")

    @Test
    fun leavesOtherTextAlone() = check(
        "" to null, "42" to null, "-42" to null, "LINE" to null, "1+" to null, "+" to null, "(1+2" to null, "1/0" to null,
        "03-1234-5678" to null, "090-1234-5678" to null, "c++" to null, "1..2+3" to null, "1+2)" to null,
        "1+".repeat(60) + "1" to null, "カレー" to null, "-" to null,
    )
}
