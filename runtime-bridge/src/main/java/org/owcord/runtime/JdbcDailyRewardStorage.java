package org.owcord.runtime;

import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;

/** Autocommit insert protected by the database's primary key; no read-then-write race. */
final class JdbcDailyRewardStorage implements DailyRewardStorage {
    private final String dialect, url;
    private final Properties properties;
    JdbcDailyRewardStorage(String dialect, String url, String user, String password) {
        this.dialect = dialect;
        this.url = url;
        properties = new Properties();
        if (user != null) properties.setProperty("user", user);
        if (password != null) properties.setProperty("password", password);
        try (Connection c = connect(); Statement s = c.createStatement()) {
            s.executeUpdate("CREATE TABLE IF NOT EXISTS owcord_daily_records (" +
                "record_key VARCHAR(300) PRIMARY KEY, payload TEXT NOT NULL)");
        } catch (SQLException e) {
            throw failure("initialize", e);
        }
    }
    private Connection connect() throws SQLException {
        Connection c = DriverManager.getConnection(url, properties);
        try {
            if (dialect.equals("sqlite")) {
                try (Statement s = c.createStatement()) {
                    s.execute("PRAGMA busy_timeout = 10000");
                }
            }
            return c;
        } catch (SQLException e) {
            try { c.close(); } catch (SQLException ignored) {}
            throw e;
        }
    }
    // Hex keeps identifiers case-sensitive even on case-insensitive SQL collations.
    private static String key(String value) {
        return HexFormat.of().formatHex(value.getBytes(StandardCharsets.UTF_8));
    }
    private static IllegalStateException failure(String operation, SQLException e) {
        // Driver messages/causes may include passwords, URLs or payloads.
        return new IllegalStateException("Daily SQL storage " + operation + " failed (code " + e.getErrorCode() + ")");
    }
    @Override public Reservation reserve(String key, String json) {
        String insert = "INSERT INTO owcord_daily_records (record_key, payload) VALUES (?, ?)";
        boolean conflictClause = dialect.equals("postgresql") || dialect.equals("sqlite");
        if (conflictClause) insert += " ON CONFLICT (record_key) DO NOTHING";
        try (Connection c = connect(); PreparedStatement s = c.prepareStatement(insert)) {
            s.setString(1, key(key));
            s.setString(2, json);
            if (s.executeUpdate() == 1) return new Reservation(true, json);
        } catch (SQLException e) {
            // MySQL/MariaDB duplicate key; do not treat unrelated integrity or
            // connectivity failures as duplicates, or retry ambiguous inserts.
            if (conflictClause || e.getErrorCode() != 1062 || !"23000".equals(e.getSQLState()))
                throw failure("reserve", e);
        }
        String existing = get(key);
        if (existing == null) throw new IllegalStateException("Daily SQL reservation conflict without record");
        return new Reservation(false, existing);
    }
    @Override public boolean supportsLimitedStock() { return dialect.equals("sqlite"); }

    @Override public Reservation reserveLimited(String recordKey, String json, String prefix, String reward, int limit) {
        if (!supportsLimitedStock()) throw new UnsupportedOperationException("Limited stock requires SQLite storage");
        if (limit < 1) throw new IllegalArgumentException("Invalid stock limit");
        // A single SQLite write statement serializes the availability check and insert.
        // Count existing immutable claims, including ones from older releases.
        String sql = "INSERT INTO owcord_daily_records(record_key,payload) SELECT ?,? WHERE " +
            "(SELECT COUNT(*) FROM owcord_daily_records WHERE record_key LIKE ? AND json_extract(payload,'$.reward')=?) < ? " +
            "ON CONFLICT(record_key) DO NOTHING";
        try (Connection c = connect(); PreparedStatement s = c.prepareStatement(sql)) {
            s.setString(1,key(recordKey)); s.setString(2,json);
            s.setString(3,key(prefix)+"%"); s.setString(4,reward); s.setInt(5,limit);
            if (s.executeUpdate()==1) return new Reservation(true,json);
        } catch (SQLException e) { throw failure("limited reserve",e); }
        String existing = get(recordKey);
        return existing == null ? null : new Reservation(false,existing);
    }

    @Override public String settleLimited(String prefix, String guild, String campaign, String deadline,
                                         String reward, int limit, String stamp, String asOf) {
        if (!supportsLimitedStock()) throw new UnsupportedOperationException("Deadline settlement requires SQLite");
        if (limit < 1) throw new IllegalArgumentException("Invalid stock limit");
        // A single SQLite write chooses a participant and consumes one unit, including legacy wins.
        // Prefer participants with fewer wins of this prize; randomize ties.
        String sql = "WITH params(prefix,guild,campaign,deadline,reward,qty,stamp,asof) AS (VALUES(?,?,?,?,?,?,?,?)), records AS (SELECT payload FROM owcord_daily_records,params WHERE record_key LIKE lower(hex(prefix)) || '%'), stock AS (SELECT count(*) AS used FROM records,params WHERE json_extract(payload,'$.reward')=reward), participants AS (SELECT json_extract(payload,'$.user_id') AS uid,SUM(CASE WHEN json_extract(payload,'$.reward')=reward THEN 1 ELSE 0 END) AS wins FROM records,params WHERE json_extract(payload,'$.date')<=deadline GROUP BY uid HAVING SUM(CASE WHEN COALESCE(json_extract(payload,'$.bonus'),0)=0 THEN 1 ELSE 0 END)>0 ORDER BY wins,random() LIMIT 1) INSERT INTO owcord_daily_records(record_key,payload) SELECT lower(hex(prefix || uid || '/' || deadline || '~bonus~' || hex(reward) || '/' || (used+1))),json_object('guild_id',guild,'user_id',uid,'campaign',campaign,'date',deadline,'reward',reward,'claimed_at',stamp,'bonus',json('true')) FROM params,stock,participants WHERE used<qty AND asof>deadline ON CONFLICT(record_key) DO NOTHING RETURNING payload";
        try (Connection c = connect(); PreparedStatement s = c.prepareStatement(sql)) {
            s.setString(1,prefix); s.setString(2,guild); s.setString(3,campaign);
            s.setString(4,deadline); s.setString(5,reward); s.setInt(6,limit);
            s.setString(7,stamp); s.setString(8,asOf);
            try (ResultSet rows = s.executeQuery()) {
                String result = rows.next() ? rows.getString(1) : null;
                if (rows.next()) throw new IllegalStateException("Unexpected multiple settlement records");
                return result;
            }
        } catch (SQLException e) { throw failure("deadline settlement",e); }
    }

    @Override public String get(String key) {
        try (Connection c = connect(); PreparedStatement s = c.prepareStatement(
                "SELECT payload FROM owcord_daily_records WHERE record_key = ?")) {
            s.setString(1, key(key));
            try (ResultSet rows = s.executeQuery()) {
                return rows.next() ? rows.getString(1) : null;
            }
        } catch (SQLException e) { throw failure("read", e); }
    }
    @Override public List<String> history(String prefix, LocalDate first, LocalDate last) {
        try (Connection c = connect(); PreparedStatement s = c.prepareStatement(
                "SELECT payload FROM owcord_daily_records WHERE record_key >= ? AND record_key <= ? ORDER BY record_key")) {
            s.setString(1, key(prefix + first));
            s.setString(2, key(prefix + last) + (dialect.equals("sqlite") ? "ff" : ""));
            List<String> result = new ArrayList<>();
            try (ResultSet rows = s.executeQuery()) {
                while (rows.next()) result.add(rows.getString(1));
            }
            return result;
        } catch (SQLException e) { throw failure("history", e); }
    }
}
