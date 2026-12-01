// Tien Phan

package edu.sentencebuilder.ui;

import edu.sentencebuilder.parser.Tokenizer;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Text rules for the Autocomplete tab, kept free of JavaFX so they can be unit-tested:
 * which word the suggestions belong to, which word pairs an edit finishes, when an edit ends
 * a sentence, how Enter ends a sentence, and how a picked suggestion is inserted. Words are normalized by the same
 * {@link Tokenizer} the importer uses, so typed and imported words match ("The" and "the"
 * are one word).
 */
final class AutocompleteInput {

    /** How many followers the tab shows. */
    static final int MAX_SUGGESTIONS = 5;

    /** Characters that finish the word before them. Enter adds a period, so it finishes one too. */
    private static final String WORD_BOUNDARIES = " ,.!?;:";

    private static final Tokenizer TOKENIZER = new Tokenizer();
    // A following g or e could turn this period into the start of e.g. or i.e.
    private static final Pattern ABBREVIATION_PREFIX = Pattern.compile("(?i)\\b[ei]\\.\\z");

    private AutocompleteInput() {
    }

    /**
     * The word whose followers should be shown: the last word of the current sentence, whether
     * or not a space follows it, so suggestions appear as soon as a known word is typed and
     * deleting the space after it changes nothing. Empty when the sentence has no words yet or
     * has just ended, since imported pairs never cross a sentence end.
     */
    static Optional<String> contextWord(String text) {
        String current = text == null ? "" : text;
        List<List<String>> words = TOKENIZER.tokenize(current.substring(finishedPart(current).length()));
        return words.isEmpty() ? Optional.empty() : Optional.of(words.getLast().getLast());
    }

    /**
     * True when appending text confirms a new sentence boundary. A period after a digit
     * or a single e/i waits for a following character (or Enter) to distinguish decimals
     * and abbreviations from sentence ends.
     * Edits earlier in the text never count.
     */
    static boolean endsSentence(String oldText, String newText) {
        String old = oldText == null ? "" : oldText;
        return newText != null && newText.startsWith(old)
                && finishedPart(newText).length() > finishedPart(old).length();
    }

    /**
     * The text with its last sentence ended, for Enter: trailing spaces and commas are dropped
     * and a period is added. Unchanged when the last sentence already ends with
     * {@code . ! ?} or the text has no unfinished words.
     */
    static String withEndMark(String text) {
        String trimmed = text.replaceAll("[\\s,]+$", "");
        // Enter uses completed-text boundaries, confirming periods deferred while typing.
        String lastSentence = trimmed.substring(TOKENIZER.finishedLength(trimmed));
        return TOKENIZER.tokenize(lastSentence).isEmpty() ? text : trimmed + ".";
    }

    /** Finished prefix, deferring a trailing period that could start a decimal or abbreviation. */
    static String finishedPart(String text) {
        int end = TOKENIZER.finishedLength(text);
        if (end == text.length() && end > 1 && text.charAt(end - 1) == '.'
                && (Character.isDigit(text.codePointBefore(end - 1))
                    || ABBREVIATION_PREFIX.matcher(text).find())) {
            end = TOKENIZER.finishedLength(text.substring(0, end - 1));
        }
        return text.substring(0, end);
    }

    /**
     * The (previous word, finished word) pairs that text appended to {@code oldText} finishes.
     * A word is finished when a boundary character ({@code space , . ! ? ; :}) is typed right
     * after it. Words are normalized like imported text; numbers and single letters other than
     * "a" and "i" are skipped (the word before them stays the previous word). The previous
     * word comes from the same sentence only, so pairs never cross {@code . ! ?}. A period
     * right after a single e or i may start "e.g." or "i.e.", so that word is finished only by
     * the next character that is not a letter (or by Enter, see {@link #pairsFinishedByEnter}).
     * Edits earlier in the text finish nothing.
     */
    static List<List<String>> completedPairs(String oldText, String newText) {
        return completedPairs(oldText, newText, false);
    }

    /**
     * Like {@link #completedPairs(String, String)}; {@code oldEndSettled} says Enter already
     * finished a word left open by a period at the end of {@code oldText}, so it is not counted again.
     */
    static List<List<String>> completedPairs(String oldText, String newText, boolean oldEndSettled) {
        String old = oldText == null ? "" : oldText;
        if (newText == null || !newText.startsWith(old)) {
            return List.of();
        }
        List<List<String>> pairs = new ArrayList<>();
        for (int i = Math.max(old.length(), 1); i < newText.length(); i++) {
            char c = newText.charAt(i);
            char before = newText.charAt(i - 1);
            if (WORD_BOUNDARIES.indexOf(c) >= 0
                    && !Character.isWhitespace(before) && WORD_BOUNDARIES.indexOf(before) < 0) {
                if (c != '.' || !mayStartAbbreviation(newText, i)) {
                    addPairEndingAt(newText, i, pairs);
                }
            } else if (before == '.' && !Character.isLetter(c) && mayStartAbbreviation(newText, i - 1)
                    && !(oldEndSettled && i == old.length())) {
                addPairEndingAt(newText, i - 1, pairs); // "i." was not the start of "i.e."
            }
        }
        return pairs;
    }

    /**
     * The pair Enter finishes on top of what its text change finishes: a final "i." or "e."
     * that typing alone leaves open.
     */
    static List<List<String>> pairsFinishedByEnter(String text) {
        return completedPairs(text, text + " ");
    }

    /**
     * The pairs counted when {@code picked}, a suggestion for {@code from}, is added to
     * {@code text}: any word the inserted space finishes, then exactly the offered pair, even
     * when typing that word would be skipped (such as a number).
     */
    static List<List<String>> pickedPairs(String text, String from, String picked, boolean textEndSettled) {
        String withPick = applySuggestion(text, picked);
        // Leave out the trailing space, which would learn the picked word by the typing rules.
        List<List<String>> pairs = new ArrayList<>(
                completedPairs(text, withPick.substring(0, withPick.length() - 1), textEndSettled));
        if (from != null) {
            pairs.add(List.of(from, picked));
        }
        return pairs;
    }

    /** True when the period at {@code dot} follows a lone e or i, as in "e." or "i.". */
    private static boolean mayStartAbbreviation(String text, int dot) {
        return ABBREVIATION_PREFIX.matcher(text.substring(0, dot + 1)).find();
    }

    /** Adds (previous word, word) for the word that the boundary at {@code boundary} finishes. */
    private static void addPairEndingAt(String text, int boundary, List<List<String>> pairs) {
        // Keep the boundary when the word keeps it (as "e.g." does), unless it ended the sentence.
        String upTo = text.substring(0, boundary + 1);
        if (TOKENIZER.finishedLength(upTo) == upTo.length()) {
            upTo = upTo.substring(0, boundary);
        }
        List<List<String>> sentence = TOKENIZER.tokenize(upTo.substring(TOKENIZER.finishedLength(upTo)));
        if (sentence.isEmpty() || !Tokenizer.isLearnable(sentence.getLast().getLast())) {
            return;
        }
        List<String> words = sentence.getLast().stream().filter(Tokenizer::isLearnable).toList();
        if (words.size() >= 2) {
            pairs.add(List.of(words.get(words.size() - 2), words.getLast()));
        }
    }

    /**
     * Returns the field text after picking {@code suggestion}, a follower of the last word:
     * the suggestion is added after that word, followed by a space.
     */
    static String applySuggestion(String text, String suggestion) {
        String current = text == null ? "" : text;
        boolean needsSpace = !current.isEmpty() && !Character.isWhitespace(current.charAt(current.length() - 1));
        return current + (needsSpace ? " " : "") + suggestion + " ";
    }

    /**
     * Returns the full text to display in the ghost text layer.
     * Appends the suggestion to the current text, ensuring proper spacing.
     */
    static String generateGhostText(String text, String suggestion) {
        String current = text == null ? "" : text;
        boolean needsSpace = !current.isEmpty() && !Character.isWhitespace(current.charAt(current.length() - 1));
        return current + (needsSpace ? " " : "") + suggestion;
    }
}
