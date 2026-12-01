package edu.sentencebuilder.dao;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import edu.sentencebuilder.generator.Follower;
import edu.sentencebuilder.generator.WordStatsSource;
import edu.sentencebuilder.model.Word;
import edu.sentencebuilder.model.WordPair;

/**
 * Reads and writes the {@code word_pair} and {@code pending_pair} tables (including the
 * Autocomplete learning rules), and is the database-backed
 * {@link WordStatsSource} that generators use. SQL errors are rethrown as
 * {@link DataAccessException} because the interface methods cannot throw SQLException.
 * Must only be called from background threads.
 */
public class WordPairDAO implements WordStatsSource {

    // Autocomplete learning rules, kept together so they are easy to tune.

    /** Times a new pair must be typed before it moves from pending_pair into word_pair. */
    public static final int PROMOTE_THRESHOLD = 3;

    /** Pending pairs first seen more than this many days ago are deleted on startup. */
    public static final int PENDING_EXPIRY_DAYS = 7;

    /** Days after which a typed count weighs half as much when ranking followers. */
    public static final int HALF_LIFE_DAYS = 14;

    private final WordDAO wordDAO;

    public WordPairDAO(WordDAO wordDAO) {
        this.wordDAO = wordDAO;
    }

    @Override
    public List<Follower> getFollowers(String word) {
        try (Connection conn = Database.getConnection()) {
            return getFollowers(conn, word);
        } catch (SQLException e) {
            throw new DataAccessException(
                    "Could not load followers of '" + word + "'", e);
        }
    }

    /**
     * Loads followers without closing the caller's connection, best first: imported count plus
     * typed count, where the typed count halves every {@link #HALF_LIFE_DAYS} days since the
     * pair was last typed (no decay when it never was).
     */
    public List<Follower> getFollowers(Connection conn, String word)
            throws SQLException {

        String sql = """
                SELECT t.text, p.count, p.user_count
                FROM word_pair p
                JOIN word f ON f.word_id = p.from_word_id
                JOIN word t ON t.word_id = p.to_word_id
                WHERE f.text = ?
                ORDER BY p.count + p.user_count * COALESCE(
                        POW(0.5, TIMESTAMPDIFF(SECOND, p.last_used, NOW()) / (86400 * ?)), 1) DESC,
                    t.text
                """;

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, word);
            ps.setInt(2, HALF_LIFE_DAYS);
            List<Follower> result = new ArrayList<>();

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new Follower(
                            rs.getString(1),
                            rs.getInt(2),
                            rs.getInt(3)));
                }
            }

            return result;
        }
    }

    @Override
    public Optional<Word> getWord(String text) {
        try {
            return wordDAO.findByText(text);
        } catch (SQLException e) {
            throw new DataAccessException("Could not load word '" + text + "'", e);
        }
    }

    /**
     * Returns generator lookups scoped to the caller's connection.
     * Use only on its owning worker thread, before the caller closes the connection.
     */
    public WordStatsSource using(Connection conn) {
        return new WordStatsSource() {
            @Override
            public Optional<Word> getWord(String text) {
                try {
                    return wordDAO.findByText(conn, text);
                } catch (SQLException e) {
                    throw new DataAccessException("Could not load word '" + text + "'", e);
                }
            }

            @Override
            public List<Follower> getFollowers(String word) {
                try {
                    return WordPairDAO.this.getFollowers(conn, word);
                } catch (SQLException e) {
                    throw new DataAccessException("Could not load followers of '" + word + "'", e);
                }
            }
        };
    }

    //Aalvee
    // Saves imported word-pair records using the caller's transaction.
    // The importer resolves word IDs before calling this method.
    public void upsertCounts(
            Connection conn,
            List<WordPair> pairs) throws SQLException {

        String sql = """
                INSERT INTO word_pair (from_word_id, to_word_id, count)
                VALUES (?, ?, ?) AS incoming
                ON DUPLICATE KEY UPDATE
                    count = word_pair.count + incoming.count
                """;

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            // Each object supplies one database row; imports leave user_count unchanged.
            for (WordPair pair : pairs) {
                ps.setInt(1, pair.getFromWordId());
                ps.setInt(2, pair.getToWordId());
                ps.setInt(3, pair.getCount());
                ps.addBatch();
            }

            ps.executeBatch();
        }
    }
    

    /**
     * Learns one typed pair, using the caller's transaction. A pair already in word_pair gets
     * 1 more user_count and last_used = now. Any other pair is counted in pending_pair; once
     * typed {@link #PROMOTE_THRESHOLD} times it moves into word_pair (adding its words if
     * needed), so a one-off typo is never suggested. Leaves the connection open.
     */
    public void recordTypedPair(Connection conn, String from, String to) throws SQLException {
        String bumpSql = """
                UPDATE word_pair p
                JOIN word f ON f.word_id = p.from_word_id
                JOIN word t ON t.word_id = p.to_word_id
                SET p.user_count = p.user_count + 1, p.last_used = NOW()
                WHERE f.text = ? AND t.text = ?
                """;
        try (PreparedStatement ps = conn.prepareStatement(bumpSql)) {
            ps.setString(1, from);
            ps.setString(2, to);
            if (ps.executeUpdate() > 0) {
                return;
            }
        }

        String pendingSql = """
                INSERT INTO pending_pair (from_word, to_word) VALUES (?, ?) AS incoming
                ON DUPLICATE KEY UPDATE count = pending_pair.count + 1
                """;
        try (PreparedStatement ps = conn.prepareStatement(pendingSql)) {
            ps.setString(1, from);
            ps.setString(2, to);
            ps.executeUpdate();
        }
        int count;
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT count FROM pending_pair WHERE from_word = ? AND to_word = ?")) {
            ps.setString(1, from);
            ps.setString(2, to);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                count = rs.getInt(1);
            }
        }
        if (count < PROMOTE_THRESHOLD) {
            return;
        }

        // Words before pairs: the pair row needs both word IDs.
        int fromId = wordDAO.insertIfAbsent(conn, from);
        int toId = wordDAO.insertIfAbsent(conn, to);
        String promoteSql = """
                INSERT INTO word_pair (from_word_id, to_word_id, count, user_count, last_used)
                VALUES (?, ?, 0, ?, NOW()) AS incoming
                ON DUPLICATE KEY UPDATE
                    user_count = word_pair.user_count + incoming.user_count,
                    last_used = incoming.last_used
                """;
        try (PreparedStatement ps = conn.prepareStatement(promoteSql)) {
            ps.setInt(1, fromId);
            ps.setInt(2, toId);
            ps.setInt(3, count);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "DELETE FROM pending_pair WHERE from_word = ? AND to_word = ?")) {
            ps.setString(1, from);
            ps.setString(2, to);
            ps.executeUpdate();
        }
    }

    /**
     * Deletes pending pairs first seen more than {@link #PENDING_EXPIRY_DAYS} days ago, using
     * the caller's connection.
     *
     * @return how many pending pairs were deleted
     */
    public int deleteExpiredPending(Connection conn) throws SQLException {
        String sql = "DELETE FROM pending_pair WHERE first_seen < NOW() - INTERVAL ? DAY";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, PENDING_EXPIRY_DAYS);
            return ps.executeUpdate();
        }
    }
}
