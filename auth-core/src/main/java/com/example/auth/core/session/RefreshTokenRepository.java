package com.example.auth.core.session;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import com.example.auth.core.model.SessionView;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/**
 * 刷新令牌会话仓储，全部使用显式 SQL。
 */
@RequiredArgsConstructor
public class RefreshTokenRepository {

    private static final String COLUMNS = """
            id, token_hash, family_id, user_id, client_id, device_id, device_name, ip, user_agent,
            create_time, idle_expires_at, absolute_expires_at, used_at, replaced_by_hash, revoked_at, revoke_reason
            """;

    private static final RowMapper<RefreshRow> ROW_MAPPER = RefreshTokenRepository::mapRow;

    private final JdbcTemplate jdbcTemplate;

    public void insert(RefreshRow row) {
        jdbcTemplate.update("""
                        INSERT INTO auth_refresh_token
                        (id, token_hash, family_id, user_id, client_id, device_id, device_name, ip, user_agent,
                         idle_expires_at, absolute_expires_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                row.id(), row.tokenHash(), row.familyId(), row.userId(), row.clientId(), row.deviceId(),
                row.deviceName(), row.ip(), row.userAgent(), timestamp(row.idleExpiresAt()),
                timestamp(row.absoluteExpiresAt()));
    }

    public RefreshRow selectForUpdate(String tokenHash) {
        List<RefreshRow> rows = jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM auth_refresh_token WHERE token_hash = ? FOR UPDATE",
                ROW_MAPPER, tokenHash);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public RefreshRow findByHash(String tokenHash) {
        List<RefreshRow> rows = jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM auth_refresh_token WHERE token_hash = ?",
                ROW_MAPPER, tokenHash);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public RefreshRow findFamily(String familyId) {
        List<RefreshRow> rows = jdbcTemplate.query(
                "SELECT " + COLUMNS + " FROM auth_refresh_token WHERE family_id = ? ORDER BY create_time ASC LIMIT 1",
                ROW_MAPPER, familyId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public boolean markUsed(String tokenHash, Instant usedAt) {
        return jdbcTemplate.update("""
                        UPDATE auth_refresh_token SET used_at = ?, last_used_at = ?
                        WHERE token_hash = ? AND used_at IS NULL
                        """,
                timestamp(usedAt), timestamp(usedAt), tokenHash) > 0;
    }

    public void markReplaced(String tokenHash, String replacedByHash) {
        jdbcTemplate.update("UPDATE auth_refresh_token SET replaced_by_hash = ? WHERE token_hash = ?",
                replacedByHash, tokenHash);
    }

    public int revokeFamily(String familyId, String reason, Instant now) {
        return jdbcTemplate.update("""
                        UPDATE auth_refresh_token SET revoked_at = ?, revoke_reason = ?
                        WHERE family_id = ? AND revoked_at IS NULL
                        """,
                timestamp(now), reason, familyId);
    }

    public int revokeFamilyExcept(Long userId, String keepFamilyId, String reason, Instant now) {
        return jdbcTemplate.update("""
                        UPDATE auth_refresh_token SET revoked_at = ?, revoke_reason = ?
                        WHERE user_id = ? AND family_id <> ? AND revoked_at IS NULL
                        """,
                timestamp(now), reason, userId, keepFamilyId);
    }

    public int revokeAll(Long userId, String reason, Instant now) {
        return jdbcTemplate.update("""
                        UPDATE auth_refresh_token SET revoked_at = ?, revoke_reason = ?
                        WHERE user_id = ? AND revoked_at IS NULL
                        """,
                timestamp(now), reason, userId);
    }

    public boolean revokeOne(Long userId, String familyId, String reason, Instant now) {
        return jdbcTemplate.update("""
                        UPDATE auth_refresh_token SET revoked_at = ?, revoke_reason = ?
                        WHERE user_id = ? AND family_id = ? AND revoked_at IS NULL
                        """,
                timestamp(now), reason, userId, familyId) > 0;
    }

    public int countActiveFamilies(Long userId, String clientId, Instant now) {
        Integer count = jdbcTemplate.queryForObject("""
                        SELECT COUNT(DISTINCT family_id) FROM auth_refresh_token
                        WHERE user_id = ? AND client_id = ? AND revoked_at IS NULL AND absolute_expires_at > ?
                        """,
                Integer.class, userId, clientId, timestamp(now));
        return count == null ? 0 : count;
    }

    public String findOldestActiveFamily(Long userId, String clientId, Instant now) {
        List<String> rows = jdbcTemplate.query("""
                        SELECT family_id FROM auth_refresh_token
                        WHERE user_id = ? AND client_id = ? AND revoked_at IS NULL AND absolute_expires_at > ?
                        GROUP BY family_id ORDER BY MIN(create_time) ASC LIMIT 1
                        """,
                (rs, rowNum) -> rs.getString(1), userId, clientId, timestamp(now));
        return rows.isEmpty() ? null : rows.get(0);
    }

    public List<String> listActiveFamilyIds(Long userId, Instant now) {
        return jdbcTemplate.query("""
                        SELECT DISTINCT family_id FROM auth_refresh_token
                        WHERE user_id = ? AND revoked_at IS NULL AND absolute_expires_at > ?
                        """,
                (rs, rowNum) -> rs.getString(1), userId, timestamp(now));
    }

    public List<SessionView> listActiveSessions(Long userId, String clientId, Instant now) {
        return jdbcTemplate.query("""
                        SELECT family_id, device_name, ip, COALESCE(last_used_at, create_time) AS used_time
                        FROM auth_refresh_token
                        WHERE user_id = ? AND client_id = ? AND used_at IS NULL AND revoked_at IS NULL
                          AND absolute_expires_at > ?
                        ORDER BY create_time DESC
                        """,
                (rs, rowNum) -> new SessionView(rs.getString("family_id"), rs.getString("device_name"),
                        rs.getString("ip"), instant(rs, "used_time")),
                userId, clientId, timestamp(now));
    }

    public int deleteExpired(Instant cutoff, int limit) {
        return jdbcTemplate.update("DELETE FROM auth_refresh_token WHERE absolute_expires_at < ? LIMIT ?",
                timestamp(cutoff), limit);
    }

    private static RefreshRow mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new RefreshRow(
                rs.getLong("id"),
                rs.getString("token_hash"),
                rs.getString("family_id"),
                rs.getLong("user_id"),
                rs.getString("client_id"),
                rs.getString("device_id"),
                rs.getString("device_name"),
                rs.getString("ip"),
                rs.getString("user_agent"),
                instant(rs, "create_time"),
                instant(rs, "idle_expires_at"),
                instant(rs, "absolute_expires_at"),
                instant(rs, "used_at"),
                rs.getString("replaced_by_hash"),
                instant(rs, "revoked_at"),
                rs.getString("revoke_reason"));
    }

    private static Timestamp timestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
