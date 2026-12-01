// Tien Phan

package edu.sentencebuilder.ui;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AutocompleteInputTest {

    private static Optional<String> context(String text) {
        return AutocompleteInput.contextWord(text);
    }

    @Test
    void suggestionsBelongToTheLastWordTypedWithOrWithoutASpace() {
        assertEquals(Optional.of("puppies"), context("puppies"));
        assertEquals(Optional.of("puppies"), context("puppies "));
        assertEquals(Optional.of("chase"), context("puppies chase,"));
        assertEquals(Optional.of("pupp"), context("pupp")); // looked up; usually has no followers
    }

    @Test
    void backspacingTheSpaceKeepsTheSameWord() {
        assertEquals(context("puppies chase "), context("puppies chase"));
        assertEquals(Optional.of("chas"), context("puppies chas"));
        assertTrue(context("").isEmpty());
        assertTrue(context("  ").isEmpty());
    }

    @Test
    void noSuggestionsRightAfterASentenceEnds() {
        assertTrue(context("the cat.").isEmpty());
        assertTrue(context("the cat. ").isEmpty());
        assertTrue(context("the cat!").isEmpty());
        assertTrue(context("why not? ").isEmpty());
        assertEquals(Optional.of("i"), context("the cat. i"));
        assertEquals(Optional.of("there"), context("hi! there"));
    }

    @Test
    void wordsAreNormalizedLikeImportedText() {
        assertEquals(Optional.of("don't"), context("The Don’t "));
        assertEquals(Optional.of("hello"), context("'Hello' "));
    }

    @Test
    void sentenceEndsWhenAnEndMarkIsAddedAtTheEnd() {
        assertTrue(AutocompleteInput.endsSentence("the cat", "the cat."));
        assertTrue(AutocompleteInput.endsSentence("hi", "hi!"));
        assertTrue(AutocompleteInput.endsSentence("why", "why?"));
        assertTrue(AutocompleteInput.endsSentence("hello ", "hello ."));
        assertTrue(AutocompleteInput.endsSentence("", "Pasted text. More"));
        assertFalse(AutocompleteInput.endsSentence("the cat.", "the cat. "));
        assertFalse(AutocompleteInput.endsSentence("the cat.", "the cat"));
        assertFalse(AutocompleteInput.endsSentence("the cat ", "the. cat "));
    }

    @Test
    void enterEndsTheLastSentenceWithAPeriod() {
        assertEquals("puppies love cats.", AutocompleteInput.withEndMark("puppies love cats"));
        assertEquals("puppies love cats.", AutocompleteInput.withEndMark("puppies love cats, "));
        assertEquals("hi! there.", AutocompleteInput.withEndMark("hi! there"));
    }

    @Test
    void enterLeavesFinishedOrEmptyTextAlone() {
        assertEquals("the cat.", AutocompleteInput.withEndMark("the cat."));
        assertEquals("the cat! ", AutocompleteInput.withEndMark("the cat! "));
        assertEquals("why? ,", AutocompleteInput.withEndMark("why? ,"));
        assertEquals("", AutocompleteInput.withEndMark(""));
    }

    @Test
    void finishedPartStopsAtTheLastEndMark() {
        assertEquals("the cat. it ran!", AutocompleteInput.finishedPart("the cat. it ran! and"));
        assertEquals("", AutocompleteInput.finishedPart("no end yet"));
    }

    /** Types {@code text} one character at a time, then presses Enter, collecting finished pairs. */
    private static List<List<String>> typeThenEnter(String text) {
        List<List<String>> pairs = new ArrayList<>();
        String current = "";
        for (char c : text.toCharArray()) {
            pairs.addAll(AutocompleteInput.completedPairs(current, current + c));
            current += c;
        }
        pairs.addAll(AutocompleteInput.completedPairs(current, AutocompleteInput.withEndMark(current)));
        return pairs;
    }

    @Test
    void pairsAreLearnedPerWordAndNeverCrossASentenceEnd() {
        assertEquals(List.of(List.of("how", "are"), List.of("are", "you"), List.of("i", "am"),
                        List.of("am", "fine")),
                typeThenEnter("How are you? I am fine"));
    }

    @Test
    void anyBoundaryFinishesAWordButAnUnfinishedWordIsNotLearned() {
        assertEquals(List.of(List.of("red", "green"), List.of("green", "blue"), List.of("blue", "gray")),
                typeThenEnter("red, green; blue: gray"));
        assertEquals(List.of(), AutocompleteInput.completedPairs("the ca", "the cat"));
        assertEquals(List.of(List.of("the", "cat")), AutocompleteInput.completedPairs("the cat", "the cat "));
        // A second space or a space after a comma finishes nothing new.
        assertEquals(List.of(), AutocompleteInput.completedPairs("the cat ", "the cat  "));
        assertEquals(List.of(), AutocompleteInput.completedPairs("the cat,", "the cat, "));
        // Edits that are not appended at the end finish nothing.
        assertEquals(List.of(), AutocompleteInput.completedPairs("the cat sat", "the  cat sat"));
    }

    @Test
    void numbersAndStrayLettersAreSkippedWithoutBreakingThePair() {
        assertEquals(List.of(List.of("i", "have"), List.of("have", "cats"), List.of("cats", "a"),
                        List.of("a", "lot")),
                typeThenEnter("I have 3 cats x a lot"));
    }

    @Test
    void pickingASuggestionFinishesItsPair() {
        String before = "good";
        assertEquals(List.of(List.of("good", "luck")),
                AutocompleteInput.completedPairs(before, AutocompleteInput.applySuggestion(before, "luck")));
    }

    @Test
    void suggestionIsAddedAfterTheLastWord() {
        assertEquals("puppies chase ", AutocompleteInput.applySuggestion("puppies", "chase"));
        assertEquals("puppies chase ", AutocompleteInput.applySuggestion("puppies ", "chase"));
        assertEquals("puppies, chase ", AutocompleteInput.applySuggestion("puppies,", "chase"));
        assertEquals("chase ", AutocompleteInput.applySuggestion("", "chase"));
        assertEquals(Optional.of("chase"), context(AutocompleteInput.applySuggestion("puppies", "chase")));
    }

    @Test
    void decimalsStayWholeInSuggestionsAndPastedSentences() {
        assertEquals(Optional.of("1.8"), context("Version 1.8 "));
        assertEquals("", AutocompleteInput.finishedPart("Version 1.8"));
        assertFalse(AutocompleteInput.endsSentence("", "Version 1.8"));
        assertEquals("Version 1.8.", AutocompleteInput.withEndMark("Version 1.8"));
    }

    @Test
    void numericPeriodWaitsUntilTheFollowingCharacterConfirmsItsMeaning() {
        assertFalse(AutocompleteInput.endsSentence("Version 1", "Version 1."));
        assertFalse(AutocompleteInput.endsSentence("Version 1.", "Version 1.8"));
        assertTrue(AutocompleteInput.endsSentence("Score 1.", "Score 1. "));
        assertTrue(AutocompleteInput.endsSentence("Score 1.", "Score 1.Next"));
        assertEquals("Score 1.", AutocompleteInput.withEndMark("Score 1."));
    }

    @Test
    void decimalSentenceEndsAndFollowingContextsAgreeWithTokenizer() {
        String finished = "Version 1.8. ";
        assertTrue(AutocompleteInput.endsSentence("Version 1.8.", finished));
        assertEquals("Version 1.8.", AutocompleteInput.finishedPart(finished));
        assertTrue(context(finished).isEmpty());
        assertEquals(Optional.of("next"), context(finished + "Next"));
        assertEquals("Version 1.8!", AutocompleteInput.finishedPart("Version 1.8! Next"));
    }

    @Test
    void ambiguousAbbreviationPrefixesWaitForFollowingText() {
        for (String prefix : List.of("Use e", "That is i")) {
            assertFalse(AutocompleteInput.endsSentence(prefix, prefix + "."));
            assertEquals("", AutocompleteInput.finishedPart(prefix + "."));
            assertTrue(AutocompleteInput.endsSentence(prefix + ".", prefix + ". "));
            assertEquals(prefix + ".", AutocompleteInput.finishedPart(prefix + ". "));
        }
        assertEquals("", AutocompleteInput.finishedPart("Use e.g. "));
        assertEquals("", AutocompleteInput.finishedPart("That is i.e. "));
    }

    @Test
    void enterConfirmsSingleLetterSentenceEndsWithoutAddingAnotherPeriod() {
        for (String text : List.of("So do I", "Use e")) {
            assertEquals(text + ".", AutocompleteInput.withEndMark(text));
            assertEquals(text + ".", AutocompleteInput.withEndMark(text + "."));
            assertEquals(text + ". ", AutocompleteInput.withEndMark(text + ". "));
        }
    }
}
