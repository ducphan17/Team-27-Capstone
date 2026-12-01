# SentenceBuilder

A statistical "auto-complete on steroids": imports text files, stores word and
word-pair statistics in MySQL, and generates sentences from them.
Java 21 · JavaFX 21 (FXML) · Maven · MySQL 8 (JDBC) · JUnit 5.

> All six tabs work: Import, Generate, Batch Generate, Autocomplete, Words Report,
> and Sentence History. Autocomplete now learns word by word, holds new word pairs back until
> they are typed 3 times, and ranks typed pairs by how recently they were used;
> app verification and tokenizer edge cases are next.
> See [What works vs. what's left](#what-works-vs-whats-left).

## Setup

### 1\. Prerequisites

* JDK 21 or newer (`java -version`)
* Maven 3.9+ (`mvn -v`)
* Git
* MySQL 8.4 running locally

### 2\. Clone the project

```sh
git clone https://github.com/ducphan17/Team-27-Capstone.git
cd Team-27-Capstone
```

### 3\. Install and start MySQL

#### macOS

Install MySQL 8.4 with Homebrew:

```sh
brew install mysql@8.4
brew services start mysql@8.4
```

#### Windows

Install MySQL 8.4 using the [MySQL Installer](https://dev.mysql.com/downloads/installer/).
Remember the root password and keep the default port `3306`. Make sure the
`MySQL80` service is running from Windows Services.

### 4\. Create the database

From the project root, run:

```sh
mysql -u root -p < src/main/resources/schema.sql
```

Enter the MySQL root password when prompted. This creates the `sentencebuilder`
database and its five tables.

**Upgrading a database created before v3.0?** Add the new column once, then rerun the
table definitions (existing tables and data are left alone). The app user from
`db.properties` has enough rights for both:

```sh
mysql -u sentencebuilder -p sentencebuilder -e "ALTER TABLE word_pair ADD COLUMN last_used DATETIME NULL;"
mysql -u sentencebuilder -p sentencebuilder < src/test/resources/schema-test.sql
```

### 5\. Create the application database user

Open MySQL:

```sh
mysql -u root -p
```

At the `mysql>` prompt, run the following. Replace `choose-a-password` with a
password of your choice:

```sql
CREATE USER 'sentencebuilder'@'localhost'
IDENTIFIED BY 'choose-a-password';

GRANT ALL PRIVILEGES ON sentencebuilder.*
TO 'sentencebuilder'@'localhost';

FLUSH PRIVILEGES;
exit;
```

If the user already exists, use `ALTER USER` instead of `CREATE USER`:

```sql
ALTER USER 'sentencebuilder'@'localhost'
IDENTIFIED BY 'choose-a-password';

GRANT ALL PRIVILEGES ON sentencebuilder.*
TO 'sentencebuilder'@'localhost';

FLUSH PRIVILEGES;
exit;
```

### 6\. Configure `db.properties`

#### macOS

```sh
cp db.properties.example db.properties
```

#### Windows PowerShell

```powershell
Copy-Item db.properties.example db.properties
```

Edit `db.properties`:

```properties
db.url=jdbc:mysql://localhost:3306/sentencebuilder
db.user=sentencebuilder
db.password=choose-a-password
```

Use the same password you used when creating the MySQL user. The app reads
`db.properties` from the project root (the working directory), falling back to
the classpath. `db.properties` is git-ignored — never commit it.

### 7\. Run

```sh
mvn clean javafx:run
```

From an IDE, run `edu.sentencebuilder.ui.Launcher` (not `MainApp`) — see design notes.

### 8\. Test

```sh
mvn test
```

Unit tests use in-memory data and do not need MySQL. Import integration tests are
opt-in; follow [Import checkpoint: database tests](#import-checkpoint-database-tests).

## Import checkpoint: database tests

### 1. Review and run the focused unit tests

`FileImporterStatsTest` verifies pair IDs/counts, empty pairs, and missing IDs.
`FileImporterValidationTest` verifies the 100/101-character boundary, Unicode
character counting, and rejection before a connection opens:

```sh
mvn -Dtest=FileImporterStatsTest,FileImporterValidationTest test
```

`FileImporter.call` uses shared `TextImporter` validation for every distinct, normalized word immediately after
counting, before announcing "Saving to database...". `writeToDatabase` repeats
validation before opening a connection, protecting direct callers too.
The limit is 100 Unicode code points, matching `word.text VARCHAR(100)`.
`Word.MAX_WORD_LENGTH` and `Word.validateTextLength` define the shared rule.
`WordDAO.insertIfAbsent`, `upsertCounts`, and `update` also validate before writing,
so callers such as Autocomplete cannot bypass the limit. The importer wraps a
length failure in `InvalidImportException`, with a shortened preview and "No data
was imported." The existing Import tab failure handler displays that error;
oversized words are never truncated.

The original importer constructor still uses application database connections.
A package-private constructor accepts a connection factory for tests, and the
transaction method has package access so tests can run without starting JavaFX.
Comments in the implementation explain validation, connection ownership, and rollback.

### 2. Create the isolated database and user

Start MySQL 8.4 as described above, then open an administrator session:

```sh
mysql -u root -p
```

Run this SQL, choosing a separate test password:

```sql
CREATE DATABASE sentencebuilder_test
    CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'sentencebuilder_test'@'localhost'
    IDENTIFIED BY 'choose-a-test-password';
GRANT ALL PRIVILEGES ON sentencebuilder_test.*
    TO 'sentencebuilder_test'@'localhost';
exit;
```

If the database/user already exists, reuse it or change the password with
`ALTER USER`; keep the user's grants limited to `sentencebuilder_test.*`.
The test database is disposable: all four test tables are dropped and recreated
at suite startup, then cleared before and after each test. Do not store app data there or run two test suites against it at once.

Do not use the application's `schema.sql` to initialize test tables: it contains
`USE sentencebuilder`. Integration tests create tables automatically using the
table-only `src/test/resources/schema-test.sql`. Keep its definitions aligned with
the main schema. Rebuilding at suite startup applies changed definitions instead
of retaining old tables through `CREATE TABLE IF NOT EXISTS`. Manual initialization
alone does not migrate existing tables. For manual initialization, run:

```sh
mysql -u sentencebuilder_test -p sentencebuilder_test < src/test/resources/schema-test.sql
```

### 3. Configure separate test credentials

On macOS:

```sh
cp db-test.properties.example db-test.properties
```

On Windows PowerShell:

```powershell
Copy-Item db-test.properties.example db-test.properties
```

Edit the ignored `db-test.properties`:

```properties
db.url=jdbc:mysql://localhost:3306/sentencebuilder_test
db.user=sentencebuilder_test
db.password=choose-a-test-password
```

Keep `db.properties` pointing at your application database. Tests never read it.
The suite requires the dedicated username and checks each connection's selected
database before schema creation, writes, or cleanup. Missing settings, a wrong
database, or an unavailable MySQL server fail the build rather than skip tests.

### 4. Run the complete checkpoint

From the project root:

```sh
mvn clean test
mvn -Pdb-tests verify
git diff --check
```

Plain `mvn test` runs unit tests only. The `db-tests` Maven profile adds Failsafe,
which runs `FileImporterIT` during `verify`. Results are in
`target/surefire-reports` and `target/failsafe-reports`.

The 19 MySQL integration tests check:

* Importing `Zorvex miplex. Zorvex talvex.` twice preserves word IDs and
  `first_seen`, doubles imported counts, creates two file records, and preserves
  an existing `user_count = 7`.
* SQL and runtime failures injected by a test-only `FileDAO` after inserting file
  metadata roll back all import writes. Fresh connections confirm all five tables
  match their previous snapshots, including IDs and timestamps.
* A 100-character word saves successfully.
* Valid words followed by a 101-character word produce the expected error and
  leave all stored rows unchanged.
* `findStartingWords` includes positive start counts and excludes zero counts.
* Generated sentences retain their IDs, text, start word, algorithm, timestamp,
  and initial corpus flag.
* Direct text import saves total/start/end counts, pairs, and source metadata.
* The same `CorpusService.addToCorpus` used by the UI commits imported counts and
  selected sentence flags together; unselected rows remain unmarked. A fresh
  connection sees no changes before the service commits.
* An SQL failure after text import but before marking rolls back all changes.
* A runtime failure after marking rolls back both corpus counts and flags.
* `AutocompleteService.recordPairs` keeps a new typed pair in `pending_pair` (no
  word row, not suggested) until it is typed 3 times, then moves it into `word_pair`
  with `user_count = 3` and `last_used` set. A pair already in `word_pair` gets 1 more
  `user_count` at once; imported counts never change.
* `deleteExpiredPending` (run when the Autocomplete tab starts) removes pending pairs
  older than 7 days and keeps newer ones.
* `getFollowers` ranks a recently typed pair (6, today) above a stale one with a
  higher count (20, 30 days ago), then a slightly older one (3, 2 days ago).
* A failure on the second pair of a call rolls back the first pair too.
* `FileDAO.findAll(Connection)` returns an empty list for an empty `source_file`
  table, then returns real importer and `CorpusService.addToCorpus` records (source
  `batch-generated`) newest first with every column mapped. With controlled
  timestamps, rows sharing one `imported_at` are ordered by `file_id DESC`, and the
  caller's connection stays open.

The corpus and Autocomplete transaction checks call the production service with guarded test connections
and injected DAO failures; they do not copy its transaction implementation.

Rollback checks compare stored rows, not auto-increment counters; failed
transactions may leave ID gaps.

### 5. Confirm the Import tab message

Create `samples/oversized-check.txt` containing ordinary text followed by a single
101-letter word. For example, using Python 3:

```sh
python3 - <<'PYTHON'
from pathlib import Path
Path("samples").mkdir(exist_ok=True)
Path("samples/oversized-check.txt").write_text("Ordinary words first. " + "a" * 101 + ".", encoding="utf-8")
PYTHON
mvn javafx:run
```

Import the file and expect:

```text
Import failed: Word exceeds the 100-character limit (101 characters): "aaaa…". No data was imported.
```

The actual preview contains the first 30 characters. The Choose File button must
be enabled again. The automated tests verify unchanged database contents through
the same validation/transaction method the UI calls; this last check verifies the
visible JavaFX message.

Sample import texts and their sources are listed in [`samples/README.md`](samples/README.md).

## Project layout

```
src/main/java/edu/sentencebuilder/
  model/      Word, WordPair, SourceFile, GeneratedSentence, ImportedWordCounts
  dao/        Database (connections), WordDAO, WordPairDAO, FileDAO, SentenceDAO, DataAccessException
  parser/     Tokenizer, FileImporter (javafx.concurrent.Task), TextImporter, CorpusService, AutocompleteService, InvalidImportException
  generator/  WordStatsSource, Follower, SentenceGenerator, WeightedRandomGenerator, MostFrequentGenerator, StartingWordPicker
  ui/         MainApp, Launcher, one controller per tab, AutocompleteInput (text rules) and PendingSentences (unsaved-pair file) for Autocomplete
src/main/resources/
  schema.sql
  edu/sentencebuilder/ui/*.fxml   main.fxml + one file per tab (fx:include)
```

## What works vs. what's left

**Implemented**

* `pom.xml`: compiles, tests, `javafx:run`.
* `Database`: loads `db.properties`, opens connections.
* **Import:** rejects normalized words longer than 100 characters before opening a database connection. `FileImporter` reads the file and reports progress. Shared `TextImporter` logic groups total/start/end counters in one map and snapshots them as `ImportedWordCounts` records; pair counts use a separate lookup map. Words, word pairs, and the `source_file` record save in one transaction (commit on success, rollback on failure). Repeated imports add to existing counts. Import tab: FileChooser, progress bar and status bound to the task, an elapsed-time label (`Elapsed: 0:07.3`, updated every tenth of a second, reset for each import, and kept at its final duration after success or failure), and an import history table (`FileDAO.findAll`, newest first, including `batch-generated` corpus additions) with the import count and total words; it reloads after each import and whenever the tab is opened.
* **Word DAO:** `findByText` (also with a caller-owned connection), `findAll`, `findStartingWords`, `insertIfAbsent` (also with a caller-owned connection), `upsertCounts(List<ImportedWordCounts>)` with a caller-owned connection (resolves word IDs in chunked `IN (...)` queries through `findIdsByText`, with an individual lookup for any word the chunk query misses), `update`.
* **Word-pair DAO:** `getFollowers` (also with a caller-owned connection), `getWord`, `upsertCounts`, `incrementUserCount` (also with a caller-owned connection).
* **File DAO:** `insert`, `findAll` (also with a caller-owned connection).
* **Sentence DAO:** `insert`, `findAll`, `markAddedToCorpus`.
* **Generators:** `SentenceGenerator` loop with all three stop rules; `WeightedRandomGenerator`; `MostFrequentGenerator` skips a (current, next) pair already used in the sentence.
* `Tokenizer`: keeps contractions, hyphenated compounds, and decimal numbers intact; strips standalone punctuation. ! and ? always end sentences, and periods between digits stay inside numbers. Safely handles abbreviations (Mr., Dr., i.e.), trailing quotes, ellipses, and normalizes em-dashes.
* **Generate tab:** start word (lowercased; Enter or button) + algorithm (a `ComboBox<SentenceGenerator>` shown by `getName()`, the label saved with each sentence) + Max words (1–100, default 20); generates on a background Task, saves to `generated_sentence`, shows a clear message for blank or unknown words.
* **Batch Generate tab:** validates a count from 1–1000, uses an optional starting word for every sentence (trimmed and lowercased, and required to exist in the corpus), or chooses starting words weighted by `start_count` when the field is blank, and generates with either algorithm using the default 20-word limit. Most frequent with a fixed starting word saves only one sentence because the results would be identical. When this reduces the requested count, a yellow notice in parentheses appears below the **Generated sentences** heading explaining that only one sentence was saved; the progress status reads **Batch complete.** The notice is hidden for subsequent batches that do not reduce the count. Count and starting-word format/length errors appear immediately in red, before the worker and timer start. A background `Task` uses one autocommit connection for starting-word loading, all generation lookups, and inserts, retaining partial successes. A progress bar is indeterminate during setup, then updates after each successful save with `Saved X of N sentences.` The bar keeps a 24-pixel height, and the results list can shrink to leave room for progress and timing controls. An elapsed-time label updates every tenth of a second (for example, `Elapsed: 0:07.3`), includes database setup and saves, resets for each new batch, and keeps its final duration after success or failure. Completion or failure releases the bindings and re-enables controls. Setup and first-save failures preserve the previous batch and show `Could not generate: …`; partial failures show the saved rows and fraction. A connection-close failure after all inserts succeed does not report a failed batch. Empty corpora show an import-first error. Multiple selection feeds eligible results through `CorpusService` and `TextImporter`; counts, pairs, source metadata, and sentence flags commit together. Added rows show `[Added to corpus]` and are excluded from subsequent additions in the current list.
* **Autocomplete tab:**
  * *Suggestions:* shows the top 5 followers of the last word typed, ranked by `count + user_count × 0.5^(days since last_used / 14)` (typed counts never used stay at full weight), with their imported and typed counts, as soon as that word has followers; no space is needed, and deleting the space after a word changes nothing. Lookups run after a 150 ms typing pause, the list is cleared at once when the word changes, older lookups are ignored, and a failed lookup is retried on the next edit. Clicking a suggestion (or Enter on it, or Tab/Right on the ghost text) adds it after the last word.
  * *Ghost text:* the selected suggestion (Up/Down cycles) is drawn in grey right after the caret, on the typed text's baseline, while the caret is at the end of the text. The field reserves right padding as wide as the suggestion (at most half the field), so on a long line the typed text scrolls left and the suggestion stays visible.
  * *Learning:* a word is learned as soon as a space, `,` `.` `!` `?` `;` `:` or Enter (which adds a period) finishes it. The pair (previous word, finished word) is sent to `AutocompleteService.recordPairs`; pairs never cross a sentence end, and numbers and single letters other than "a" and "i" are skipped. A period after a lone "i" or "e" waits for the next character (or Enter), so typing `i.e.` learns only `i.e.`. A pair already in `word_pair` gets `user_count + 1` and `last_used = now` at once. Picking a suggestion counts exactly the offered pair immediately, even when it holds a number. Any other pair waits in `pending_pair`, stored as text so typos never create word rows, until it has been typed 3 times; then it moves into `word_pair`. Pending pairs older than 7 days are deleted when the tab starts. The thresholds live together at the top of `WordPairDAO`.
  * *Failed saves:* new pairs are written to `autocomplete-pending.txt` (git-ignored) before each save attempt, so closing during a stalled save loses nothing; pairs that could not be saved wait there and are retried with the next word, on Enter, and every 10 seconds for up to 3 attempts; the app waits up to 5 seconds on close for a running save, and waiting pairs are saved on the next start. A commit followed by a close failure counts as saved, so retries never count twice. Sentences left in the file by an earlier version are read back as their adjacent word pairs. Words over 100 characters are rejected with a message.
  * *Known behavior:* deleting a finished word's space and typing it again counts the pair again (the pending threshold absorbs one-off repeats). Autocomplete shares the importer's sentence boundaries, so `3.5` stays one word.
* **Words Report tab:** loads all words in a background `Task`; sortable columns (alphabetical by default), case-insensitive filter, and in-place editing of the three counts with validation (no negatives; start/end count cannot exceed total). A failed save reverts the cell. Word text is read-only. Select a word to open its word-pair inspector beside the table; drag the divider to resize the panels. The inspector shows every recorded follower with imported count, user count, combined weight, and conditional weighted-random probability (sentence stopping is separate). Columns are sortable, initially by weight descending. Follower queries run on one background worker, discard obsolete pending lookups, and ignore outdated selection results. Refresh followers retries failures or reloads counts after learning; refreshing Words Report preserves the selected word when it remains visible and reloads its followers.
* **Sentence History tab:** loads all generated sentences (newest first) in a background `Task`, shows how many times each sentence was generated, and highlights repeats (`duplicate` style class in `ui/app.css`).
* **Auto-refresh:** `MainController` (controller for `main.fxml`) reloads the Import history, Words Report, and Sentence History each time their tab is opened, so imports, corpus additions, and generated sentences show up without pressing Refresh.
* `ui/Background`: shared helper that runs DAO calls on a daemon `Task` and turns failures into readable status messages.
* 124 unit tests covering shared word and DAO validation (6), Autocomplete save validation and transaction outcomes (4), Autocomplete text and per-word learning rules (20), the Autocomplete pending-pair file (5), import count/pair conversion and validation (12), the tokenizer (25), `WeightedRandomGenerator` (8), `MostFrequentGenerator` (2), weighted starting-word selection (4), Words Report filtering/validation and follower probabilities (10), Sentence History duplicate counting (4), Generate tab Max words parsing and algorithm list (4), import history summary (3), batch count parsing and starting-word validation (3), batch generation failure/progress outcomes and optional starting words (12), and the connection-scoped DAO source (2). All use in-memory data, no database.

**Verification status**

* Inspector review fixes: `mvn -o clean test` passed all 134 unit tests, including generator overflow and negative-weight regressions. Follower lookups use one daemon worker with at most one pending lookup; obsolete queued lookups are discarded. Refresh restores selection before reloading followers once. Running-app checks remain pending under **Still to do** below; the MySQL integration suite was not rerun.

* Word-pair inspector: `mvn -o clean test` passed all 130 unit tests, including probabilities from combined counts, empty/zero-weight followers, and large-count arithmetic. Running-app checks for layout, selection changes, refresh, and database recovery remain pending.
* After the batch improvements and review fixes (v2.4), `mvn -o test` passed all 115 unit tests, including regression coverage for setup errors, partial saves, close failures, and the connection-scoped DAO source. The MySQL integration suite was not rerun. On November 1, Aalvee reported a 1000-sentence batch taking 153 seconds before connection reuse and about 7 seconds afterward (approximately 22× faster in this single comparison). The after-change screenshot shows Most frequent, a full progress bar, and 1000 saved sentences. These are manual timings, not a repeated-run median; see changelog v2.4. A later screenshot confirms the elapsed counter showing `0:01.6` after a completed batch. The subsequent fix for the compressed progress bar still needs a visual check; live timer updates, reset, and failure recovery also remain to be checked in the running app.
* Importing, repeated imports, and import rollback were checked manually against MySQL (see `changelog.md`, v1.1 and v1.2). The Import tab's elapsed-time clock and the chunked word-ID lookup (v2.6) are implemented but have not been checked in the running app, and the unit and integration tests have not been rerun for them.
* The Generate tab, Words Report (`WordDAO.findAll / update`), and Sentence History (`SentenceDAO.findAll`) were checked manually against MySQL (see `changelog.md`, v1.4 and v1.6).
* The Autocomplete tab's earlier sentence-based saving was checked manually against MySQL (see `changelog.md`, v1.9). The per-word learning that replaced it (v3.0) is covered by unit and MySQL integration tests; in the running app, pending-pair promotion was checked and long-line ghost text placement was checked visually, with the remaining checks listed below.
* `FileDAO.findAll` is verified against MySQL in `FileImporterIT` through its caller-owned-connection overload; the zero-argument method only opens an application connection and delegates to it. The Import tab's history uses the zero-argument method and was checked read-only against MySQL (see `changelog.md`, v2.2).
* Pending interface checks are listed under **Still to do** below; record results and dates in `changelog.md`.
* The 19 automated MySQL integration tests (including a large-import check for `WordDAO.upsertCounts` that logs timings, and an opt-in time-limit benchmark that runs only with `-Dbenchmark=true`; both are rolled back so they leave no data) cover import persistence, `FileDAO.findAll(Connection)` ordering and column mapping, `WordDAO.findStartingWords`, sentence inserts, `SentenceDAO.markAddedToCorpus` through the production corpus service, and `WordPairDAO.recordTypedPair` (pending, promotion, decay ranking, expiry) through the production Autocomplete service, including commit and rollback. They use the isolated test database described above. The contributor also checked batch generation and corpus additions in the running app; see `changelog.md`, v1.8 and v2.1.

**Still to do**

* Verify the restored progress bar, elapsed counter updates/reset/failure behavior, and Batch Generate progress with both algorithms, repeat the 1000-sentence timing comparison for median results, check partial results and control recovery when MySQL stops during generation, and recheck Add selected to corpus.
* Verify the Import tab's elapsed clock in the running app: live updates, final value after success and failure, reset on a second import, no start when the file dialog is cancelled, and durations over one minute.
* Verify the word-pair inspector in the running app: counts and conditional probabilities against stored pairs, initial weight sorting and other column sorts, divider/window resizing, empty and filtered selections, rapid selection changes during slow database responses, selection visibility and a single reload after refresh, learned counts after Refresh followers, and MySQL failure/recovery without stale rows.
* Recheck Generate with both algorithm names and matching Sentence History entries; Import history ordering, counts, new import/corpus rows, and recovery after MySQL restarts.
* Complete the Batch Generate checks pending since v1.8: reject blank, nonnumeric, 0, and 1001 counts; retain the previous batch on setup failure; verify that partial failures show exactly the saved rows in Sentence History; and ensure already-added corpus rows cannot be added again.
* Complete the Autocomplete checks for v3.0 in the running app: reject a word over 100 characters; confirm a pair typed once appears only in `pending_pair` and is suggested after the third time; pick a suggestion with click and with Tab (including a number such as `chapter → 3`) and confirm its typed count rises at once; type `use i.e. examples` and confirm no `use → i` pair; close the app while MySQL is stopped and confirm the typed pairs are in `autocomplete-pending.txt`; confirm `how are you? i am fine` + Enter creates no `you → i` pair; stop MySQL while typing, confirm the retry message and `autocomplete-pending.txt`, then restart and confirm the waiting pairs are saved; and check ghost text alignment after window resizing and in dark mode.

Next: verify the Batch Generate changes in the running app, then address tokenizer edge cases. Every tab is implemented.

## Design notes

* **`Launcher` class.** If the main class extends `Application` and JavaFX is on the classpath, the JVM aborts with "JavaFX runtime components are missing". A plain `main` that calls `MainApp.main()` skips that check, so the app runs from any IDE without `module-info.java`.
* **`WordStatsSource` + `Follower`.** Generators depend on this interface, not on DAOs, so tests use an in-memory fake. `getFollowers` returns `Follower(text, count, userCount)` rather than `WordPair` so generators work with words, not database IDs.
* **Batch connection ownership.** Batch Generate opens and closes one connection on its worker thread. `WordPairDAO.using(Connection)` returns a `WordStatsSource` adapter that uses the connection-aware DAO overloads, which close only query resources. Autocommit keeps each saved sentence if a later operation fails. Progress uses `Task.updateProgress` and `updateMessage`, so the worker never edits controls directly.
* **`DataAccessException`.** `WordStatsSource` methods can't throw `SQLException`, so DAO code wraps it in this unchecked exception; it surfaces through the Task's `onFailed`. The `findAll`, `insertIfAbsent`, `update`, `incrementUserCount`, and `markAddedToCorpus` methods follow this convention. `findByText`, `FileDAO.insert`, `SentenceDAO.insert`, and the importer's `upsertCounts` methods still declare `throws SQLException`.
* **Transactional import.** `WordDAO.upsertCounts`, `WordPairDAO.upsertCounts`, and `FileDAO.insert` take the importer's `Connection` instead of opening their own, so one import commits or rolls back as a unit. Words are saved before pairs because pairs need word IDs.
* **Injected `Random`.** Generators accept a `Random` so tests can seed it and get repeatable results.
* **Counting before writing.** Shared `TextImporter.Stats` aggregates input in memory with one mutable counter object per word, then produces immutable `ImportedWordCounts` records. The database sees one upsert per distinct word/pair instead of one per occurrence.
* **Corpus feedback.** `CorpusService` owns the Add selected transaction and takes an injectable connection factory. The controller and integration tests call this same service. `TextImporter` handles text without constructing a JavaFX task or a placeholder file path.
* **Row-alias upserts.** Upserts use `INSERT ... AS incoming ON DUPLICATE KEY UPDATE x = x + incoming.x`; the older `VALUES(x)` form is deprecated in MySQL 8.0.20+.
* **`insertIfAbsent` uses a no-op update.** It relies on `ON DUPLICATE KEY UPDATE text = word.text` rather than `INSERT IGNORE`, so existing rows and `first_seen` stay untouched and unrelated errors are not silently swallowed.
* **`utf8mb4_bin` on `word.text`.** The default collation is accent- and case-insensitive, so the UNIQUE key would treat "café" and "cafe" as duplicates. Because the collation is binary, `ORDER BY text` sorts uppercase before lowercase, which does not matter since the tokenizer lowercases everything.
* **Words Report edits.** `WordDAO.update` can change `text`, which has a UNIQUE key, so renaming a word to an existing one would throw `DataAccessException`. The tab keeps the Word column read-only and edits counts only.
