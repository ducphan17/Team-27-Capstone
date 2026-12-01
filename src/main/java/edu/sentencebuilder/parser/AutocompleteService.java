// Tien Phan

package edu.sentencebuilder.parser;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

import edu.sentencebuilder.dao.Database;
import edu.sentencebuilder.dao.WordDAO;
import edu.sentencebuilder.dao.WordPairDAO;
import edu.sentencebuilder.model.Word;

/**
 * Saves word pairs the user typed on the Autocomplete tab, independently of JavaFX, using
 * the learning rules in {@link WordPairDAO#recordTypedPair}. Imported counts are never
 * changed. All writes for one call commit together or not at all.
 */
public final class AutocompleteService {

    private final CorpusService.ConnectionFactory connections;
    private final WordPairDAO pairs;

    public AutocompleteService() {
        this(Database::getConnection);
    }

    public AutocompleteService(CorpusService.ConnectionFactory connections) {
        this(connections, new WordPairDAO(new WordDAO()));
    }

    // Tests inject DAO failures while exercising this exact transaction implementation.
    AutocompleteService(CorpusService.ConnectionFactory connections, WordPairDAO pairs) {
        this.connections = connections;
        this.pairs = pairs;
    }

    /**
     * Records typed pairs, in order, in one transaction.
     *
     * @param typedPairs lists of exactly two lowercase words: (previous word, finished word)
     * @throws IllegalArgumentException if any word exceeds the length limit; nothing is saved
     * @throws SQLException only if nothing was committed, so retrying never counts twice
     */
    public void recordPairs(List<List<String>> typedPairs) throws SQLException {
        // Reject oversized words before opening a connection, as the importer does.
        typedPairs.forEach(pair -> pair.forEach(Word::validateTextLength));
        if (typedPairs.isEmpty()) {
            return;
        }

        Connection conn = connections.open();
        try {
            conn.setAutoCommit(false);
            for (List<String> pair : typedPairs) {
                pairs.recordTypedPair(conn, pair.get(0), pair.get(1));
            }
            conn.commit();
        } catch (SQLException | RuntimeException error) {
            try {
                conn.rollback();
            } catch (SQLException rollbackError) {
                error.addSuppressed(rollbackError);
            }
            try {
                conn.close();
            } catch (SQLException closeError) {
                error.addSuppressed(closeError);
            }
            throw error;
        }
        // The counts are committed. A failure to close must not report a failed save:
        // the caller would retry it and count every pair twice.
        try {
            conn.close();
        } catch (SQLException ignored) {
            // Nothing to undo; the driver discards the broken connection.
        }
    }

    /**
     * Deletes pending pairs older than {@link WordPairDAO#PENDING_EXPIRY_DAYS} days.
     *
     * @return how many were deleted
     */
    public int deleteExpiredPending() throws SQLException {
        try (Connection conn = connections.open()) {
            return pairs.deleteExpiredPending(conn);
        }
    }
}
