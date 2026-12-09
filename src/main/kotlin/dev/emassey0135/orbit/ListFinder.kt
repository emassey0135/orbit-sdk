package dev.emassey0135.orbit

import android.os.Handler
import android.os.Looper

/**
 * Finding a row of a list from the Player's phone keypad, as Satellite's launcher does (its
 * `ListFinder`, Apache-2.0, the same author's): a digit opens that row, 2 the second, 1 and 2 quickly
 * the twelfth, and 0 alone the tenth; holding star turns finding by letter on or off, letters then
 * typed with T9 ([T9Input]) and handed to the app to find, a held digit being the digit itself. On
 * the Speak a cell is a letter already: the app finds it the same way ([next] where it has no
 * rule of its own).
 */
public class ListFinder(
    private val host: Host,
    later: T9Input.Later,
    private val main: Handler = Handler(Looper.getMainLooper()),
    /**
     * Whether finding by letter is on, shared by the finders that keep it together, so it lasts from one list or
     * menu to the next until star is held again (an [dev.emassey0135.orbit.ui.OrbitUi]'s screens share one). Each
     * finder has its own by default.
     */
    private val mode: Mode = Mode(),
) {
    /** Whether finding by letter is on, for the finders given it. */
    public class Mode {
        /** Whether the Player's digits type letters (T9) rather than open rows. */
        public var letters: Boolean = false
    }

    /** The list being found in, and what is said. */
    public interface Host {
        /** How many rows the list has now. */
        public val count: Int

        /** How long T9 waits before a letter is taken: `OrbitReader.characterCommitTimeout`. */
        public val commitMs: Long

        /** A letter (or a held digit) was typed: move to the next row starting with it. */
        public fun find(letter: String)

        /** A number was typed: open the row at [index], from 0. */
        public fun open(index: Int)

        /** What was typed names no row: the error tone. */
        public fun refuse()

        /** Says [text]: a T9 candidate. */
        public fun speak(text: String)

        /** Star changed T9's mode: say it ([OrbitWords.mode]). */
        public fun modeChanged(mode: T9Input.Mode)

        /** Holding star turned finding by letter [on] or off: say so. */
        public fun lettersChanged(on: Boolean)
    }

    private var number = 0
    private val openNumber = Runnable { openNumber() }

    /** Whether the Player's digits type letters (T9) rather than open rows. */
    public var letters: Boolean
        get() = mode.letters
        private set(value) {
            mode.letters = value
        }

    private val t9 = T9Input(object : T9Input.Host {
        override fun caret(): Int = 0
        override fun timeoutMs(): Long = host.commitMs
        override fun candidate(character: Char) = host.speak(character.toString())
        override fun commit(character: Char, position: Int, feedback: Boolean) = host.find(character.toString())
        override fun modeChanged(mode: T9Input.Mode) = host.modeChanged(mode)
    }, later)

    /** Forgets what was typed, as any key that is not finding's does. */
    public fun reset() {
        number = 0
        main.removeCallbacks(openNumber)
        t9.cancel()
    }

    /** A Player key: true if it was finding's, the rest going on to the list's keys. */
    public fun phoneKey(key: Key): Boolean {
        when (key) {
            Key.StarHeld -> {
                reset()
                letters = !letters
                host.lettersChanged(letters)
            }
            // Star, pound and a held digit are finding's whether or not letters are on.
            is Key.DigitHeld -> if (letters) {
                t9.commitNow()
                host.find(key.digit.toString())
            }
            Key.Star -> if (letters) t9.nextMode()
            Key.Pound -> if (letters) t9.nextLayout()
            is Key.Digit -> if (letters) t9.tap(key.digit) else digit(key.digit)
            else -> return false
        }
        return true
    }

    private fun digit(digit: Int) {
        main.removeCallbacks(openNumber)
        val size = host.count
        number = if (number == 0 && digit == 0) 10 else number * 10 + digit
        if (number < 1 || number > size) {
            number = 0
            host.refuse()
        } else if (digit == 0 && number == 10 || number * 10 > size) {
            openNumber()
        } else {
            main.postDelayed(openNumber, TYPING_MS)
        }
    }

    private fun openNumber() {
        val at = number
        number = 0
        main.removeCallbacks(openNumber)
        if (at in 1..host.count) host.open(at - 1)
    }

    /** Where typing a letter took a list: the row [at], and the letters typed so far, [typed]. */
    public data class Found(val at: Int, val typed: String)

    /** Its timing, and finding a row by the letters it starts with. */
    public companion object {
        /**
         * How long a number waits for its next digit, and how soon a letter must follow the one
         * before it to add to it (T9's commit timeout more, on the Player, since T9 takes a letter
         * only once that has passed).
         */
        public const val TYPING_MS: Long = 1000L

        /** Where the next of [lines] starting with [letter] is, after [from], wrapping round; null for none. */
        public fun next(lines: List<String>, from: Int, letter: String): Int? {
            if (lines.isEmpty() || letter.isEmpty()) return null
            return (1..lines.size).map { Math.floorMod(from + it, lines.size) }
                .firstOrNull { lines[it].trimStart().startsWith(letter, ignoreCase = true) }
        }

        /**
         * Where typing [letter] takes a list from [from], [typed] being the letters typed just
         * before it ("" for none): the row in hand if it starts with them all, else the next row
         * that does, else the next row starting with [letter] alone ([next]); null where none starts
         * with [letter]. So a single letter moves as first-letter finding does, the first letters of
         * a row's text typed quickly find it, and the same letter again goes on to the next row
         * starting with it.
         */
        public fun find(lines: List<String>, from: Int, typed: String, letter: String): Found? {
            if (typed.isNotEmpty()) {
                val longer = typed + letter
                if (lines.getOrNull(from)?.trimStart()?.startsWith(longer, ignoreCase = true) == true) return Found(from, longer)
                next(lines, from, longer)?.let { return Found(it, longer) }
            }
            return next(lines, from, letter)?.let { Found(it, letter) }
        }
    }
}
