package edu.sentencebuilder.parser;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertIterableEquals;

class TokenizerTest {

    private final Tokenizer tokenizer = new Tokenizer();

    @Test
    void autocompleteLearnsWordsButNotNumbersOrStrayLetters() {
        for (String word : List.of("a", "i", "an", "don't", "3rd", "café")) {
            assertTrue(Tokenizer.isLearnable(word), word);
        }
        for (String word : List.of("", "x", "b", "42", "1.8", "'", "-")) {
            assertFalse(Tokenizer.isLearnable(word), word);
        }
    }

    @Test
    void lowercasesAllWords() {
        assertEquals(List.of(List.of("the", "quick", "fox")), tokenizer.tokenize("The QUICK Fox."));
    }

    @Test
    void splitsSentencesOnPeriodExclamationAndQuestionMark() {
        List<List<String>> result = tokenizer.tokenize("One two. Three four! Five six? Seven");
        assertEquals(List.of(
                List.of("one", "two"),
                List.of("three", "four"),
                List.of("five", "six"),
                List.of("seven")), result);
    }

    @Test
    void repeatedEndMarksDoNotCreateEmptySentences() {
        assertEquals(List.of(List.of("what"), List.of("really")), tokenizer.tokenize("What?! Really..."));
    }

    @Test
    void keepsApostrophesInsideWords() {
        assertEquals(List.of(List.of("don't", "worry", "it's", "fine")), tokenizer.tokenize("Don't worry, it's fine."));
    }

    @Test
    void normalizesCurlyApostrophes() {
        assertEquals(List.of(List.of("don't")), tokenizer.tokenize("Don’t."));
    }

    @Test
    void stripsOtherPunctuation() {
        List<List<String>> result = tokenizer.tokenize("Well, \"hello\"; (there): 'friend'.");
        assertEquals(List.of(List.of("well", "hello", "there", "friend")), result);
    }

    @Test
    void emptyInputReturnsNoSentences() {
        assertTrue(tokenizer.tokenize("").isEmpty());
        assertTrue(tokenizer.tokenize(null).isEmpty());
    }

    @Test
    void whitespaceAndPunctuationOnlyInputReturnsNoSentences() {
        assertTrue(tokenizer.tokenize("   \n\t  ").isEmpty());
        assertTrue(tokenizer.tokenize(" ... !? , ").isEmpty());
    }

    @Test
    void testTrailAndLeadingPunctuation() {
        // Ensures punctuation attached to a word is stripped cleanly
        String input = "\"Wait,\" she said. (Really?)";
        List<List<String>> expected = List.of(
                List.of("wait", "she", "said"),
                List.of("really")
        );
        assertIterableEquals(expected, tokenizer.tokenize(input));
    }

    @Test
    void testContractionsAreKeptIntact() {
        // Ensures the apostrophe doesn't split the word into "don" and "t"
        String input = "Don't say it's impossible.";
        List<List<String>> expected = List.of(
                List.of("don't", "say", "it's", "impossible")
        );
        assertIterableEquals(expected, tokenizer.tokenize(input));
    }

    @Test
    void testHyphenatedWords() {
        // Ensures compound words remain as single tokens
        String input = "The state-of-the-art sub-system.";
        List<List<String>> expected = List.of(
                List.of("the", "state-of-the-art", "sub-system")
        );
        assertIterableEquals(expected, tokenizer.tokenize(input));
    }

    @Test
    void testMultipleWhitespacesAndNewLines() {
        // Ensures tabs, newlines, and multiple spaces don't create empty string tokens
        String input = "One \t two \n\n three.";
        List<List<String>> expected = List.of(
                List.of("one", "two", "three")
        );
        assertIterableEquals(expected, tokenizer.tokenize(input));
    }

    @Test
    void testAlphanumericBoundaries() {
        // Ensures version numbers or numeric values tokenize correctly
        String input = "Version 1.8 has 52 tests.";
        List<List<String>> expected = List.of(
                List.of("version", "1.8", "has", "52", "tests")
        );
        assertIterableEquals(expected, tokenizer.tokenize(input));
    }

    @Test
    void exclamationAndQuestionMarksBetweenDigitsStillEndSentences() {
        for (String mark : List.of("!", "?")) {
            assertEquals(List.of(List.of("score", "1"), List.of("2", "players")),
                    tokenizer.tokenize("Score 1" + mark + "2 players."));
        }
    }

    @Test
    void standaloneAndTrailingHyphensAreRemoved() {
        assertEquals(List.of(List.of("hello", "world")), tokenizer.tokenize("Hello - world."));
        assertEquals(List.of(List.of("hello", "world")), tokenizer.tokenize("-Hello- --world--."));
        assertTrue(tokenizer.tokenize("---").isEmpty());
    }

    @Test
    void repeatedPeriodsBetweenDigitsStillEndSentences() {
        assertEquals(List.of(List.of("1"), List.of("2")), tokenizer.tokenize("1...2"));
    }

    @Test
    void finishedLengthIgnoresDecimalPeriodsButIncludesSentenceEnds() {
        assertEquals(0, tokenizer.finishedLength("Version 1.8"));
        assertEquals("Version 1.8.".length(), tokenizer.finishedLength("Version 1.8. More"));
        assertEquals(2, tokenizer.finishedLength("1!2"));
    }

    @Test
    void testAbbreviationsDoNotSplitSentences() {
        // Ensures titles and common abbreviations keep the sentence intact
        String input = "Mr. Smith and Dr. Jones went to Washington, i.e. the capital.";
        List<List<String>> expected = List.of(
                List.of("mr.", "smith", "and", "dr.", "jones", "went", "to", "washington", "i.e.", "the", "capital")
        );
        assertIterableEquals(expected, tokenizer.tokenize(input));
    }

    @Test
    void testQuotesAfterPeriodsAreConsumed() {
        // Ensures the closing quote doesn't become a garbage token in the next sentence array
        String input = "He said \"hi.\" Then he left.";
        List<List<String>> expected = List.of(
                List.of("he", "said", "hi"),
                List.of("then", "he", "left")
        );
        assertIterableEquals(expected, tokenizer.tokenize(input));
    }

    @Test
    void testEmDashesSplitWords() {
        // Ensures true em-dashes separate words, unlike standard hyphens
        String input = "The project—which was difficult—is finished.";
        List<List<String>> expected = List.of(
                List.of("the", "project", "which", "was", "difficult", "is", "finished")
        );
        assertIterableEquals(expected, tokenizer.tokenize(input));
    }

    @Test
    void testEllipsesEndSentences() {
        // Ensures multiple periods act as a standard sentence boundary
        String input = "Wait... what just happened?";
        List<List<String>> expected = List.of(
                List.of("wait"),
                List.of("what", "just", "happened")
        );
        assertIterableEquals(expected, tokenizer.tokenize(input));
    }

    @Test
    void testExclamationAndQuestionMarksSplitAfterAbbreviations() {
        // Ensures abbreviation rules do not suppress non-period sentence boundaries (e.g., Dr?)
        String input = "Is she a Dr? Yes.";
        List<List<String>> expected = List.of(
                List.of("is", "she", "a", "dr"),
                List.of("yes")
        );
        assertIterableEquals(expected, tokenizer.tokenize(input));
    }

    @Test
    void completedSingleLetterSentencesHaveBoundaries() {
        assertEquals("Use e.".length(), tokenizer.finishedLength("Use e."));
        assertEquals("That is i.".length(), tokenizer.finishedLength("That is i."));
        assertEquals(0, tokenizer.finishedLength("Use e.g. "));
        assertTrue(tokenizer.finishedLength("Use e. ") > 0);
    }

    @Test
    void singleLetterSentenceEndsAreStrippedRegardlessOfTrailingWhitespace() {
        for (String suffix : List.of("", " ", "\n", "\r\n")) {
            assertEquals(List.of(List.of("so", "do", "i")), tokenizer.tokenize("So do I." + suffix));
            assertEquals(List.of(List.of("grade", "e")), tokenizer.tokenize("Grade E." + suffix));
        }
    }
}
