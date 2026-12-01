# Changelog

Current version: **3.0**

## Instructions for future updates

When a contributor asks to update this changelog:

- Add one new version entry above the previous entries, keeping the full history.
- Increase the version by one minor step for each new update: `1.1`, `1.2`, through `1.9`, then `2.0`, `2.1`, and so on. After any `.9`, increase the first number and reset the second number to `0`; do not use `1.10`.
- Update the current version shown at the top of this file.
- Record the contributor's full name under **Author** and the update date as `YYYY-MM-DD`. Ask for the name if it is unknown; do not reuse the previous author's name automatically. List all authors for a shared contribution.
- Review the actual changes since the previous checkpoint and describe what changed, why it matters, and how it was verified. Do not repeat earlier changes as new work.
- Distinguish implemented behavior from tested behavior. Record remaining verification when relevant.
- Use this project's version sequence even for small changes; it is a team convention rather than semantic versioning.

Entry template:

```markdown
## Version X.Y — YYYY-MM-DD

**Author:** Contributor's full name

### Changes

- Describe the changes and affected files.

### Verification

- Record checks performed and their results.
- Note relevant checks still pending.
```

## Version 3.0 — 2026-11-30

**Author:** Tien Phan

**Checkpoint:** Autocomplete learns word by word with a typo buffer and recency ranking; long-line ghost text fix.

### Changes

- **Schema (`schema.sql`, `schema-test.sql`):** Added nullable `word_pair.last_used` and a `pending_pair` table (`from_word`, `to_word` as `VARCHAR(100)` text, `count`, `first_seen`). Typed pairs are stored as text until trusted, so typos never create `word` rows. `schema.sql` documents the one-time `ALTER TABLE` for existing databases.
- **`WordPairDAO.java`:** Added `PROMOTE_THRESHOLD = 3`, `PENDING_EXPIRY_DAYS = 7`, and `HALF_LIFE_DAYS = 14` in one place. `recordTypedPair` bumps `user_count` and `last_used` for a pair already in `word_pair`; otherwise it counts the pair in `pending_pair` and, at the threshold, adds its words and moves it into `word_pair` with `user_count = 3`. `deleteExpiredPending` removes pending pairs older than 7 days. `getFollowers` now orders by `count + user_count × 0.5^(days since last_used / 14)` (no decay when `last_used` is NULL). Removed the unused `incrementUserCount`.
- **`Tokenizer.java`:** Added `isLearnable`: skips words without letters (numbers) and single letters other than "a" and "i".
- **`AutocompleteInput.java`:** Added `completedPairs(old, new)`: a space, `, . ! ? ; :` or Enter finishes the word before it; the previous word comes from the same sentence only, so pairs never cross `. ! ?`. Removed the unused `sentences()`.
- **`AutocompleteService.java`:** `recordSentences` became `recordPairs` (same single-transaction and close-failure handling); added `deleteExpiredPending`.
- **`AutocompleteController.java`:** Replaced save-on-sentence-end with per-word learning; picking a suggestion counts its pair immediately. Failed pairs wait in `autocomplete-pending.txt` and are retried with the next word, on Enter, and every 10 seconds (up to 3 automatic attempts). Expired pending pairs are deleted when the tab starts.
- **Ghost text (`autocomplete.fxml`, `AutocompleteController.java`):** Replaced the stacked ghost `TextField`, which scrolled separately and drifted out of line on long text, with a grey `Text` overlay placed at the caret after each layout pass, on the typed text's baseline. The input reserves right padding as wide as the suggestion (at most half the field), so long lines scroll left and the suggestion stays visible. The ghost hides when the caret is not at the end. Updated the hint text below the field.
- **Review fixes:** The pending file is written before each save attempt, not only after a failure, so closing during a stalled save keeps the new pairs. `PendingSentences.readPairs` turns sentence lines left by v2.x into adjacent learnable pairs instead of dropping them. A period after a lone "i" or "e" no longer learns `use → i` while `i.e.` is being typed: the word is finished by the next non-letter or by Enter (counted once), and words that keep their period (`e.g.`, `i.e.`) are learned with it, matching imported text. Picking a suggestion counts exactly the offered pair through `AutocompleteInput.pickedPairs`, so `chapter → 3` is counted even though typed numbers are skipped.
- **Removed:** `AutocompleteSaves.java` and `AutocompleteSavesTest.java` (sentence matching is no longer needed). `PendingSentences` is kept as the retry file (a pair is a two-word line), with `readPairs` added for older sentence lines.
- **Tests and documentation:** Updated the Autocomplete service tests for pairs; added per-word learning tests (no pair across sentences, every boundary character, skipped numbers and stray letters, `i.e.`/`e.g.` and a final `i.`, Enter not counting a word twice, picked pairs including a number), a test reading v2.x sentence lines as pairs, and an `isLearnable` test. In `FileImporterIT`, replaced the two sentence-saving tests with five: pending then promotion after 3 typings, known-pair bump, 7-day expiry, recency ranking, and rollback across pairs. Updated README, CLAUDE.md, and this changelog.

### Verification

- `mvn -o clean test`: 124 unit tests passed (141 − 24 removed save-once tests + 7 learning and pending-file tests).
- `mvn -o -Pdb-tests verify` against `sentencebuilder_test`: all 19 MySQL integration tests passed (the opt-in benchmark skipped), including promotion at 3, expiry at 7 days, and the ranking luck (6, today) > morning (20, 30 days ago) > job (3, 2 days ago).
- Upgraded the application database with the `ALTER TABLE` and `pending_pair` definition and confirmed both with `DESCRIBE word_pair; SHOW TABLES;`.
- In the running app, a pair typed 3 times appeared as a suggestion with typed count 3, and long lines scrolled left to keep the ghost suggestion visible. A headless check of the real `autocomplete.fxml` confirmed the ghost starts at the caret, ends inside the field, and sits within half a pixel of the typed text's baseline on short and long lines.
- Pending: confirm the baseline fix in the running app, and the remaining Autocomplete checks listed under **Still to do** in README.

## Version 2.9 — 2026-11-30

**Author:** Arath Brosig

**Checkpoint:** Added inline autocomplete UI feature for Autocomplete Tab

### Changes

- **`autocomplete.fxml`:** Wrapped the Autocomplete input in a `StackPane` with a non-editable, mouse-transparent `ghostTextField` layered behind a transparent `inputField` to render inline predictive ghost text. Removed an invalid `-fx-background-color: default;` inline style that caused JavaFX CSS `ClassCastException` warnings at runtime.
- **`AutocompleteController.java`:** Added `updateGhostDisplay()` and `clearGhostState()` to synchronize the inline ghost text with the active suggestion list and current input.
- **`AutocompleteInput.java`:** Added `generateGhostText(...)` as a JavaFX-free utility method to compute the displayed ghost text string from the current input and top suggestion.

### Verification

- Verified inline ghost text rendering and suggestion updates manually in the running JavaFX application (`mvn clean javafx:run`) with no CSS warnings in the console.
- Ran `mvn test` pass count 141.

## Version 2.8 — 2026-11-16

**Author:** Aalvee Ahtav

**Checkpoint:** Split workspace redesign, optional batch starting word, Josefin Sans typography, and dark mode.

### Changes

- **Shared interface (`main.fxml`, `app.css`, and all six tab views):** Added a consistent app header, teal accents, clearer page headings, aligned fields, and bordered settings/results panels. Import, Generate, Batch Generate, and Autocomplete use side-by-side workspaces. Batch settings scroll in shorter windows. The default window is now 1120 × 740, with a 960 × 640 minimum.
- **Words Report:** Moved the existing word-pair inspector beside the word table, with a draggable horizontal divider. Both tables resize their columns to use the available width. Updated the selection hint to match the new layout. After rebasing onto the merged v2.7 inspector, retained its single-worker follower lookups, discarded obsolete requests, selection restoration with scroll-to-selection, single follower reload after refresh, and shared overflow-safe weights.
- **`BatchGenerateController.java` / `batch_generate.fxml`:** Added **Starting word (optional)** with an **Automatic** placeholder. Blank or whitespace-only input keeps the existing selection weighted by `start_count`. A supplied word is trimmed and lowercased, checked against the database, and used for every sentence in the batch with either algorithm. Known words can be selected even if their `start_count` is zero. Multiple words, oversized words, and unknown words are rejected. The field is disabled while work runs; Enter starts generation.
- **Single-sentence batch notice (`BatchGenerateController.java`, `batch_generate.fxml`, `app.css`):** Most frequent with a fixed starting word generates and saves only one sentence to avoid duplicate copies. When the requested count is greater than one, a yellow notice enclosed in parentheses appears below the **Generated sentences** heading and explains the reduction; the progress status shows **Batch complete.** The notice is hidden for subsequent batches that do not reduce the count. Yellow shades are defined for both light and dark themes.
- **Batch validation:** Sentence-count and starting-word format/length checks run on the FX thread before the worker and elapsed timer start, with red validation messages. Generation and Add selected to corpus failures also use the error color; starting another valid operation clears the error state. Batch generation still opens one SQL connection and reuses it for starting-word validation/loading, generation lookups, and sentence inserts, retaining its existing partial-save behavior.
- **`MainApp.java` / `fonts/` / `app.css`:** Bundled regular and bold Josefin Sans TrueType fonts with their SIL Open Font License. Fonts load before the interface is created and work offline without a system installation. Applied the family across the app with a 14-pixel base size. Font-loading failures log a warning and fall back to the system font so startup can continue.
- **`MainController.java` / `main.fxml` / `app.css`:** Added a theme toggle in the header and shared light/dark color palettes for pages, panels, tabs, fields, tables, lists, selection, progress, duplicate highlights, and errors. Switching themes preserves the current view and entered text. The toggle offers **Light mode** while dark mode is active and **Dark mode** while light mode is active; its accessibility label follows the same action. Theme selection lasts for the current app session.
- **`samples/SAGT 2024 Special Issue Introduction.txt`:** Added the introduction by Guido Schäfer and Carmine Ventre as an academic sample under CC BY 4.0. Removed author email addresses; source, license, attribution, and modification notes are recorded in `samples/README.md`.
- **Tests and documentation:** Added seven batch regression tests covering optional-word normalization and format/length validation, automatic selection for whitespace-only input, explicit-word generation with both algorithms and one connection, unknown-word rejection, and saving only one sentence when 1000 are requested with Most frequent and a fixed word. Updated README descriptions for optional starting words and the inspector's placement.

### Verification

- After rebasing `06-ui-redesign` onto the merged word-pair inspector PR on `main` and applying the batch review fixes, `mvn -o test` passed all 141 unit tests with zero failures, errors, or skipped tests: the merged v2.7 suite of 134 plus seven batch starting-word and validation tests. The test run after moving the single-sentence notice also passed all 141 tests; the updated batch FXML passed XML validation and `git diff --check` passed. The yellow notice has not yet been visually checked in the running app. Resolved the README conflict by retaining the merged inspector behavior and the redesigned side-by-side layout description. No additional UI changes were required for the inspector review fixes. Running-app checks after this rebase and the MySQL integration suite remain pending.
- Loaded and rendered all six JavaFX screens. Checked the split layouts and bundled Josefin Sans, including bold headings. Rendered every screen in both themes and verified that toggling updates the root theme state without changing entered text. Checked that the app accepts its minimum window size. `git diff --check` passed throughout these changes.
- A contributor screenshot shows a completed 1000-sentence Weighted random batch with a full progress bar and an elapsed time of 12.7 seconds after the redesign. This is one observed run, not a controlled performance comparison, and predates the optional starting-word field.
- The temporary UI preview encountered a macOS JavaFX native error while closing after one successful rendering check. Later previews rendered successfully; that shutdown issue was not investigated further.
- Pending: verify the final toggle wording in the running app and exercise explicit-word generation against MySQL. The MySQL integration suite was not rerun; connection reuse and optional-word behavior were verified through tests with injected database dependencies.

## Version 2.7 — 2026-11-16

**Author:** Aalvee Ahtav

**Checkpoint:** Word-pair inspector in Words Report and public-domain sample texts for application testing, including review fixes.

### Changes

- **`WordsReportController.java` / `words_report.fxml`:** Added a resizable detail panel below the existing word table. Selecting a word loads its followers with imported count, user count, combined weight, and weighted-random selection probability. Probabilities apply when generation continues; sentence-ending decisions are separate. Columns are sortable, initially by weight descending.
- Follower lookups use a single daemon worker with at most one pending lookup. New selections cancel the previous task without interrupting active JDBC work, discard obsolete queued lookups, and ignore outdated results. Loading, empty-selection, no-followers, and database-error states clear previous rows. Refresh followers reloads counts or retries failures.
- Refreshing Words Report restores the selected word when it remains visible, scrolls it into view, and reloads followers once after selection restoration, avoiding the intermediate no-selection state.
- **`Follower.java` / generators:** Centralized combined weight as `Math.max(0L, (long) count + userCount)` so the inspector and both generators use the same overflow-safe, nonnegative weights. Most frequent compares weights as `long`; weighted random uses the shared weight directly.
- **Tests:** Added seven tests since v2.6 covering inspector probabilities, empty/zero-weight results, large combined counts, negative-weight clamping, and generator overflow behavior. The unit suite increases from 127 to 134 tests.
- **`samples/` / `.gitignore`:** Added seven public-domain literary text samples outside Maven resources and removed the `samples/` ignore rule. Removed the three modern academic papers to keep a public-domain-only sample set, and removed Death in the Woods and Other Stories (1933), Spring Came on Forever (1935), and Since Yesterday (1939) because US redistribution rights were not established.
- Corrected sample filenames, including `Untitled.txt` to `Sweeney Todd.txt` and removing misleading “Chapter 1” labels from full books. Removed Gutenberg headers, license boilerplate, and branding footers from the import text. Added `samples/README.md` with source links, publication dates, transcription credits, and cleanup/rights notes.
- **Documentation:** Updated the README for inspector behavior, 134-test coverage, and the recorded `mvn -o clean test` command. Removed `docs/manual-ui-checks.md` and its current README references; pending interface checks, including those from v1.8–v2.0 and the inspector, are summarized in the README's **Still to do** list.

### Verification

- After the review fixes, `mvn -o clean test` passed all 134 unit tests, with zero failures, errors, or skipped tests. `git diff --check` passed. Initial inspector verification also included FXML XML syntax validation.
- Verified that all seven retained sample texts preserve contiguous source content and omit Gutenberg boilerplate.
- The contributor reported testing the running application with the initially added text files and that it worked. The JavaFX app was not rerun after the review fixes; inspector layout, rapid selection changes, empty followers, refresh, and database recovery remain pending.
- The MySQL integration suite was not rerun for this checkpoint.

## Version 2.6 — 2026-11-10

**Author:** Johannes Paulo B. Nicart

**Checkpoint:** Elapsed-time clock on the Import tab and faster word-ID lookup after import upserts.

### Changes

- **`ImportController.java` / `import.fxml`:** Added an `Elapsed: m:ss.t` label (for example, `Elapsed: 0:07.3`) under the import status label. A JavaFX `Timeline` updates it every 100 milliseconds on the FX thread, so the clock keeps running while the import waits on the database. Timing uses `System.nanoTime()` and starts after a file is chosen, so cancelling the file dialog does not start it. `unbind()`, which the success and failure handlers already call, stops the timer and does a final update so the label keeps the finished duration. Each new import resets it. The format matches the Batch Generate tab.
- **`WordDAO.java`:** `upsertCounts` no longer runs one `SELECT word_id ... WHERE text = ?` per word after the upsert. A new package-private `findIdsByText(Connection, List<String>)` resolves IDs in chunks of `LOOKUP_CHUNK_SIZE` with `IN (...)` queries on the caller's connection, so a file with N distinct words needs about N / chunk-size lookups. Words the `IN` query does not return under their exact text (collation-insensitive matches) are looked up individually, so every requested word still gets an ID, and a word with no row still throws `Word missing after saving counts: ...`. An empty list now returns an empty map without preparing statements. The upsert SQL and up-front length validation are unchanged.
- **`FileImporterIT.java`:** Added `largeWordImportResolvesEveryWordId`, which calls `upsertCounts` with 5,000, 10,000, and 20,000 unique words inside a transaction that is rolled back, logs the elapsed time and time per word for each tier, and asserts that every word gets a distinct ID. It never fails on speed. Added `largeWordImportStaysWithinTimeLimit`, an opt-in check that only runs with `-Dbenchmark=true` and asserts a per-word time limit (0.5 ms by default, changed with `-Dbenchmark.maxMsPerWord=<value>`). PR review pointed out that a timing assertion in the integration suite depends on database latency and machine load, so the threshold is no longer part of the default run.
- **Known difference from Batch Generate:** The final time is read when the FX thread handles success or failure, not on the worker thread, because `FileImporter` was not changed. Any FX rendering delay is therefore included in the final duration (typically a few milliseconds).
- **Documentation:** Updated the README Import and Word DAO descriptions, verification status, and to-do list, and added this entry. The unit test count is unchanged at 127; the MySQL integration test count goes from 14 to 16, of which one is the opt-in benchmark and is skipped by default.

### Verification

- All 127 unit tests passed on the PR commit, per the PR review. The MySQL integration suite (including the two new tests) has not been confirmed for this change, and the running JavaFX app was not rechecked. The timer is UI-only and is not covered by the automated tests.
- Pending: run `mvn -o test` and the integration suite, confirm the existing import tests still pass with the chunked lookup, and record the benchmark times logged for each tier, and run `mvn -Pdb-tests verify -Dbenchmark=true` once to check the opt-in limit. A before/after comparison against the per-word lookup has not been measured.
- Pending: in the running app, confirm that the counter updates during an import, freezes at the final value after success, freezes after a failed import (for example, a word over 100 characters), resets when a second file is imported, does not start when the file dialog is cancelled, and formats durations over one minute correctly. Add these checks to `docs/manual-ui-checks.md` if the team tracks them there.

## Version 2.5 — 2026-11-02

**Author:** Arath Brosig

### Changes
- **`Tokenizer.java`:** Added abbreviation-aware sentence boundaries (e.g., "Mr.", "Dr.", "i.e.", "e.g.") and consumed trailing quotes and parentheses. Abbreviation exclusions apply only to periods, so `!` and `?` still end sentences. Em-dashes and en-dashes separate words through the existing punctuation stripping; ellipses end sentences.
- **Original tests:** Added six tokenizer tests covering abbreviations, trailing quotes, em-dashes, ellipses, non-period boundaries after abbreviations, and ambiguous abbreviation prefixes.
- **Post-merge fix (2026-11-03):** Moved deferral of a trailing single-letter `e.` or `i.` from the shared tokenizer into `AutocompleteInput.finishedPart`, alongside numeric-period deferral. Completed imports and saves now normalize `So do I.` to `so / do / i`, regardless of trailing whitespace. Typing a following sentence no longer queues an incorrect `i.` word or saves the previous sentence's pairs twice. Enter confirms deferred sentence ends without adding a second period; typing `e.g.` and `i.e.` still waits until the sentence is complete. Removed the unused dash-preprocessing variable and refreshed tokenizer comments.
- **Regression tests:** Added six tests for completed single-letter words, trailing whitespace, incremental abbreviation typing, single-letter sentence saves followed by another sentence, and Enter/save-once behavior. Updated the existing boundary test to distinguish completed text from incremental typing.

### Verification
- Ran `mvn test`: all 121 unit tests passed.
- Post-merge fix: reproduced five failing assertions with focused regression tests before changing production code. After the fix, `mvn -o clean test` passed all 127 unit tests, with zero failures, errors, or skipped tests; `git diff --check` passed. MySQL integration tests and the running JavaFX app were not rechecked for this follow-up.

## Version 2.4 — 2026-10-31

**Author:** Aalvee Ahtav

**Checkpoint:** Batch Generate connection reuse, progress, elapsed time, and review follow-ups through 2026-11-01.

### Changes

- **`WordDAO.java` / `WordPairDAO.java`:** Added `findByText(Connection, String)` and `getFollowers(Connection, String)` overloads. They close statements and result sets while leaving the caller's connection open. Existing methods open their own connection and delegate, preserving their existing signatures and error handling. `WordPairDAO.using(Connection)` supplies the connection-scoped `WordStatsSource` adapter, keeping lookup exception handling in the DAO. The `findByText(String)` Javadoc describes exact lowercase lookups.
- **`BatchGenerateController.java`:** Starting-word loading, word and follower lookups, and sentence inserts share one connection per batch, addressing repeated connection creation reported in v2.3. Autocommit retains earlier successful saves if a later operation fails. Setup and first-save failures propagate to the task failure handler, showing `Could not generate: …` and preserving the previous batch. Partial failures return confirmed saved rows; a connection-close failure after all requested inserts succeed does not report a failed batch.
- **`BatchGenerateController.java` / `batch_generate.fxml`:** Added a progress bar and a dedicated background `Task`. Progress is indeterminate during setup and updates after each saved sentence with `Saved X of N sentences.` Success and failure handlers release bindings and re-enable controls. Removed initial status/progress assignments immediately replaced by task bindings. Added comments explaining connection ownership, progress, and partial results.
- **Elapsed time:** Added a label displaying minutes, seconds, and tenths (`Elapsed: 0:07.3`). A JavaFX timeline updates it every 100 milliseconds. Timing uses `System.nanoTime()` and includes database setup, generation, and saves. The worker captures completion time so delayed rendering does not inflate the final duration. Success, partial failure, and task failure stop the timer and retain the duration; each valid new batch resets it.
- **Layout:** Fixed the progress bar being compressed into a thin line after adding the timer. The bar keeps a 24-pixel height, and the results list can shrink to leave room for progress and timing controls.
- **Tests:** Added six tests exercising production batch failure and progress logic with injectable database dependencies, and two tests for the scoped DAO source's connection ownership and error translation. Tests require neither MySQL nor a running JavaFX toolkit.
- **Documentation:** Updated README behavior, test counts, and verification status. Updated manual checks for progress, preservation of previous results, before/after timing, and elapsed-counter updates, reset, failure, and minute formatting.

### Verification

- `mvn -o test` after adding the counter: all 115 unit tests passed, with zero failures, errors, or skipped tests, including the eight new regression tests. These tests do not exercise the live JavaFX timer.
- Aalvee reported a 1000-sentence batch taking 2 minutes 33 seconds (153 seconds) before connection reuse and about 7 seconds afterward: approximately 22 times faster, or 95% less elapsed time in this comparison.
- The first after-change screenshot shows Most frequent selected, a full progress bar, and `Generated and saved 1000 sentences.` The screenshot confirms completion; elapsed times are contributor-reported. This is one reported comparison, not a three-run median; baseline algorithm and identical corpus/machine conditions were not independently verified.
- A later screenshot confirms the elapsed counter displaying `Elapsed: 0:01.6` after 1000 sentences were saved, and revealed the compressed progress bar. The layout fix was applied afterward; its appearance has not yet been checked in the running app.
- Batch Generate FXML parses as valid XML after the layout fix; `git diff --check` passed. Unit tests were not rerun for the FXML-only layout fix.
- Pending: verify the restored progress bar and live counter updates, database waits, failure, starting a second batch, and durations over one minute. Also pending: Weighted random, database-interruption recovery and partial results, Add selected to corpus, and the MySQL integration suite.

## Version 2.3 — 2026-10-27

**Author:** Ben Quidlat

**Checkpoint:** Manual interface check findings.

### Changes

- **No code changes.** Records results from running part of `docs/manual-ui-checks.md` in the app.

### Verification

- **Lone dash (Autocomplete):** on v2.0, typing `the cat sat - on the mat.` stored `-` as a word (total/start/end `0/0/0`) and raised `user_count` on `sat → -` and `- → on`. Already fixed on `main` by the v2.0 review follow-up (PR #11, `NON_INTERNAL_HYPHEN`), so no tokenizer change is part of this work. The `-` row stays in the local database, because words are never deleted.
- **Performance finding (Batch Generate, not changed here):** generating 1000 sentences in the running app took several minutes with no progress indicator, so it looked frozen. Cause: each generated word calls `WordPairDAO.getWord` and `getFollowers`, and each call opens and closes its own MySQL connection (about 40 connections per 20-word sentence). Suggested follow-up for the Batch Generate / database owners: generate a batch over one shared connection or add connection pooling, and show progress like the Import tab. The app stayed responsive throughout, confirming the work runs off the JavaFX Application Thread.
- Still open: the remaining items in `docs/manual-ui-checks.md`, for the testing lead's end-to-end pass.

## Version 2.2 — 2026-10-27

**Author:** Ben Quidlat

**Checkpoint:** Interface follow-ups: Generate algorithm box, Import history, manual check list.

### Changes

- **`GenerateController.java`:** Resolved the last Generate TODO. The algorithm box is now a `ComboBox<SentenceGenerator>` holding one `WeightedRandomGenerator` and one `MostFrequentGenerator`, shown through a `StringConverter` that uses `getName()`, so the label in the box is the same one saved in `generated_sentence.algorithm`. The selected generator is used directly instead of matching the `"Most frequent"` string. One `WordPairDAO` is created per controller instead of per click; DAOs open a connection per call and only one generation runs at a time, so reuse is safe. `generate.fxml` is unchanged. Batch Generate still uses the string pattern and was left to its owner.
- **`ImportController.java` / `import.fxml`:** Added an import history table under the progress bar (File, Words, Sentences, Imported) loaded with `FileDAO.findAll()` (verified against MySQL in v2.1) through `Background`, newest first. Corpus additions from Batch Generate appear as `batch-generated` rows. A label shows the import count and total words, or the load error. The history loads at startup, after each successful import, and whenever the tab is opened; a reload requested while one is running runs once it finishes, so the newest rows are not missed.
- **`MainController.java` / `main.fxml`:** The Import tab and its include now have `fx:id`s (`importTab`, `fileImport`) so the history reloads when the tab is selected, like Words Report and Sentence History.
- **`docs/manual-ui-checks.md` (new):** Checklist of interface checks that need the running app: Generate algorithm names, Import history, the four Batch Generate checks pending since v1.8, and the Autocomplete checks pending since v1.9 and v2.0 (100-character word, lone `-`, end-to-end save).
- **Tests:** Added `ImportControllerTest` (3) for the history summary text and 1 `GenerateControllerTest` case for the algorithm list order and displayed names. The unit suite now has 107 tests (103 from v2.1, 4 new).
- **`README.md`:** Documented the algorithm box, Import history, and auto-refresh change; updated the unit test breakdown to 107; noted that the Import tab now uses `FileDAO.findAll`; replaced the import-history to-do with a pointer to the manual check list; added `docs/` to the project layout.

### Verification

- Maven is not installed on this machine, so `mvn test` was not run. Instead, all main and test sources were compiled with `javac --release 21` against the JavaFX 21.0.5, MySQL Connector/J 8.4.0, and JUnit 5.10.2 jars from the local Maven cache, and every `@Test` method was run with a small reflection runner (the cache has no JUnit launcher): 107 passed, 0 failed. Integration tests (`*IT`) were not compiled or run.
- Loaded `main.fxml` off-screen against the local MySQL database (read-only; no pending Autocomplete file was present). The Import history showed every `source_file` row (`5 imports, 8246 words in total` on the last run, after the manual testing below added imports), and the Generate algorithm box had 2 items with `Weighted random` selected and displayed.
- Reviewed the Batch Generate and Autocomplete code paths behind the pending v1.8 and v1.9 checks; no defects found by reading.
- Pending: every item in `docs/manual-ui-checks.md`, done by clicking through the running app. `mvn test` on a machine with Maven.

## Version 2.1 — 2026-10-27

**Author:** Paulo Nicart

**Checkpoint:** `FileDAO.findAll` connection overload and MySQL integration verification.

### Changes

- **`FileDAO.java`:** Added a `findAll(Connection)` overload that queries `source_file` ordered newest first (`ORDER BY imported_at DESC, file_id DESC`), maps rows with `mapRow(ResultSet)`, leaves the caller-owned connection open, and wraps SQL errors in `DataAccessException`. The existing no-argument `findAll()` now opens its own connection via `Database.getConnection()` and delegates to `findAll(Connection)`, allowing isolated integration tests to verify the query without application credentials.
- **`FileImporterIT.java`:** Added `fileFindAllReturnsMappedRecordsNewestFirstOnCallerConnection` (bringing the integration suite from 13 to 14 MySQL integration tests) and a `setImportedAt` test helper. Verifies that `FileDAO.findAll(Connection)`:
  - Returns an empty list on an empty `source_file` table and leaves the caller's connection open.
  - Returns mapped `SourceFile` records (`file_id`, `filename`, `word_count`, `sentence_count`, and database-default `imported_at`) newest first after both a file import (`repeat-check.txt`) and a `CorpusService.addToCorpus` import (`batch-generated`).
  - Orders rows by `imported_at DESC, file_id DESC` under controlled timestamps, using `file_id DESC` to break ties when `imported_at` timestamps are identical even when inserted out of timestamp order.
- **`README.md` / `changelog.md`:** Updated the MySQL integration test count from 13 to 14, documented the `FileDAO.findAll(Connection)` overload and integration check, and marked `FileDAO.findAll` as verified against MySQL.

### Verification

- Ran `mvn clean test` and `mvn -Pdb-tests verify` against the isolated `sentencebuilder_test` MySQL database: all 103 unit tests and 14 MySQL integration tests passed, with zero failures, errors, or skipped tests.
- `git diff --check`: passes with no whitespace or formatting issues.
- Remaining work: remaining Tokenizer edge cases (abbreviations, em-dashes, quotes after periods, broader number formats, ellipses); no UI tab calls `FileDAO.findAll` yet (only needed if an import-history view is added).

## Version 2.0 — 2026-10-27

**Author:** Arath Brosig

### Changes
- **'AutocompleteController.java':** Integrated the new 'AutocompleteSaves' and 'ExecutorService' background threading achitecture to handle predictive suggestion and database writes safely. Resolved task-identity crashes and self-looping bigram pairs by utilizing state-tracking variables ('lookupGeneration') and 'PauseTransition' for debounced typing delays.
- **'Tokenizer.java':** Refind regular expressions ('SENTENCE_END' and 'STRIP') to preserve intra-word punctuation. Contractions (e.g., "don't"), hyphenated compounds (e.g., "state-of-the-art"), and decimal numbers (e.g., "1.8") now remain intact as single tokens, while trailing punctuation is correctly stripped.
- **Review follow-up:** Restricted decimal exceptions to periods, so `!` and `?` between digits still end sentences. Removed standalone and trailing hyphens while keeping hyphenated compounds. Shared the tokenizer's sentence-boundary lookup with Autocomplete, so decimal points neither split suggestion contexts nor save incomplete numeric prefixes. A trailing period after a digit waits for a following character or Enter to confirm the sentence end.

### Verification

- **Tokenizer Tests:** Added 5 new edge-case tests to 'TokenizerTest.java' (trailing punctuation, contractions, hyphens, multiple spaces, alphanumeric boundaries) and assertions with the tokenizer's lowercase list output. Ran 'mvn test' and verified all unit tests pass.
- **Review follow-up verification:** Added 8 regression tests covering numeric sentence boundaries, hyphen cleanup, repeated periods, decimal suggestion contexts, pasted decimals, deferred numeric periods, and typing a decimal before saving with Enter. `mvn -o clean test` passes all 103 unit tests. MySQL integration tests and the running JavaFX app were not rechecked for this follow-up.
- Pending verification: End-to-end testing of the Autocomplete tab in teh running JavaFX application, ensuring database inserts and UI updates trigger correctly without race conditions.

## Version 1.9 — 2026-10-27

**Author:** Tien Phan

**Checkpoint:** Autocomplete tab.

### Changes

- **`AutocompleteController.java` / `autocomplete.fxml`:** Replaced the placeholder.
  - *Suggestions:* shows the top 5 followers of the last word typed, ordered by `count + user_count`, with both counts (for example `cat (imported 3 · typed 2)`), so `user_count` is visible in the app. Suggestions appear as soon as the typed word has followers, without waiting for a space, so deleting the space after a word changes nothing. Lookups run after a 150 ms typing pause; when the word changes the list is cleared at once, older lookups are ignored, and a failed lookup is retried on the next edit. Clicking a suggestion (or Enter on it) adds it after the last word.
  - *Saving:* a sentence is saved when it ends with `.`, `!`, or `?`; Enter adds a period and keeps the text visible, so typing afterwards starts a new sentence. Saving uses the text at that moment, so typos corrected before the sentence ends are never stored (words are never deleted), and picked words are counted once. The status label shows "Saving…", "Saved…", "This sentence was already saved.", or the failure (as a count when more than 3 sentences).
  - *Failed saves:* failed sentences are retried in their own transaction, never blocking new ones: automatically every 10 seconds for up to 3 failed attempts, and whenever Enter is pressed. Clearing the field keeps them.
- **`AutocompleteInput.java` (new):** JavaFX-free text rules: which word the suggestions belong to, when an edit ends a sentence, which sentences are new, how Enter ends a sentence, and how a suggestion is inserted. Words are normalized with the importer's `Tokenizer`.
- **`AutocompleteSaves.java` (new):** JavaFX-free record of handled sentences, compared by their words with repeats counted, so `.`, `!`, `?`, and Enter share one rule: deleting, changing, or retyping an end mark, or editing another sentence, never saves an unchanged sentence twice. A sentence that continues a saved one (Enter, then the period deleted and more typed) saves only its new pairs, and a shortened one saves nothing; any other edit, or the same sentence typed again, counts as new. Also holds the retry list and limit, and rejects sentences with a word over 100 characters up front so they cannot block retries. Thread-safe, since the save thread reports results.
- **`PendingSentences.java` (new):** keeps sentences not yet confirmed as saved in `autocomplete-pending.txt` in the working directory (git-ignored; atomic write; deleted when empty). The save thread rewrites it before and after every attempt, including first attempts, and reads it on start to retry those sentences; on close the app waits up to 5 seconds for a running save. So closing the app neither loses a sentence nor retries a committed one. Only a hard crash between a commit and the next file write can still cause one repeat.
- **`AutocompleteService.java` (new):** `recordSentences` saves in one transaction: `insertIfAbsent` adds unknown words with zero counts, then `incrementUserCount` adds 1 to `user_count` for each pair of neighboring words. Pairs continue across commas but never cross a sentence end, matching imported pairs; imported counts are never changed. Validates word length before connecting and rolls back on failure. A close failure after a successful commit is not reported, so a retry never counts a sentence twice. Takes an injectable connection factory like `CorpusService`.
- **`WordDAO.java` / `WordPairDAO.java`:** Added `insertIfAbsent(Connection, String)` and `incrementUserCount(Connection, int, int)` overloads that use the caller's connection and leave it open; the existing methods delegate to them. Fixed the indentation of `insertIfAbsent`.
- **`Background.java`:** Added a `run(Executor, …)` overload so ordered work (Autocomplete saves and pending-file writes) uses the same task helper as other background work.
- **Tests:** Added `AutocompleteInputTest` (10), `AutocompleteSavesTest` (20), `PendingSentencesTest` (4), `AutocompleteServiceValidationTest` (2), and `AutocompleteServiceTransactionTest` (2), bringing the unit suite from 52 to 90 tests. Added 2 MySQL integration tests to `FileImporterIT` through the production service: new words get zero counts, `user_count` rises for new and existing pairs, imported counts are unchanged, no pair crosses a sentence end, and a failure after inserting a new word rolls it back (13 integration tests in total).
- **PR review:** the review found that edited text could save a sentence twice, failed saves were treated as completed, and suggestions could belong to a deleted word; these are fixed by the behavior above, with a unit test for each scenario.
- **Sentence-tracking follow-up:** Track each current sentence occurrence separately from its saved or queued prefix. Extending a saved sentence no longer leaves an old version that suppresses a newly typed repetition. Rejected text is remembered without marking its words as saved, so removing an oversized word saves the corrected sentence. Five regression tests cover both fixes, rejected continuations, shortening and re-extending a saved sentence, and multiple shortened occurrences.
- **`README.md` / `.gitignore`:** Documented the Autocomplete tab, test counts, integration checks, verification status, and project layout; removed Autocomplete from the remaining work; ignored the pending-sentence file.

### Verification

- Before the sentence-tracking follow-up, `mvn -Pdb-tests verify` against the isolated test database: all 85 unit tests and 13 MySQL integration tests passed, with zero failures, errors, or skipped tests.
- Sentence-tracking follow-up: reproduced both reported bugs with failing regression tests, then ran `mvn -o test`: all 90 unit tests passed, with zero failures, errors, or skipped tests. MySQL integration tests and the running JavaFX app were not rechecked for this follow-up.
- Manually checked an earlier version of the tab (before the PR review fixes; Enter then cleared the field) in the running app against MySQL, after importing `Puppies chase balls. Puppies chase cats. Puppies love balls.`:
  - Suggestions appeared after a space and a comma with imported/typed counts, ordered by weight, and typed counts rose after each saved sentence. Picked suggestions replaced the partly typed word and were counted once.
  - A corrected typo (`chsae`) was never stored, clearing the field saved nothing, and retyping a deleted period did not save twice. This check found a misleading "Sentence saved" message, which was fixed and rechecked.
  - SQL confirmed `puppies→chase` 2/3, `puppies→love` 1/3, `chase→balls` 1/2, `chase→cats` 1/1, `love→balls` 1/1, and the typed-only pairs `love→cats` 0/1 and `love→frisbees` 0/1; imported word counts were unchanged, and `frisbees` was added with 0/0/0.
- Manually rechecked the final version in the running app against MySQL with the same data; everything behaved as expected:
  - Typing `puppies` showed its followers without a space; deleting the space after a word kept the same suggestions; clicking a suggestion added it after the last word.
  - Enter turned `puppies love cats` into `puppies love cats.` and saved it; Enter on an already finished sentence, or changing `!` to `.` with Enter, showed "This sentence was already saved." in the status label (this check found that message in the wrong label, which was fixed and rechecked).
  - After Enter, deleting the period and typing ` and dogs.` saved only `"cats and dogs"`, so `love→cats` rose once, not twice.
  - With MySQL stopped, a sentence waited and automatic retries stopped after 3 attempts; after restarting MySQL, Enter saved it once. Closing the app with a sentence waiting left `autocomplete-pending.txt`; reopening with MySQL running saved it and deleted the file.
- Not checked manually: a word over 100 characters (covered by unit tests).

## Version 1.8 — 2026-10-25

**Author:** Aalvee Ahtav

**Checkpoint:** Batch Generate, saving generated results, adding selected sentences to the corpus, and typed word-count records.

### Changes

- **`WordDAO.java`:** Added `findStartingWords()` to load words with `start_count > 0`, ordered by text. Added a connection-taking overload so isolated integration tests exercise the same query without application credentials; the existing application-facing method opens and closes its own connection.
- **`StartingWordPicker.java` (new):** Chooses starting words randomly, weighted by `start_count`. Zero-count words receive no tickets, an empty eligible set raises a readable import-first error, and a `long` total supports combined weights above `Integer.MAX_VALUE`.
- **`BatchGenerateController.java`:** Replaced the placeholder with background generation and saving for 1–1000 sentences using Weighted random or Most frequent. Both algorithms use weighted random starting words and the generator's default 20-word limit. One autocommit connection is reused for sentence inserts, preserving partial saves without opening a new save connection per sentence. Empty starting-word results raise an import-first error through the task failure handler before the generation loop. Each sentence is saved with its start word and algorithm; list items retain the saved model and database ID. Successfully saved results remain visible with a partial-success message if a later generation or insert fails.
- **Batch controls and selection:** Validates the editable count spinner's text directly, uses a lenient converter, and disables controls while work runs. Supports multiple selection and enables **Add selected to corpus** only when the selection contains a sentence not already marked as added in the current list. Successful additions show `[Added to corpus]`; later additions skip those rows. Different generated rows with identical sentence text remain separate results.
- **`batch_generate.fxml`:** Added the Generate button ID and status label required by the controller, and renamed the corpus button to **Add selected to corpus**.
- **`FileImporter.java` / `TextImporter.java`:** Extracted JavaFX-independent counting, validation, text import, and shared `saveCounts()` persistence into `TextImporter`. The file task delegates persistence and its public `importText(Connection, String, String)` entry point to this shared importer; corpus feedback uses it directly without constructing a task or placeholder path. One `Map<String, WordCounts>` groups mutable total/start/end counters, and `toWordCounts()` produces immutable snapshots for persistence. Distinct-word reporting and validation use the combined map. Text imports reject wordless input with `InvalidImportException`, retain v1.7's word-length checks, and leave transaction ownership with the caller. Ordinary file imports retain their transaction and validation before the save-phase message. Comments explain lookups, counters, snapshots, and single-word sentence boundaries.
- **`CorpusService.java` (new):** Moved the complete Add selected transaction out of the controller into a non-UI service with an injectable connection factory. Both the controller and integration tests call `addToCorpus`. Selected sentence text is imported with source name `batch-generated`. Counts, pair statistics, the source record, and `added_to_corpus` flags commit together on one connection; SQL/runtime errors roll back the transaction. Visible flags change only after commit succeeds. Corpus additions increase the existing word statistics shown in Words Report; they do not create a separate added-words list.
- **`SentenceDAO.java`:** Added `markAddedToCorpus(Connection, List<Integer>)` for the shared import transaction and `insert(Connection, GeneratedSentence)` for isolated persistence checks. Both leave the supplied connection open and do not commit. Existing convenience methods delegate through their own connections.
- **Unit tests:** Added `StartingWordPickerTest` (4 tests) for exact ticket boundaries at weights 3/1, zero-count exclusion, empty input, and totals above the integer range; added `BatchGenerateControllerTest` (2 tests) for valid/invalid count text. Extended `FileImporterValidationTest` with 2 tests for oversized and wordless text rejected before using a connection. Together with the 2 word-count tests below, the suite now contains 52 unit tests, up from 42 in v1.7.
- **`FileImporterIT.java`:** Added 6 MySQL integration tests, bringing the suite to 11. The commit and rollback tests call the production `CorpusService` with injected DAO failures instead of copying the controller transaction. New coverage checks eligible starting words, generated IDs and saved sentence fields for both algorithm labels, text-import counts/pairs/source metadata, atomic count-and-flag commit, rollback after text import, and rollback after flags are marked. Fresh connections verify committed state and complete rollback snapshots; unselected sentences remain unmarked. All tests retain the dedicated test-user/database guards and never use application settings.
- Added code comments explaining weighted tickets, connection ownership, selection snapshots, partial batch results, and transaction boundaries.
- **`ImportedWordCounts.java` (new) / `WordDAO.java`:** Added an immutable record containing word text and total/start/end counts. `upsertCounts` now accepts `List<ImportedWordCounts>` instead of three separate maps, keeping each word's related data together in a typed DAO input. Full-batch word-length validation still runs before database writes, and the returned word-to-ID map remains a lookup for resolving pairs.
- **Word-count tests:** Updated `WordDAOValidationTest` for the object-based input and added 2 `FileImporterStatsTest` cases covering aggregated totals, zero boundary counts, empty input, repeated words, single-word sentences, and snapshots remaining unchanged after further counting. The unit suite now contains 52 tests.

- **`README.md`:** Updated implemented features, the 52-test unit breakdown, all 11 integration checks, shared typed counting, project layout, and verified DAO coverage. Removed completed Batch Generate work from the remaining-work table and made Autocomplete the next checkpoint.

### Verification

- **PR review verification:** Ran `mvn -Pdb-tests verify` after the word-count refactor and service extraction: all 52 unit tests and 11 MySQL integration tests passed, with zero failures, errors, or skipped tests. The integration suite uses the guarded disposable test database and exercises the actual corpus service's commit, SQL-failure rollback, and runtime-failure rollback paths.
- **Running application:** Contributor screenshots show 10 generated and saved sentences for each algorithm. Sentence History displays the batch results with their algorithm labels, newest-first ordering, duplicate counts, and highlighted repeated sentences. The Add selected button is disabled when nothing is selected.
- **Corpus addition walkthrough:** After following the selection/addition and Words Report walkthrough, the contributor confirmed it works. The walkthrough checks the success message and `[Added to corpus]` marker, then verifies that adding one `Zorvex talvex.` result increases `zorvex` total/start counts and `talvex` total/end counts by one.
- `git diff --check`: passes.
- **Remaining manual checks:** Invalid count input, database failure messages/control recovery, partial generation failure, and preventing another addition of an already-marked result have not been explicitly confirmed in the running app. Automated coverage tests count parsing and database transactions, but does not drive these JavaFX interactions.
- **Next checkpoint:** Autocomplete. Tokenizer edge cases and DAO methods outside this checkpoint remain separate work.

## Version 1.7 — 2026-10-20

**Author:** Aalvee Ahtav

**Updated:** 2026-10-21 — Automated import verification and word-length handling.

### Changes

- **`WordPairDAO.java`:** Changed `upsertCounts` to accept a `List<WordPair>` instead of nested word-count maps and a word-ID map. The batch insert now reads IDs and counts directly from the existing model objects, giving the DAO a typed record interface.
- **`FileImporter.java`:** Added `Stats.toWordPairs` to resolve database IDs and convert aggregated counts into `WordPair` objects after saving words. Missing IDs still raise `SQLException` within the import transaction. Maps remain internal lookup tables for counting and ID resolution.
- Added code comments explaining the conversion, the counting lookup table, and the DAO batch loop. Imported counts continue to leave database `user_count` values unchanged.
- **`FileImporter.java`:** Added a 100-character limit for normalized words, measured in Unicode code points to match `word.text VARCHAR(100)`. The importer validates every distinct word before opening a database connection and rejects the entire import with a shortened word preview and an explicit "No data was imported" message. It never truncates oversized words.
- Added a package-private connection factory constructor and package access to `writeToDatabase` so tests can exercise the same validation and transaction code as the UI without starting JavaFX. The existing public constructor continues to use `Database.getConnection`. Comments explain character counting, connection ownership, and rollback.
- **`FileImporterStatsTest.java` (5 tests):** Covers resolved pair IDs and aggregated counts, multiple destinations, zero imported `userCount`, empty statistics, single-word sentences, and missing source/destination IDs.
- **`FileImporterValidationTest.java` (3 tests):** Covers acceptance at 100 characters, supplementary Unicode character counting at 100/101 characters, and rejection of a mixed valid/oversized import before a connection opens.
- **`FileImporterIT.java` (5 tests):** Adds real MySQL checks for repeated imports, SQL/runtime rollback, successful 100-character imports, and unchanged stored rows after oversized input. Repeated imports preserve word IDs, `first_seen`, and an existing `user_count = 7`, while doubling imported counts and creating separate file records. Rollback failures are injected only through a test `FileDAO`, after all writes and before commit; fresh connections compare all four tables, including IDs and timestamps.
- **Isolated MySQL fixtures:** Added `db-test.properties.example`, ignored local `db-test.properties`, and table-only `src/test/resources/schema-test.sql`. Tests require the dedicated `sentencebuilder_test` username and check the selected database on every connection before schema creation, writes, or cleanup. Test tables are cleared before and after each test; tests never fall back to application settings.
- **`pom.xml`:** Added the opt-in `db-tests` profile using Maven Failsafe. `mvn test` remains database-free; `mvn -Pdb-tests verify` adds integration tests and fails when test configuration or MySQL is unavailable.
- **`README.md`:** Added step-by-step test database/user setup, credential configuration, test commands, cleanup behavior, report locations, and the running-app oversized-word check; updated implemented behavior and automated-test coverage.

- **PR review follow-up (2026-10-21):** `FileImporter.call()` now validates immediately after counting, before displaying "Saving to database..."; validation remains at the `writeToDatabase` entry point as well.
- Moved the shared 100-character limit and Unicode-aware check to `Word.MAX_WORD_LENGTH` / `Word.validateTextLength`. Direct `WordDAO.insertIfAbsent`, batch `upsertCounts`, and `update` calls now reject oversized text before preparing writes, covering future Autocomplete usage too.
- Added `InvalidImportException` to distinguish invalid import input from SQL failures and unrelated runtime errors while preserving the clear no-data-imported message and original validation cause.
- Integration tests now drop and recreate the four guarded test tables in `@BeforeAll`, applying changed fixture definitions instead of silently retaining stale tables. The README explains this lifecycle and the need to keep the test schema aligned with the application schema.
- Added `WordTest` and `WordDAOValidationTest` (6 unit tests) for shared boundary/Unicode rules and rejection at direct DAO write entry points; updated importer tests to require `InvalidImportException`.
- Corrected the contributor marker in `pom.xml` from Java-style text to an XML comment so Maven can parse the build file.

### Verification

- **PR review follow-up:** `mvn test` passes all 42 unit tests, and `mvn -Pdb-tests verify` passes all 42 unit tests plus 5 MySQL integration tests, with no failures, errors, or skipped tests. The updated integration run rebuilds the isolated test tables before testing imports. `git diff --check` passes.
- **Repository Git identity:** Set the local commit name/email to the contributor's confirmed values and verified with `git var GIT_AUTHOR_IDENT`. This applies to future commits; the existing PR commit has not been amended or rewritten.
- **Original refactor baseline:** `mvn clean test` compiled main/test sources under Java 21 and passed the 28 pre-existing unit tests.
- **Automated import checkpoint:** Maven test reports show all 36 unit tests passing (including the 8 new import tests) and all 5 MySQL integration tests passing, with no failures, errors, or skipped tests. The integration suite was verified against isolated MySQL 8.4.11; the contributor subsequently configured the local test database and ran the checkpoint.
- **Contributor walkthrough completed (2026-10-21):** Aalvee Ahtav confirmed reviewing the conversion tests and import validation, running `mvn -Dtest=FileImporterStatsTest test`, creating the isolated MySQL database/user, configuring the ignored `db-test.properties`, running `mvn clean test`, `mvn -Pdb-tests verify`, and `git diff --check`, and launching the app with `mvn javafx:run` to verify the oversized-word error. This completes all six documented setup and verification steps locally.
- **Running-app oversized-word check (2026-10-21):** The contributor supplied a screenshot showing rejection of a 101-character word with the 100-character-limit message, a shortened preview, and "No data was imported." The Choose file button is enabled again. Unchanged database contents are verified separately by the integration test snapshots; the screenshot confirms the visible error handling.
- `git diff --check`: passes.
- **Manual MySQL import verification after the refactor:** Started with empty application tables and reset ID counters. Imported `repeat-check.txt` containing `Zorvex miplex. Zorvex talvex.` twice. The first import saved three words and two pairs; after the second, word IDs remained `miplex = 2`, `talvex = 1`, and `zorvex = 3`. Total/start/end counts doubled to `2/0/2`, `2/0/2`, and `4/4/0`, respectively. Both pairs (`zorvex → miplex` and `zorvex → talvex`) had count `2` and `user_count = 0`, with no duplicate rows. Two separate `source_file` records each reported 4 words and 2 sentences.
- **Manual rollback verification after the refactor:** Used `rollback-check.txt` containing `Zorvex miplex. Rollbackzor rollbackmip.` and a temporary filename-specific `SQLException` after `fileDAO.insert` but before commit. Post-failure MySQL queries showed the original three words and two pairs with unchanged counts, no new test words or pairs, and only the two successful import records. The temporary failure block was removed afterward.
- **Words Report regression review:** The contributor confirmed automatic loading, case-insensitive filtering (`ZOR`), column sorting, and editing worked. Changed `miplex` total count from 2 to 3; the value survived Refresh and an application restart. Negative (`-1`), nonnumeric (`abc`), and total-below-end-count (`1`) edits were rejected. Restored the total to 2; the displayed statistics matched MySQL.
- **Generate and Sentence History review:** Both Most frequent and Weighted random generated `Zorvex talvex.` from `zorvex`. History showed the newest result first, the matching algorithm labels, and both repeated-sentence rows highlighted with Times = 2 across algorithms. Max words = 1 produced `Zorvex.` with Weighted random.
- **Longer generation limits:** Imported `length-check.txt`, a single 52-word sentence with unique tokens from `xaa` through `xaz`, then `xba` through `xbz`. The application reported 52 words, 1 sentence, and 52 distinct words. Both algorithms produced `Xaa xab xac.` at Max words = 3 and exactly 50 words ending in `xbx.` at Max words = 50, excluding `xby` and `xbz`.
- The earlier manual application/MySQL checks above cover the running-app generation-length and duplicate-highlighting checks left pending in v1.6. The new automated import tests now cover `Stats.toWordPairs`, the import DAO writes, transaction rollback, and word-length boundaries.
- **Checkpoint complete:** Automated conversion/import verification, isolated test database configuration and documentation, and oversized-word rejection are covered. Stop here before Autocomplete or Batch Generate; DAO methods outside the import path still need their own MySQL verification.

## Version 1.6 — 2026-10-20

**Author:** Ben Quidlat

**Checkpoint:** Words Report and Sentence History tabs implemented on top of the v1.5 DAO methods; Generate tab gets a Max words setting.

### Changes

- **`ui/Background.java` (new):** Small helper that runs a DAO call in a `javafx.concurrent.Task` on a daemon thread and delivers success/failure callbacks on the FX thread. `describe(Throwable)` turns a failure into a readable message that includes the root cause (e.g. "Could not load words (db.properties not found ...)").
- **`WordsReportController.java` / `words_report.fxml`:** Loads `WordDAO.findAll()` when the tab is opened and on Refresh. Words sit in a `FilteredList` → `SortedList` bound to the table's sort order, so the filter and sort survive a refresh. Filter is a case-insensitive substring match. Count, Start count, and End count are editable (`TextFieldTableCell` with a lenient integer converter); edits are validated (no negatives, start/end ≤ total, whole numbers only) and saved with `WordDAO.update` in a background task. A failed save reverts the cell and shows the error. Only one save per word runs at a time: further edits to a word whose save is still running are rejected with a message, and the background task saves a snapshot copy of the `Word`, so an older save can't finish last or undo a newer edit (review fix). The Word column is read-only to avoid UNIQUE-key collisions. Added a status label (word count / "N of M match the filter" / save results).
- **`SentenceHistoryController.java` / `sentence_history.fxml`:** Loads `SentenceDAO.findAll()` (newest first) when the tab is opened and on Refresh. Columns wired with `fx:id`s; added a **Times** column showing how often each sentence was generated. A row factory adds the `duplicate` style class to sentences that occur more than once; status label summarizes the count.
- **`MainController.java` (new) / `main.fxml`:** `main.fxml` now has a controller. It listens for the Words Report and Sentence History tabs being selected and calls their `refresh()`, so both tabs show the latest imports and generated sentences without pressing Refresh. The tabs no longer load at startup (only when opened). `refresh()` does nothing if a load is already running.
- **`generate.fxml` / `GenerateController.java`:** Added an editable **Max words** spinner (1–100, default `SentenceGenerator.DEFAULT_MAX_WORDS` = 20); `onGenerate()` now calls `generate(startWord, maxWords)`. The typed text is validated when Generate runs, because an editable spinner does not commit typed text until Enter or focus loss and Enter in the start-word field skips both. Invalid text shows "Max words must be a whole number from 1 to 100." and does not start a Task. A lenient converter keeps the previous value instead of throwing on text like "abc".
- **`ui/app.css` (new):** `duplicate` row highlight, with selection colors preserved.
- **Tests (new):** `WordsReportControllerTest` (6) for filtering, count validation, and the integer converter; `SentenceHistoryControllerTest` (4) for duplicate counting and the summary text; `GenerateControllerTest` (3) for the Max words parsing rules.
- **`README.md`:** Updated implemented / still-to-do lists. Removed stray Markdown escapes inside code (`sentencebuilder.\*` in both `GRANT` examples, `ui/\*.fxml`, `first\_seen`, `utf8mb4\_bin`) so copied commands work (review fix).
- **`.gitignore`:** Added `samples/` so local test texts are not committed.

### Verification

- Main and test sources compile with `javac --release 21`; all 28 unit tests pass (Maven was not available on the dev machine, so tests were run with a reflection-based runner over the same classes).
- Headless JavaFX smoke test (no database configured): both FXML files and `main.fxml` load; load failures show the `db.properties` message and re-enable Refresh; default sort is alphabetical and column sort works; filter "CAT" shows `cat`, `concatenate`; invalid and non-numeric edits are rejected without saving; a valid edit whose save fails is reverted; duplicate rows receive the `duplicate` class and the Times column shows the right counts.
- Ran the app against a local MySQL 8.0.43 server with all six tabs visible. Imported a 2,058-word original sample text (`the-storm-keeper.txt`, not committed); the Import tab reported "Imported 2058 words in 190 sentences (529 distinct)". Checked in MySQL: 529 rows in `word` with `total_count` summing to 2,058, start and end counts each summing to 190, 1,351 rows in `word_pair`, and one `source_file` row.
- Words Report with that data: Refresh loads the words in alphabetical order, and spot-checked counts match MySQL (e.g. `his` total 48, start 21).
- Words Report filter narrows the table and updates the status line; a count edit shows "Saved" and the new value is still there after restarting the app and refreshing.
- Auto-refresh (read-only headless check against the local MySQL): neither tab loads at startup; selecting Words Report showed "529 words" and selecting Sentence History showed "32 sentences, 5 generated more than once (highlighted)", including sentences generated in the app after the tabs were built.
- Max words (headless check): `generate.fxml` loads, the spinner starts at 20, committing "abc" or "500" keeps 20, committing "35" sets 35.
- **Pending:** in the running app, generate with Max words set low (e.g. 3) and high (e.g. 50) and confirm sentence length; confirm Sentence History duplicate highlighting in the running app (test rows with repeated sentences are in the local DB; the Generate tab is now on this branch after merging main); run `mvn test`.

## Version 1.5 — 2026-10-20

**Author:** Paulo Nicart

**Checkpoint:** Completed remaining DAO persistence and query methods across `WordDAO`, `WordPairDAO`, `FileDAO`, and `SentenceDAO`.

### Changes

- **`WordDAO.java`:** Implemented the three remaining stubbed methods using `PreparedStatement` and `try-with-resources`, wrapping SQL failures in `DataAccessException`:
  - `findAll()`: Loads all rows from `word` ordered alphabetically (`ORDER BY text ASC`) and maps each row using the existing `mapRow()` helper for the Words Report tab.
  - `insertIfAbsent(String text)`: Inserts a new word with default zero counts if it does not already exist using MySQL 8 row-alias syntax (`INSERT INTO word (text) VALUES (?) AS incoming ON DUPLICATE KEY UPDATE text = word.text`), leaving existing word counts and `first_seen` timestamps untouched, then queries and returns its `word_id` for the Autocomplete tab.
  - `update(Word word)`: Updates `text`, `total_count`, `start_count`, and `end_count` for an existing word by `word_id` to support inline edits in the Words Report tab without deleting rows.
- **`WordPairDAO.java`:** Implemented `incrementUserCount(int fromWordId, int toWordId)`. Inserts a new pair with `count = 0` and `user_count = 1` or increments `user_count` by 1 on conflict using `AS incoming ON DUPLICATE KEY UPDATE user_count = word_pair.user_count + 1`, throwing `DataAccessException` on SQL failure.
- **`FileDAO.java`:** Implemented `findAll()` and a private `mapRow(ResultSet)` helper to query all records from `source_file` ordered newest first (`ORDER BY imported_at DESC, file_id DESC`), converting `imported_at` timestamps to `LocalDateTime`.
- **`SentenceDAO.java`:** Implemented the remaining read and batch-update methods:
  - `findAll()` and a private `mapRow(ResultSet)` helper: Queries all rows from `generated_sentence` ordered newest first with an ID tie-breaker (`ORDER BY created_at DESC, id DESC`) for the Sentence History tab.
  - `markAddedToCorpus(List<Integer> ids)`: Safely handles null or empty lists as a no-op, otherwise executes a batched `PreparedStatement` (`UPDATE generated_sentence SET added_to_corpus = TRUE WHERE id = ?`) for the Batch Generate tab.
- **`changelog.md`:** Recorded these changes (originally numbered 1.4 on the `implement-dao-methods` branch; renumbered to 1.5 when merged with Tien Phan's 1.4) and updated the current version header.

### Verification

- Ran `mvn clean compile` and `mvn test` to verify all modified DAO classes compile cleanly under Java 21 and all existing unit tests continue to pass.
- Pending verification: End-to-end MySQL query and mutation checks for these DAO methods once wired into the Words Report, Sentence History, Autocomplete, and Batch Generate UI controllers.

## Version 1.4 — 2026-10-19

**Author:** Tien Phan

**Checkpoint:** Wire Generate tab to generators and SentenceDAO.

### Changes

- **`GenerateController.java`:** Implemented `onGenerate()`. Validates and lowercases the start word on the UI thread, selects Weighted random or Most frequent, then runs word lookup, generation, and `SentenceDAO.insert` inside a background `Task`. Shows the sentence or error message and re-enables the button in `setOnSucceeded` / `setOnFailed`.
- **`generate.fxml`:** Added `onAction="#onGenerate"` on the start-word field so Enter also generates.
- **`README.md`:** Updated the status note and "What works vs. what's stubbed": import persistence, `MostFrequentGenerator`, and the Generate tab are now listed as working; remaining work is grouped by tab with the DAO methods each needs; suggested order refreshed.
- **`MostFrequentGenerator.java`:** Replaced the outdated "STUB" Javadoc and leftover TODO with a description of the implemented loop-avoidance rule. No behavior change.
- **`changelog.md`:** Added this checkpoint entry.

### Verification

- `mvn clean test`: all 15 unit tests pass (Tokenizer 8, WeightedRandomGenerator 6, MostFrequentGenerator 1).
- Blank start word shows "Please enter a starting word." and does not start a Task.
- Unknown word (not in DB) shows `Could not generate: "…" isn't in the database yet…` and re-enables Generate.
- Known word with Weighted random produces a capitalized sentence ending in `.`, displays it, and inserts a `generated_sentence` row.
- Known word with Most frequent does the same with that algorithm name stored.
- Generate stays disabled while "Generating…" is shown and is re-enabled after success or failure (no stuck button after an error).
-- Imported a local test file containing `Zibble frump wobbles. Zibble frump wobbles. Zibble frump hops. Zibble plonk naps.` (made-up words so existing data can't affect results).
- Most frequent from `zibble` produced `Zibble frump wobbles.` on every click; Weighted random produced all three expected sentences (`… wobbles.`, `… hops.`, `Zibble plonk naps.`).
- `generated_sentence` rows matched each successful click with lowercase `start_word` and the correct `algorithm`; no rows were saved for blank or unknown start words.

## Version 1.3 — 2026-10-19

**Author:** Arath Brosig

**Checkpoint:** Implemented MostFrequentGenerator loop avoidance

### Changes

- **`MostFrequentGenerator.java`:** Implemented the most-frequent algorithm logic. Added consecutive bigram loop-avoidance to prevent infinite recursion during sentence generation by checking candidate pairs against `sentenceSoFar`.
- **`changelog.md`:** Added this history, contributor attribution, an entry template, and the team's version-increment rules.

### Verification

- Added and ran `MostFrequentGeneratorTest.java` utilizing an in-memory `WordStatsSource` fake. Confirmed the loop avoidance logic successfully terminated an artificial infinte bigram loop ("hello"->"world"->"hello") before reaching the maximum word limit.
- Next task: Integrate generators with the real database (WordPairDAO) or wire them into the JavaFX UI controller. Pending tasks are not implemented in this checkpoint.

## Version 1.2 — 2026-10-17

**Author:** Aalvee Ahtav

**Checkpoint:** Manual verification of repeated imports and transaction rollback.

### Changes

- Completed the two pending manual import checks from v1.1. This checkpoint verifies existing persistence behavior; it adds no new application functionality.
- Temporarily added a filename-specific failure in `FileImporter.java` after saving words, pairs, and file metadata but before committing. Removed the failure block after the rollback check.
- Next task: implement `WordDAO.findAll()`, then connect a read-only Words Report for review in the application. These changes are not implemented in this checkpoint.

### Verification

- Imported `repeat-check.txt`, containing `Zorvex miplex. Zorvex talvex.`, twice through the application. MySQL queries confirmed exactly three matching word rows with unchanged IDs: `miplex = 6`, `talvex = 5`, and `zorvex = 7`.
- Confirmed total/start/end counts doubled on the second import: `miplex` and `talvex` each changed from `1/0/1` to `2/0/2`; `zorvex` changed from `2/2/0` to `4/4/0`.
- Confirmed exactly two matching word pairs, `zorvex → miplex` and `zorvex → talvex`, each with imported count `2` and `user_count = 0`. Confirmed two separate file records, each reporting 4 words and 2 sentences.
- Imported `rollback-check.txt`, containing `Zorvex miplex. Rollbackzor rollbackmip.`, with the temporary failure enabled. The application displayed `Import failed: Intentional rollback test`.
- Post-failure MySQL queries confirmed existing word counts stayed unchanged, neither new word persisted, and no `rollback-check.txt` file record remained. The contributor also confirmed the final pair-count check passed, with existing pair counts unchanged and no new test pair saved.
- These were manual application/MySQL checks using local test data. No automated integration tests were added and the unit test suite was not rerun for this checkpoint. Isolated test-database setup and documentation remain pending.

## Version 1.1 — 2026-10-15

**Author:** Aalvee Ahtav

**Checkpoint:** Basic text-file import persistence.

### Changes

- **`WordDAO.java`:** Implemented the previously stubbed `upsertCounts()` method. It now accepts the caller's JDBC connection and uses prepared statements with batch upserts to insert words or add to existing total, sentence-start, and sentence-end counts. It retrieves and returns word IDs for subsequent pair inserts, reports missing words as SQL errors, and preserves existing `first_seen` timestamps.
- **`WordPairDAO.java`:** Implemented the previously stubbed `upsertCounts()` method. It accepts the shared connection, converts word text to database IDs, checks for missing IDs, and batches inserts or count updates for word pairs. Imported counts do not change `user_count`.
- **`FileDAO.java`:** Changed `insert()` to accept the caller's connection instead of opening its own. It saves the filename, word count, and sentence count, retrieves the generated file ID, and leaves the shared connection open for the importer.
- **`FileImporter.java`:** Implemented `writeToDatabase()` and passed the sentence count into it. Imports now save words first, then pairs, then file metadata through one connection with automatic commits disabled. All records commit together after successful saves. SQL or runtime failures trigger rollback; rollback errors are attached to the original error. Removed the old separate file-record insert, replaced the obsolete TODO with explanatory comments, and retained the existing background-task processing and status reporting.
- **`README.md`:** Expanded the original setup instructions with repository cloning, macOS and Windows MySQL setup, dedicated database-user creation and password changes, platform-specific configuration-file copying, and clearer credential configuration examples.
- **`changelog.md`:** Added this history, contributor attribution, an entry template, and the team's version-increment rules.

### Verification

- Ran `mvn -o test` after connecting the importer: all 14 existing unit tests passed. These tests cover tokenization and weighted-random generation; they do not exercise MySQL persistence.
- Manually imported `Cat Sleeping.txt` containing `The cat sleeps. The cat eats.` through the application. The interface reported 6 words, 2 sentences, and 4 distinct words.
- Verified the saved word statistics in MySQL: `the` has total/start/end counts of `2/2/0`; `cat` has `2/0/0`; `sleeps` and `eats` each have `1/0/1`.
- Verified the saved pair counts: `the → cat = 2`, `cat → sleeps = 1`, and `cat → eats = 1`.
- Verified the imported-file record: `Cat Sleeping.txt`, 6 words, 2 sentences.
- Repeated-import behavior and rollback on a failed import remain to be tested. Other unfinished DAO methods and application tabs remain outside this checkpoint.
