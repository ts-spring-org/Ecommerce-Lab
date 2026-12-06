package ms.identity.adapter.egress.persistence;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import ms.identity.application.port.egress.EmailVerificationRepositoryPort;

@Repository
public class JdbcEmailVerificationRepository implements EmailVerificationRepositoryPort {
	private final JdbcTemplate jdbc;

	public JdbcEmailVerificationRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public void invalidateOutstanding(final UUID userId, final Instant at) {
		final String query = """
				UPDATE email_verification_tokens
				SET consumed_at=?
				WHERE user_id=? AND consumed_at IS NULL
				""";
		jdbc.update(query, JdbcConverters.toTimestamp(at), userId);
	}

	@Override
	public void insert(final UUID id, final UUID userId, final String hash, final Instant created,
			final Instant expires) {
		final String query = """
				INSERT INTO EMAIL_VERIFICATION_TOKENS
				(ID, USER_ID, TOKEN_HASH, CREATED_AT, EXPIRES_AT)
				VALUES (?,?,?,?,?)
				""";
		jdbc.update(query, id, userId, hash, JdbcConverters.toTimestamp(created), JdbcConverters.toTimestamp(expires));
	}

	@Override
	public Optional<VerificationToken> findByHashForUpdate(final String hash) {
		final String query = """
				SELECT id, user_id,expires_at,consumed_at
				FROM email_verification_tokens
				WHERE token_hash=?
				FOR UPDATE
				""";
		return jdbc.query(query,
				(rs, row) -> new VerificationToken(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class),
						rs.getTimestamp("expires_at").toInstant(),
						rs.getTimestamp("consumed_at") == null ? null : rs.getTimestamp("consumed_at").toInstant()),
				hash).stream().findFirst();
	}

	@Override
	public void consume(final UUID id, final Instant at) {
		final String query = """
				UPDATE email_verification_tokens
				SET consumed_at=?
				WHERE id=? AND consumed_at IS NULL
				""";
		int rows = jdbc.update(query, JdbcConverters.toTimestamp(at), id);
		if (rows != 1)
			throw new IllegalStateException("Verification token was already consumed");
	}
}
