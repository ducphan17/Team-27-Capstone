package edu.sentencebuilder.ui;
// Tien Phan


import edu.sentencebuilder.dao.WordDAO;
import edu.sentencebuilder.dao.WordPairDAO;
import edu.sentencebuilder.generator.Follower;
import edu.sentencebuilder.model.Word;
import edu.sentencebuilder.parser.AutocompleteService;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.skin.TextFieldSkin;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Text;
import javafx.util.Duration;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Autocomplete tab: suggests the top followers of the last finished word, with their
 * imported and typed counts, and keeps the list in step with the text (including
 * backspacing). Learns word by word: when a space, {@code , . ! ? ; :} or Enter finishes a
 * word, the pair (previous word, that word) is saved through {@link AutocompleteService},
 * which holds new pairs back until they are typed often enough. Picking a suggestion counts
 * its pair at once. Pairs whose save fails are kept in {@link PendingSentences}' file and
 * retried, also after a restart. Lookups, saves, and file writes run on background threads;
 * controls are touched only on the JavaFX Application Thread.
 */
public class AutocompleteController {

    /** Seconds to wait before retrying pairs whose save failed. */
    static final int RETRY_SECONDS = 10;

    /** Failed saves in a row after which only new words or Enter retry. */
    static final int MAX_AUTOMATIC_RETRIES = 3;

    /** Seconds the app waits on close for a running save to finish. */
    private static final int SHUTDOWN_WAIT_SECONDS = 5;

    /** Milliseconds of typing pause before followers are looked up, so not every keystroke queries. */
    private static final int LOOKUP_DELAY_MS = 150;

    private static final String HINT = "Suggestions appear as you type a word that has been followed before.";

    @FXML private TextField inputField;
    @FXML private Label suggestionsLabel;
    @FXML private ListView<Follower> suggestionList;
    @FXML private Label statusLabel;
    @FXML private Text ghostText;

    private final WordPairDAO wordPairs = new WordPairDAO(new WordDAO());
    private final AutocompleteService autocomplete = new AutocompleteService();

    // One writer thread runs saves and pending-file writes in order, so they never compete.
    private final ExecutorService saver = Executors.newSingleThreadExecutor(work -> {
        Thread thread = new Thread(work, "autocomplete-save");
        thread.setDaemon(true); // don't keep the JVM alive after the window closes
        return thread;
    });
    private final PauseTransition retryTimer = new PauseTransition(Duration.seconds(RETRY_SECONDS));
    private final PauseTransition lookupDelay = new PauseTransition(Duration.millis(LOOKUP_DELAY_MS));

    /** Pairs not saved yet, in typing order. Used only on the save thread. */
    private final List<List<String>> unsaved = new ArrayList<>();
    /** True while the pending file lists pairs. Used only on the save thread. */
    private boolean pendingFileHasPairs;
    /** Failed saves in a row; JavaFX Application Thread only. */
    private int failedSaves;

    /** Increases with every lookup; a result from an older lookup is stale and ignored. */
    private int lookupGeneration;
    /** The word whose followers are shown or loading; {@code null} when none (or its lookup failed). */
    private String suggestionsFor;
    /** True while Enter adds a period, so the text change is reported as a sentence end. */
    private boolean endingSentence;
    /** True while a picked suggestion is inserted; its pairs are counted by the pick itself. */
    private boolean insertingSuggestion;
    /** The text at the last Enter, whose final "i." Enter already counted; null after any edit. */
    private String settledByEnter;

    /** Re-places the ghost text after every layout pass of the scene. */
    private final Runnable placeGhostAfterLayout = this::placeGhostText;

    private List<String> currentSuggestions = List.of();
    private int suggestionIndex = 0;

    @FXML
    private void initialize() {
        suggestionList.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(Follower follower, boolean empty) {
                super.updateItem(follower, empty);
                setText(empty || follower == null ? null : follower.text()
                        + "    (imported " + follower.count() + " · typed " + follower.userCount() + ")");
            }
        });
        inputField.textProperty().addListener((obs, oldText, newText) -> onTextChanged(oldText, newText));
        inputField.setOnAction(e -> onEnter());
        // Ghost text: shown only with the caret at the end, and placed after each layout pass,
        // once the field has scrolled its text into its final position.
        inputField.caretPositionProperty().addListener((obs, oldPos, newPos) -> updateGhostDisplay());
        inputField.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (oldScene != null) {
                oldScene.removePostLayoutPulseListener(placeGhostAfterLayout);
            }
            if (newScene != null) {
                newScene.addPostLayoutPulseListener(placeGhostAfterLayout);
            }
        });
        Rectangle ghostClip = new Rectangle(); // a very long suggestion never spills out of the box
        ghostClip.widthProperty().bind(inputField.widthProperty());
        ghostClip.heightProperty().bind(inputField.heightProperty());
        ghostText.getParent().setClip(ghostClip);

        //Ghost text interceptor
        inputField.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (currentSuggestions.isEmpty()) return;

            KeyCode code = event.getCode();
            boolean noModifiers = !event.isShiftDown()
                    && !event.isControlDown()
                    && !event.isAltDown()
                    && !event.isMetaDown();
            boolean atEndWithoutSelection = inputField.getCaretPosition() == inputField.getLength()
                    && inputField.getSelection().getLength() == 0;

            if ((code == KeyCode.TAB || code == KeyCode.RIGHT) && noModifiers && atEndWithoutSelection) {
                acceptSuggestion(currentSuggestions.get(suggestionIndex));
                clearGhostState();
                event.consume(); // Prevents Tab from shifting window focus

            } else if (code == KeyCode.DOWN) {
                // Cycle forward
                suggestionIndex = (suggestionIndex + 1) % currentSuggestions.size();
                updateGhostDisplay();
                event.consume(); // Prevents caret from moving

            } else if (code == KeyCode.UP) {
                // Cycle backward
                suggestionIndex = (suggestionIndex - 1 + currentSuggestions.size()) % currentSuggestions.size();
                updateGhostDisplay();
                event.consume(); // Prevents caret from moving
            }
        });

        suggestionList.setOnMouseClicked(e -> acceptSelectedSuggestion());
        suggestionList.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                acceptSelectedSuggestion();
            }
        });
        retryTimer.setOnFinished(e -> save(List.of()));
        lookupDelay.setOnFinished(e -> loadSuggestions(suggestionsFor));
        deleteExpiredPendingPairs();
        restoreUnsavedPairs();
        // On close, let a running save and its pending-file update finish instead of
        // stopping them halfway. Daemon threads keep running while shutdown hooks run.
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            saver.shutdown();
            try {
                saver.awaitTermination(SHUTDOWN_WAIT_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                // Exiting anyway; the pending file still lists anything unconfirmed.
            }
        }));
    }

    private void onTextChanged(String oldText, String newText) {
        boolean settled = oldText.equals(settledByEnter);
        settledByEnter = null;
        if (!insertingSuggestion) {
            learn(AutocompleteInput.completedPairs(oldText, newText, settled));
        }
        if (newText.isBlank()) {
            showNoSuggestions(HINT);
            return;
        }
        String sentenceMessage = endingSentence || AutocompleteInput.endsSentence(oldText, newText)
                ? "Sentence finished. Keep typing to start a new one." : null;
        updateSuggestions(AutocompleteInput.contextWord(newText).orElse(null), sentenceMessage);
    }

    /**
     * Enter ends the current sentence the same way typing a period does (which finishes its
     * last word), keeping the text. It also retries waiting pairs right away.
     */
    private void onEnter() {
        String text = inputField.getText();
        String ended = AutocompleteInput.withEndMark(text);
        if (!ended.equals(text)) {
            endingSentence = true;
            try {
                inputField.setText(ended); // the text listener learns the last pair
            } finally {
                endingSentence = false;
            }
            inputField.positionCaret(ended.length());
        }
        // A final "i." stays open while typing (it may become "i.e."); Enter finishes it, once.
        if (!ended.equals(settledByEnter)) {
            learn(AutocompleteInput.pairsFinishedByEnter(ended));
            settledByEnter = ended;
        }
        save(List.of());
    }

    /** Saves finished pairs; a pair with an oversized word is reported instead of saved. */
    private void learn(List<List<String>> pairs) {
        List<List<String>> valid = new ArrayList<>();
        for (List<String> pair : pairs) {
            try {
                pair.forEach(Word::validateTextLength);
                valid.add(pair);
            } catch (IllegalArgumentException e) {
                statusLabel.setText("Not saved: " + e.getMessage());
            }
        }
        if (!valid.isEmpty()) {
            save(valid);
        }
    }

    /**
     * Shows followers of {@code word}, reloading after a short typing pause only when the word
     * changed or its lookup failed. The old list is cleared at once, so followers of a
     * different word can never be picked.
     */
    private void updateSuggestions(String word, String sentenceMessage) {
        if (word == null) {
            // Imported pairs never cross a sentence end, so nothing "follows" after one.
            if (sentenceMessage != null) {
                showNoSuggestions(sentenceMessage);
            } else if (suggestionsFor != null) {
                showNoSuggestions(HINT); // e.g. backspaced past the only word
            }
            return;
        }
        if (!word.equals(suggestionsFor)) {
            lookupGeneration++; // a lookup still running is for another word
            suggestionsFor = word;
            clearSuggestions();
            suggestionsLabel.setText("Looking up words after \"" + word + "\"…");
            lookupDelay.playFromStart();
        }
    }

    private void loadSuggestions(String word) {
        int request = ++lookupGeneration;
        clearGhostState();
        Background.run("autocomplete-lookup",
                // getFollowers is already sorted best first (counts, with typed counts decaying).
                () -> wordPairs.getFollowers(word).stream()
                        .limit(AutocompleteInput.MAX_SUGGESTIONS)
                        .toList(),
                suggestions -> {
                    if (request != lookupGeneration) {
                        return; // the text has changed; a newer lookup owns the list
                    }
                    suggestionList.getItems().setAll(suggestions);

                    // Ghost text state update
                    // Extract just the string text from the Follower objects
                    currentSuggestions = suggestions.stream()
                            .map(Follower::text)
                            .toList();
                    suggestionIndex = 0;
                    updateGhostDisplay();

                    suggestionsLabel.setText(suggestions.isEmpty()
                            ? "No words have followed \"" + word + "\" yet."
                            : "Words that often follow \"" + word + "\" (click to add):");
                },
                error -> {
                    if (request != lookupGeneration) {
                        return;
                    }
                    clearSuggestions();
                    suggestionsFor = null; // the next edit looks it up again
                    suggestionsLabel.setText("Could not load suggestions: " + Background.describe(error)
                            + ". Keep typing to try again.");
                });
    }

    private void showNoSuggestions(String message) {
        lookupDelay.stop();
        lookupGeneration++; // a lookup still running must not refill the list
        suggestionsFor = null;
        clearSuggestions();
        suggestionsLabel.setText(message);
    }

    /**
     * Saves {@code pairs}, together with any still waiting, on the save thread in one
     * transaction. New pairs are written to the pending file before the attempt, so closing
     * the app during a stalled save loses nothing; on failure they wait there for the next one.
     */
    private void save(List<List<String>> pairs) {
        Background.run(saver,
                () -> {
                    unsaved.addAll(pairs);
                    if (!pairs.isEmpty()) {
                        rememberUnsaved();
                    }
                    List<List<String>> batch = List.copyOf(unsaved);
                    autocomplete.recordPairs(batch);
                    unsaved.clear();
                    if (pendingFileHasPairs) {
                        rememberUnsaved(); // deletes the file
                    }
                    return batch.size() - pairs.size(); // pairs that had been waiting
                },
                savedWaiting -> {
                    if (savedWaiting > 0) {
                        statusLabel.setText("Saved " + savedWaiting + " word pair"
                                + (savedWaiting == 1 ? "" : "s") + " that were waiting.");
                    }
                    failedSaves = 0;
                    retryTimer.stop();
                },
                error -> {
                    failedSaves++;
                    boolean retry = failedSaves <= MAX_AUTOMATIC_RETRIES;
                    statusLabel.setText("Could not save typed words: " + Background.describe(error) + ". "
                            + (retry ? "Retrying in " + RETRY_SECONDS + " seconds, or press Enter to retry now."
                                     : "Press Enter to retry."));
                    if (retry) {
                        retryTimer.playFromStart();
                    }
                });
    }

    /**
     * Writes the unsaved pairs to the pending file. Runs on the save thread only, so writes
     * happen in order. A failed write is reported but never blocks the save itself.
     */
    private void rememberUnsaved() {
        try {
            PendingSentences.write(PendingSentences.FILE, unsaved);
            pendingFileHasPairs = !unsaved.isEmpty();
        } catch (IOException e) {
            Platform.runLater(() -> statusLabel.setText("Could not remember unsaved words in "
                    + PendingSentences.FILE + ": " + Background.describe(e)));
        }
    }

    /** Drops pending pairs nobody typed again within the expiry period. */
    private void deleteExpiredPendingPairs() {
        Background.run(saver, autocomplete::deleteExpiredPending,
                removed -> { },
                error -> statusLabel.setText("Could not remove old pending word pairs: "
                        + Background.describe(error)));
    }

    /** Retries pairs an earlier run of the app could not save. */
    private void restoreUnsavedPairs() {
        // On the save thread, so the file is read before any save can rewrite it.
        Background.run(saver,
                () -> {
                    // Sentences saved by older versions become pairs; the next write stores them as pairs.
                    List<List<String>> restored = PendingSentences.readPairs(PendingSentences.FILE);
                    unsaved.addAll(restored);
                    pendingFileHasPairs = !restored.isEmpty();
                    return restored.size();
                },
                restored -> {
                    if (restored > 0) {
                        save(List.of());
                    }
                },
                error -> statusLabel.setText("Could not read unsaved words from "
                        + PendingSentences.FILE + ": " + Background.describe(error)));
    }

    private void acceptSelectedSuggestion() {
        Follower suggestion = suggestionList.getSelectionModel().getSelectedItem();
        if (suggestion == null) {
            return;
        }
        suggestionList.getSelectionModel().clearSelection();
        acceptSuggestion(suggestion.text());
        inputField.requestFocus();
    }

    /**
     * Adds {@code picked}, a follower of {@link #suggestionsFor}, to the text and counts
     * exactly that offered pair (plus any word the inserted space finishes).
     */
    private void acceptSuggestion(String picked) {
        String text = inputField.getText();
        List<List<String>> pairs = AutocompleteInput.pickedPairs(
                text, suggestionsFor, picked, text.equals(settledByEnter));
        String withPick = AutocompleteInput.applySuggestion(text, picked);
        insertingSuggestion = true;
        try {
            inputField.setText(withPick);
        } finally {
            insertingSuggestion = false;
        }
        inputField.positionCaret(withPick.length());
        learn(pairs);
    }

    /**
     * Shows the current suggestion in grey right after the caret, when the caret is at the end
     * of the text. The field gets extra right padding as wide as the suggestion, so on a long
     * line it scrolls the typed text left and the suggestion still fits.
     */
    private void updateGhostDisplay() {
        String typed = inputField.getText();
        boolean caretAtEnd = inputField.getCaretPosition() == typed.length()
                && inputField.getSelection().getLength() == 0;
        if (currentSuggestions.isEmpty() || !caretAtEnd) {
            hideGhostText();
            return;
        }
        String suggestion = currentSuggestions.get(suggestionIndex);
        // Call the pure Java utility method we added to AutocompleteInput
        String ghost = AutocompleteInput.generateGhostText(typed, suggestion);
        ghostText.setFont(inputField.getFont());
        ghostText.setText(ghost.substring(typed.length()));
        // Never reserve more than half the field, so some typed text always stays visible.
        // A few extra pixels cover the caret, which the field keeps just inside its text area.
        reserveRoomForGhost(Math.min(ghostText.getLayoutBounds().getWidth() + 4, inputField.getWidth() / 2));
        placeGhostText();
    }

    /** Puts the ghost text at the caret, using where the field has actually scrolled its text. */
    private void placeGhostText() {
        if (ghostText.getText().isEmpty() || !(inputField.getSkin() instanceof TextFieldSkin skin)) {
            ghostText.setVisible(false);
            return;
        }
        Rectangle2D caret = skin.getCharacterBounds(inputField.getLength());
        ghostText.setLayoutX(inputField.getLayoutX() + caret.getMaxX());
        ghostText.setLayoutY(typedTextBaseline());
        ghostText.setVisible(true);
    }

    /**
     * The baseline of the text the field draws, in the ghost text's parent coordinates, so the
     * ghost sits exactly on the same line. Falls back to the field's reported baseline.
     */
    private double typedTextBaseline() {
        for (Node node : inputField.lookupAll(".text")) {
            if (node instanceof Text typed && typed.getText().equals(inputField.getText())) {
                Bounds bounds = typed.getLayoutBounds();
                Point2D baseline = typed.localToScene(0, bounds.getMinY() + typed.getBaselineOffset());
                return ghostText.getParent().sceneToLocal(baseline).getY();
            }
        }
        return inputField.getLayoutY() + inputField.getBaselineOffset();
    }

    /** Widens the input field's right padding by {@code width} pixels (0 restores the CSS padding). */
    private void reserveRoomForGhost(double width) {
        inputField.setStyle("");
        if (width <= 0) {
            return;
        }
        inputField.applyCss(); // read the stylesheet padding, not an earlier reservation
        Insets base = inputField.getPadding();
        inputField.setStyle(String.format(Locale.ROOT, "-fx-padding: %.1f %.1f %.1f %.1f;",
                base.getTop(), base.getRight() + width, base.getBottom(), base.getLeft()));
    }

    private void hideGhostText() {
        ghostText.setText("");
        ghostText.setVisible(false);
        reserveRoomForGhost(0);
    }

    private void clearGhostState() {
        currentSuggestions = List.of();
        suggestionIndex = 0;
        hideGhostText();
    }

    private void clearSuggestions() {
    suggestionList.getItems().clear();
    clearGhostState();
    }
}
