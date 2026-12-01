package edu.sentencebuilder.parser;

import edu.sentencebuilder.dao.FileDAO;
import edu.sentencebuilder.dao.SentenceDAO;
import edu.sentencebuilder.dao.WordDAO;
import edu.sentencebuilder.dao.WordPairDAO;
import edu.sentencebuilder.model.SourceFile;
import edu.sentencebuilder.model.GeneratedSentence;
import edu.sentencebuilder.model.ImportedWordCounts;
import edu.sentencebuilder.model.Word;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.logging.Logger;
import java.util.HashSet;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.*;

/** Real MySQL tests: run with mvn -Pdb-tests verify, never against the app database. */
class FileImporterIT {
    private static final Properties SETTINGS = new Properties();
    private static final String CORPUS = "Zorvex miplex. Zorvex talvex.";
    private static final Logger LOG = Logger.getLogger(FileImporterIT.class.getName());

    @BeforeAll
    static void initialize() throws Exception {
        Path config = Path.of("db-test.properties");
        assertTrue(Files.isRegularFile(config),
                "Copy db-test.properties.example to db-test.properties and configure the isolated database");
        try (Reader reader = Files.newBufferedReader(config)) {
            SETTINGS.load(reader);
        }
        assertEquals("sentencebuilder_test", SETTINGS.getProperty("db.user"),
                "Use the dedicated test user, which has privileges only on the test database");
        // No fallback to Database.getConnection(): missing test settings must fail the build.
        try (Connection conn = open();
             var resource = FileImporterIT.class.getResourceAsStream("/schema-test.sql")) {
            assertNotNull(resource);
            String schema = new String(resource.readAllBytes(), StandardCharsets.UTF_8)
                    .replaceAll("(?m)--.*$", "");
            // Rebuild the disposable schema on each suite run so changed column definitions
            // take effect. The connection has already passed the database-name guard.
            try (var statement = conn.createStatement()) {
                statement.executeUpdate("DROP TABLE IF EXISTS pending_pair");
                statement.executeUpdate("DROP TABLE IF EXISTS word_pair");
                statement.executeUpdate("DROP TABLE IF EXISTS generated_sentence");
                statement.executeUpdate("DROP TABLE IF EXISTS source_file");
                statement.executeUpdate("DROP TABLE IF EXISTS word");
            }
            // This fixture contains only table DDL; database/user creation is an explicit setup step.
            for (String sql : schema.split(";")) {
                if (!sql.isBlank()) {
                    try (var statement = conn.createStatement()) {
                        statement.execute(sql);
                    }
                }
            }
        }
    }

    private static Connection open() throws SQLException {
        Connection conn = DriverManager.getConnection(SETTINGS.getProperty("db.url"),
                SETTINGS.getProperty("db.user"), SETTINGS.getProperty("db.password", ""));
        try {
            // Check the server's selected database, rather than trusting a URL substring.
            if (!"sentencebuilder_test".equals(conn.getCatalog())) {
                throw new SQLException("Refusing test writes outside sentencebuilder_test");
            }
            return conn;
        } catch (SQLException | RuntimeException error) {
            conn.close();
            throw error;
        }
    }

    @BeforeEach
    @AfterEach
    void clearTestTables() throws SQLException {
        // Every cleanup connection passes the guard above. Delete children before parents.
        try (Connection conn = open(); var statement = conn.createStatement()) {
            statement.executeUpdate("DELETE FROM generated_sentence");
            statement.executeUpdate("DELETE FROM pending_pair");
            statement.executeUpdate("DELETE FROM word_pair");
            statement.executeUpdate("DELETE FROM source_file");
            statement.executeUpdate("DELETE FROM word");
        }
    }

    private static FileImporter importer(FileDAO files) {
        WordDAO words = new WordDAO();
        return new FileImporter(Path.of("repeat-check.txt"), new Tokenizer(), words,
                new WordPairDAO(words), files, FileImporterIT::open);
    }

    private static void importText(String text, FileDAO files) throws SQLException {
        List<List<String>> sentences = new Tokenizer().tokenize(text);
        TextImporter.Stats stats = new TextImporter.Stats();
        sentences.forEach(stats::addSentence);
        // Same validation + transaction entry point used by FileImporter.call().
        importer(files).writeToDatabase(stats, sentences.size());
    }

    private static List<List<Object>> rows(Connection conn, String sql) throws SQLException {
        List<List<Object>> result = new ArrayList<>();
        try (var statement = conn.createStatement(); ResultSet rs = statement.executeQuery(sql)) {
            while (rs.next()) {
                List<Object> row = new ArrayList<>();
                for (int i = 1; i <= rs.getMetaData().getColumnCount(); i++) {
                    row.add(rs.getObject(i));
                }
                result.add(row);
            }
        }
        return result;
    }

    private static Map<String, List<List<Object>>> snapshot() throws SQLException {
        // Fresh connections observe committed data; include IDs, timestamps, and all five tables.
        Map<String, List<List<Object>>> result = new LinkedHashMap<>();
        try (Connection conn = open()) {
            for (String query : List.of("SELECT * FROM word ORDER BY word_id",
                    "SELECT * FROM word_pair ORDER BY from_word_id, to_word_id",
                    "SELECT * FROM pending_pair ORDER BY from_word, to_word",
                    "SELECT * FROM source_file ORDER BY file_id",
                    "SELECT * FROM generated_sentence ORDER BY id")) {
                result.put(query, rows(conn, query));
            }
        }
        return result;
    }

    private static void seed() throws SQLException {
        importText(CORPUS, new FileDAO());
        try (Connection conn = open(); var statement = conn.createStatement()) {
            statement.executeUpdate("""
                    UPDATE word_pair p
                    JOIN word f ON p.from_word_id = f.word_id
                    JOIN word t ON p.to_word_id = t.word_id
                    SET p.user_count = 7 WHERE f.text = 'zorvex' AND t.text = 'miplex'
                    """);
            // Include unrelated app data in snapshots so failed imports must preserve it too.
            statement.executeUpdate("""
                    INSERT INTO generated_sentence (sentence, start_word, algorithm)
                    VALUES ('Zorvex miplex.', 'zorvex', 'Most frequent')
                    """);
        }
    }

    @Test
    void repeatedImportsKeepIdsAndUserCounts() throws SQLException {
        seed();
        List<List<Object>> originalIds;
        try (Connection conn = open()) {
            originalIds = rows(conn, "SELECT text, word_id, first_seen FROM word ORDER BY text");
        }
        importText(CORPUS, new FileDAO());
        try (Connection conn = open()) {
            assertEquals(originalIds, rows(conn,
                    "SELECT text, word_id, first_seen FROM word ORDER BY text"));
            assertEquals(List.of(List.of("miplex", 2, 0, 2), List.of("talvex", 2, 0, 2),
                    List.of("zorvex", 4, 4, 0)), rows(conn,
                    "SELECT text, total_count, start_count, end_count FROM word ORDER BY text"));
            assertEquals(List.of(List.of("zorvex", "miplex", 2, 7), List.of("zorvex", "talvex", 2, 0)),
                    rows(conn, """
                    SELECT f.text, t.text, p.count, p.user_count FROM word_pair p
                    JOIN word f ON p.from_word_id = f.word_id
                    JOIN word t ON p.to_word_id = t.word_id ORDER BY f.text, t.text
                    """));
            assertEquals(List.of(List.of("repeat-check.txt", 4, 2), List.of("repeat-check.txt", 4, 2)),
                    rows(conn, "SELECT filename, word_count, sentence_count FROM source_file ORDER BY file_id"));
        }
    }

    private static void verifyRollback(boolean runtimeFailure) throws SQLException {
        seed();
        var before = snapshot();
        FileDAO failingFiles = new FileDAO() {
            @Override
            public SourceFile insert(Connection conn, SourceFile file) throws SQLException {
                super.insert(conn, file);
                // Fail after ALL writes, proving words, pairs, and file metadata roll back together.
                if (runtimeFailure) {
                    throw new IllegalStateException("Intentional runtime rollback test");
                }
                throw new SQLException("Intentional SQL rollback test");
            }
        };
        String text = "Zorvex miplex. Rollbackzor rollbackmip.";
        if (runtimeFailure) {
            assertThrows(IllegalStateException.class, () -> importText(text, failingFiles));
        } else {
            assertThrows(SQLException.class, () -> importText(text, failingFiles));
        }
        assertEquals(before, snapshot());
    }

    @Test
    void sqlFailureRollsBackAllWrites() throws SQLException {
        verifyRollback(false);
    }

    @Test
    void runtimeFailureRollsBackAllWrites() throws SQLException {
        verifyRollback(true);
    }

    @Test
    void acceptsOneHundredCharacterWordInMysql() throws SQLException {
        String word = "a".repeat(100);
        importText(word + ".", new FileDAO());
        try (Connection conn = open()) {
            assertEquals(List.of(List.of(word, 1, 1, 1)), rows(conn,
                    "SELECT text, total_count, start_count, end_count FROM word"));
            assertEquals(List.of(List.of(1, 1)), rows(conn,
                    "SELECT word_count, sentence_count FROM source_file"));
            assertTrue(rows(conn, "SELECT * FROM word_pair").isEmpty());
        }
    }

    @Test
    void oversizedWordLeavesEveryStoredRowUnchanged() throws SQLException {
        seed();
        var before = snapshot();
        var error = assertThrows(InvalidImportException.class, () -> importText(
                "Zorvex miplex. Freshword freshpair. " + "a".repeat(101) + ".", new FileDAO()));
        assertTrue(error.getMessage().contains("100-character limit (101 characters)"));
        assertTrue(error.getMessage().contains("No data was imported."));
        assertEquals(before, snapshot());
    }

    @Test
    void startingWordQueryExcludesWordsWithZeroStartCount() throws SQLException {
        importText(CORPUS, new FileDAO());

        try (Connection conn = open()) {
            // The fixture contains two zero-start words and one starter, used twice.
            List<Word> starters = new WordDAO().findStartingWords(conn);
            assertEquals(List.of("zorvex"), starters.stream().map(Word::getText).toList());
            assertEquals(2, starters.getFirst().getStartCount());
            assertTrue(starters.getFirst().getWordId() > 0);
            assertFalse(conn.isClosed(), "The caller still owns the connection");
        }
    }

    @Test
    void generatedSentencesSaveTextStartWordAndAlgorithm() throws SQLException {
        List<Integer> ids = new ArrayList<>();
        try (Connection conn = open()) {
            for (String algorithm : List.of("Weighted random", "Most frequent")) {
                GeneratedSentence sentence = new GeneratedSentence(
                        "Zorvex miplex.", "zorvex", algorithm);
                assertSame(sentence, new SentenceDAO().insert(conn, sentence));
                assertTrue(sentence.getId() > 0, "The insert must populate its generated ID");
                ids.add(sentence.getId());
            }
            assertNotEquals(ids.getFirst(), ids.getLast());
            assertFalse(conn.isClosed());
        }

        // A fresh connection checks durable rows, rather than only the in-memory models.
        try (Connection conn = open()) {
            assertEquals(List.of(
                    List.of("Zorvex miplex.", "zorvex", "Weighted random"),
                    List.of("Zorvex miplex.", "zorvex", "Most frequent")), rows(conn,
                    "SELECT sentence, start_word, algorithm FROM generated_sentence ORDER BY id"));
            assertTrue(rows(conn,
                    "SELECT id FROM generated_sentence WHERE added_to_corpus = TRUE").isEmpty());
            assertTrue(rows(conn,
                    "SELECT id FROM generated_sentence WHERE created_at IS NULL").isEmpty());
        }
    }

    /** Exact corpus assertions shared by the text-import and commit tests. */
    private static void assertTextCorpus(Connection conn) throws SQLException {
        assertEquals(List.of(List.of("miplex", 1, 0, 1), List.of("talvex", 1, 0, 1),
                List.of("zorvex", 2, 2, 0)), rows(conn,
                "SELECT text, total_count, start_count, end_count FROM word ORDER BY text"));
        assertEquals(List.of(List.of("zorvex", "miplex", 1, 0),
                List.of("zorvex", "talvex", 1, 0)), rows(conn, """
                SELECT f.text, t.text, p.count, p.user_count FROM word_pair p
                JOIN word f ON p.from_word_id = f.word_id
                JOIN word t ON p.to_word_id = t.word_id ORDER BY f.text, t.text
                """));
        assertEquals(List.of(List.of("batch-generated", 4, 2)), rows(conn,
                "SELECT filename, word_count, sentence_count FROM source_file ORDER BY file_id"));
    }

    @Test
    void textImportSavesCountsPairsAndSourceRecord() throws SQLException {
        try (Connection conn = open()) {
            conn.setAutoCommit(false);
            try {
                // Exercise the public text entry point; no temporary file is read.
                new TextImporter().importText(conn, CORPUS, "batch-generated");
                assertFalse(conn.isClosed());
                assertFalse(conn.getAutoCommit());
                assertTextCorpus(conn);
                conn.commit();
            } finally {
                conn.rollback();
            }
        }

        try (Connection conn = open()) {
            assertTextCorpus(conn);
            assertTrue(rows(conn, "SELECT * FROM generated_sentence").isEmpty());
        }
    }

    private static List<Integer> saveBatchSentences() throws SQLException {
        try (Connection conn = open()) {
            SentenceDAO sentences = new SentenceDAO();
            GeneratedSentence first = sentences.insert(conn,
                    new GeneratedSentence("Zorvex miplex.", "zorvex", "Weighted random"));
            GeneratedSentence second = sentences.insert(conn,
                    new GeneratedSentence("Zorvex talvex.", "zorvex", "Most frequent"));
            // This unselected result must never be marked by the batch operation.
            sentences.insert(conn,
                    new GeneratedSentence("Unselected result.", "unselected", "Most frequent"));
            return List.of(first.getId(), second.getId());
        }
    }

    @Test
    void textCountsAndSelectedSentenceFlagsCommitTogether() throws SQLException {
        List<Integer> ids = saveBatchSentences();
        var before = snapshot();

        SentenceDAO observingSentences = new SentenceDAO() {
            @Override
            public void markAddedToCorpus(Connection conn, List<Integer> selectedIds)
                    throws SQLException {
                super.markAddedToCorpus(conn, selectedIds);
                assertTextCorpus(conn);
                assertEquals(List.of(List.of("Zorvex miplex."), List.of("Zorvex talvex.")), rows(conn,
                        "SELECT sentence FROM generated_sentence WHERE added_to_corpus = TRUE ORDER BY id"));
                // The real service must keep both sets of writes private until its commit.
                assertEquals(before, snapshot());
            }
        };
        new CorpusService(FileImporterIT::open, new TextImporter(), observingSentences)
                .addToCorpus(CORPUS, ids);

        try (Connection conn = open()) {
            assertTextCorpus(conn);
            assertEquals(List.of(List.of("Zorvex miplex."), List.of("Zorvex talvex.")), rows(conn,
                    "SELECT sentence FROM generated_sentence WHERE added_to_corpus = TRUE ORDER BY id"));
        }
    }

    private static void verifyTextAndFlagRollback(boolean failAfterMarking) throws SQLException {
        seed();
        List<Integer> ids = saveBatchSentences();
        var before = snapshot();

        SentenceDAO failingSentences = new SentenceDAO() {
            @Override
            public void markAddedToCorpus(Connection conn, List<Integer> selectedIds)
                    throws SQLException {
                // Reaching this DAO proves the service has already imported the text.
                assertEquals(List.of(List.of("freshpair"), List.of("freshword")), rows(conn,
                        "SELECT text FROM word WHERE text LIKE 'fresh%' ORDER BY text"));
                assertEquals(before, snapshot(), "Import must still be uncommitted");
                if (failAfterMarking) {
                    super.markAddedToCorpus(conn, selectedIds);
                    assertEquals(List.of(List.of("Zorvex miplex."), List.of("Zorvex talvex.")), rows(conn,
                            "SELECT sentence FROM generated_sentence WHERE added_to_corpus = TRUE ORDER BY id"));
                    throw new IllegalStateException("Intentional batch failure after marking");
                }
                throw new SQLException("Intentional batch failure before marking");
            }
        };
        CorpusService service = new CorpusService(
                FileImporterIT::open, new TextImporter(), failingSentences);
        String text = "Zorvex miplex. Freshword freshpair.";
        if (failAfterMarking) {
            IllegalStateException error = assertThrows(IllegalStateException.class,
                    () -> service.addToCorpus(text, ids));
            assertEquals("Intentional batch failure after marking", error.getMessage());
        } else {
            SQLException error = assertThrows(SQLException.class,
                    () -> service.addToCorpus(text, ids));
            assertEquals("Intentional batch failure before marking", error.getMessage());
        }

        // Includes existing counts, user counts, IDs, timestamps, source rows, and flags.
        assertEquals(before, snapshot());
    }

    @Test
    void failureAfterTextImportRollsBackCountsAndLeavesFlagsUnchanged() throws SQLException {
        verifyTextAndFlagRollback(false);
    }

    @Test
    void failureAfterMarkingRollsBackBothCountsAndFlags() throws SQLException {
        verifyTextAndFlagRollback(true);
    }

    private static List<List<Object>> userPairs(Connection conn) throws SQLException {
        return rows(conn, """
                SELECT f.text, t.text, p.count, p.user_count
                FROM word_pair p
                JOIN word f ON f.word_id = p.from_word_id
                JOIN word t ON t.word_id = p.to_word_id
                ORDER BY f.text, t.text
                """);
    }

    /* 
    * Author: Paulo Nicart
    * Helper method to set the imported_at timestamp for a given file_id in the source_file table.
    * This method is used in tests to control the imported_at values for testing ordering and tie-breaking.
    */ 
    private static void setImportedAt(Connection conn, int fileId, LocalDateTime when)
            throws SQLException {
        try (var ps = conn.prepareStatement("UPDATE source_file SET imported_at = ? WHERE file_id = ?")) {
            ps.setTimestamp(1, Timestamp.valueOf(when));
            ps.setInt(2, fileId);
            assertEquals(1, ps.executeUpdate());
        }
    }

    /*
    * Author: Paulo Nicart
    * Tests that findAll returns records newest first on the caller's connection.
     */
    @Test
    void fileFindAllReturnsMappedRecordsNewestFirstOnCallerConnection() throws SQLException {
        FileDAO files = new FileDAO();

        // An empty table gives an empty (never null) list, and the caller keeps the connection.
        try (Connection conn = open()) {
            assertEquals(List.of(), files.findAll(conn));
            assertFalse(conn.isClosed(), "The caller still owns the connection");
        }

        /* 
        * Real saves: the file importer path, then the production corpus service path. 
        * Ensure the database-generated IDs are stored in the SourceFile objects, and that 
        * the imported_at timestamps are set by the database default.
         */ 
        importText(CORPUS, files);
        new CorpusService(FileImporterIT::open, new TextImporter(), new SentenceDAO())
                .addToCorpus(CORPUS, saveBatchSentences());
        try (Connection conn = open()) {
            List<SourceFile> saved = files.findAll(conn);
            // Both imports may share one timestamp, so file_id DESC decides: the later save is first.
            assertEquals(List.of("batch-generated", "repeat-check.txt"),
                    saved.stream().map(SourceFile::getFilename).toList());
            List<Object> storedIds = rows(conn, "SELECT file_id FROM source_file ORDER BY file_id DESC")
                    .stream().map(List::getFirst).toList();
            assertEquals(storedIds, saved.stream().map(f -> (Object) f.getFileId()).toList());
            for (SourceFile file : saved) {
                assertTrue(file.getFileId() > 0);
                assertEquals(4, file.getWordCount());
                assertEquals(2, file.getSentenceCount());
                assertNotNull(file.getImportedAt(), "imported_at must come from the database default");
            }
            assertFalse(conn.isClosed());
        }

        // Controlled timestamps: two rows share one value, so descending file_id order must break the tie.
        try (Connection conn = open()) {
            try (var statement = conn.createStatement()) {
                statement.executeUpdate("DELETE FROM source_file");
            }
            LocalDateTime tied = LocalDateTime.of(2026, 1, 1, 10, 0, 0);
            // Insert order differs from the expected order, so neither id order nor insert order passes.
            SourceFile tiedFirst = files.insert(conn, new SourceFile("tied-first.txt", 11, 1));
            SourceFile oldest = files.insert(conn, new SourceFile("oldest.txt", 22, 2));
            SourceFile newest = files.insert(conn, new SourceFile("newest.txt", 33, 3));
            SourceFile tiedSecond = files.insert(conn, new SourceFile("tied-second.txt", 44, 4));
            setImportedAt(conn, tiedFirst.getFileId(), tied);
            setImportedAt(conn, tiedSecond.getFileId(), tied);
            setImportedAt(conn, oldest.getFileId(), tied.minusHours(1));
            setImportedAt(conn, newest.getFileId(), tied.plusHours(1));

            List<SourceFile> ordered = files.findAll(conn);
            assertEquals(List.of("newest.txt", "tied-second.txt", "tied-first.txt", "oldest.txt"),
                    ordered.stream().map(SourceFile::getFilename).toList());
            assertTrue(tiedSecond.getFileId() > tiedFirst.getFileId());

            SourceFile top = ordered.getFirst();
            assertEquals(newest.getFileId(), top.getFileId());
            assertEquals(33, top.getWordCount());
            assertEquals(3, top.getSentenceCount());
            assertEquals(tied.plusHours(1), top.getImportedAt());
            assertEquals(tiedSecond.getFileId(), ordered.get(1).getFileId());
            assertEquals(44, ordered.get(1).getWordCount());
            assertEquals(4, ordered.get(1).getSentenceCount());
            assertEquals(tied, ordered.get(1).getImportedAt());
            assertEquals(tied, ordered.get(2).getImportedAt());
            SourceFile last = ordered.getLast();
            assertEquals(oldest.getFileId(), last.getFileId());
            assertEquals(22, last.getWordCount());
            assertEquals(2, last.getSentenceCount());
            assertEquals(tied.minusHours(1), last.getImportedAt());
            assertFalse(conn.isClosed());
        }
    }

    // Tien Phan
    private static List<List<Object>> pendingPairs(Connection conn) throws SQLException {
        return rows(conn, "SELECT from_word, to_word, count FROM pending_pair ORDER BY from_word, to_word");
    }

    @Test
    void newTypedPairStaysPendingUntilTypedThreeTimes() throws SQLException {
        seed();
        AutocompleteService service = new AutocompleteService(FileImporterIT::open);
        List<List<String>> typo = List.of(List.of("zorvex", "glorp"));

        service.recordPairs(typo);
        try (Connection conn = open()) {
            // Pending only: no word row for the possible typo, no pair, nothing to suggest.
            assertEquals(List.of(List.of("zorvex", "glorp", 1)), pendingPairs(conn));
            assertTrue(rows(conn, "SELECT * FROM word WHERE text = 'glorp'").isEmpty());
            assertEquals(List.of("miplex", "talvex"), new WordPairDAO(new WordDAO())
                    .getFollowers(conn, "zorvex").stream().map(f -> f.text()).toList());
        }

        service.recordPairs(typo);
        service.recordPairs(typo);
        try (Connection conn = open()) {
            assertTrue(pendingPairs(conn).isEmpty());
            assertEquals(List.of(List.of(0, 0, 0)), rows(conn,
                    "SELECT total_count, start_count, end_count FROM word WHERE text = 'glorp'"));
            assertEquals(List.of(
                    List.of("zorvex", "glorp", 0, WordPairDAO.PROMOTE_THRESHOLD),
                    List.of("zorvex", "miplex", 1, 7),
                    List.of("zorvex", "talvex", 1, 0)), userPairs(conn));
            assertEquals(List.of(List.of(1L)), rows(conn, """
                    SELECT COUNT(*) FROM word_pair p JOIN word t ON t.word_id = p.to_word_id
                    WHERE t.text = 'glorp' AND p.last_used IS NOT NULL
                    """));
        }
    }

    @Test
    void knownPairCountsAtOnceAndKeepsImportedCount() throws SQLException {
        seed();
        new AutocompleteService(FileImporterIT::open).recordPairs(
                List.of(List.of("zorvex", "miplex"), List.of("zorvex", "talvex")));
        try (Connection conn = open()) {
            assertTrue(pendingPairs(conn).isEmpty());
            assertEquals(List.of(List.of("zorvex", "miplex", 1, 8), List.of("zorvex", "talvex", 1, 1)),
                    userPairs(conn));
            assertEquals(List.of(List.of(2L)), rows(conn,
                    "SELECT COUNT(*) FROM word_pair WHERE last_used >= NOW() - INTERVAL 1 MINUTE"));
        }
    }

    @Test
    void pendingPairsOlderThanSevenDaysAreDeletedOnStartup() throws SQLException {
        try (Connection conn = open(); var statement = conn.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO pending_pair (from_word, to_word, count, first_seen) VALUES
                        ('old', 'typo', 2, NOW() - INTERVAL 8 DAY),
                        ('recent', 'pair', 1, NOW() - INTERVAL 6 DAY)
                    """);
        }
        // The same call the Autocomplete tab makes when it starts.
        assertEquals(1, new AutocompleteService(FileImporterIT::open).deleteExpiredPending());
        try (Connection conn = open()) {
            assertEquals(List.of(List.of("recent", "pair", 1)), pendingPairs(conn));
        }
    }

    @Test
    void recentTypedPairOutranksStaleOneWithHigherCount() throws SQLException {
        importText("Good morning. Good luck. Good job.", new FileDAO());
        try (Connection conn = open(); var statement = conn.createStatement()) {
            // Typed counts only, so the decay alone decides: 20 * 0.5^(30/14) is about 4.5,
            // 6 * 0.5^0 = 6, and 3 * 0.5^(2/14) is about 2.7.
            statement.executeUpdate("UPDATE word_pair SET count = 0");
            for (String update : List.of(
                    "SET p.user_count = 20, p.last_used = NOW() - INTERVAL 30 DAY WHERE t.text = 'morning'",
                    "SET p.user_count = 6, p.last_used = NOW() WHERE t.text = 'luck'",
                    "SET p.user_count = 3, p.last_used = NOW() - INTERVAL 2 DAY WHERE t.text = 'job'")) {
                statement.executeUpdate("UPDATE word_pair p JOIN word t ON t.word_id = p.to_word_id " + update);
            }
            assertEquals(List.of("luck", "morning", "job"), new WordPairDAO(new WordDAO())
                    .getFollowers(conn, "good").stream().map(f -> f.text()).toList());
        }
    }

    @Test
    void autocompleteFailureRollsBackEveryPairInTheCall() throws SQLException {
        seed();
        var before = snapshot();

        WordPairDAO failingPairs = new WordPairDAO(new WordDAO()) {
            @Override
            public void recordTypedPair(Connection conn, String from, String to) throws SQLException {
                super.recordTypedPair(conn, from, to);
                if (to.equals("talvex")) {
                    // Reaching here proves the first pair was already written in this transaction.
                    assertEquals(before, snapshot(), "Earlier pairs must still be uncommitted");
                    throw new SQLException("Intentional autocomplete failure");
                }
            }
        };
        AutocompleteService service = new AutocompleteService(FileImporterIT::open, failingPairs);

        SQLException error = assertThrows(SQLException.class, () -> service.recordPairs(
                List.of(List.of("zorvex", "glorp"), List.of("zorvex", "talvex"))));
        assertEquals("Intentional autocomplete failure", error.getMessage());
        assertEquals(before, snapshot());
    }

    // Paulo Nicart, added benchmark test for large word import performance
    /** One timed, rolled-back upsert of unique words, so tests can check results and report timing. */
    private record UpsertTiming(int wordCount, Map<String, Integer> ids, double elapsedMs) {
        double msPerWord() {
            return elapsedMs / wordCount;
        }
    }

    private UpsertTiming timeUpsert(int wordCount) throws SQLException {
        List<ImportedWordCounts> batch = new ArrayList<>(wordCount);
        for (int i = 0; i < wordCount; i++) {
            batch.add(new ImportedWordCounts("perf" + wordCount + "x" + i, 1, 1, 0));
        }
        try (Connection conn = open()) {
            conn.setAutoCommit(false);
            long start = System.nanoTime();
            Map<String, Integer> ids = new WordDAO().upsertCounts(conn, batch);
            double elapsedMs = (System.nanoTime() - start) / 1_000_000.0;
            conn.rollback(); // leave no database side effects
            return new UpsertTiming(wordCount, ids, elapsedMs);
        }
    }

    /** Always runs: checks correctness at several sizes and logs timings, but never fails on speed. */
    @Test
    void largeWordImportResolvesEveryWordId() throws SQLException {
        for (int wordCount : new int[] {5000, 10000, 20000}) {
            UpsertTiming timing = timeUpsert(wordCount);

            LOG.info(String.format("=== %d WORDS: %.2f ms total, %.4f ms per word ===",
                    wordCount, timing.elapsedMs(), timing.msPerWord()));

            assertEquals(wordCount, timing.ids().size(), "Every imported word should have an ID");
            assertEquals(wordCount, new HashSet<>(timing.ids().values()).size(),
                    "Word IDs should be distinct");
        }
    }

    /**
     * Opt-in performance check. Skipped unless run with -Dbenchmark=true, because the result
     * depends on database latency and machine load. Override the limit with
     * -Dbenchmark.maxMsPerWord=<value>.
     */
    @Test
    @EnabledIfSystemProperty(named = "benchmark", matches = "true")
    void largeWordImportStaysWithinTimeLimit() throws SQLException {
        double limit = Double.parseDouble(System.getProperty("benchmark.maxMsPerWord", "0.5"));
        for (int wordCount : new int[] {5000, 10000, 20000}) {
            UpsertTiming timing = timeUpsert(wordCount);
            assertTrue(timing.msPerWord() < limit,
                    String.format("%d words took %.4f ms per word (limit %.4f)",
                            wordCount, timing.msPerWord(), limit));
        }
    }

}