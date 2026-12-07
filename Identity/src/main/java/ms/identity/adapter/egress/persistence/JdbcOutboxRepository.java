package ms.identity.adapter.egress.persistence;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import ms.identity.application.port.egress.OutboxRepositoryPort;

@Repository
public class JdbcOutboxRepository implements OutboxRepositoryPort {
	private final JdbcTemplate jdbc;

	public JdbcOutboxRepository(final JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public void enqueue(final UUID id, final String aggregateType, final UUID aggregateId, final String eventType,
			final String payload, final Instant occurredAt) {
		jdbc.update("""
				INSERT INTO outbox_events (
						id,
						aggregate_type,
						aggregate_id,
						event_type, payload,
						occurred_at,
						next_attempt_at
						)
				VALUES (?, ?, ?, ?, ?::jsonb, ?, ?)
				""", id, aggregateType, aggregateId, eventType, payload, JdbcConverters.toTimestamp(occurredAt),
				JdbcConverters.toTimestamp(occurredAt));
	}

	@Override
	@Transactional
	public List<OutboxEvent> claimPending(final Instant now, final Instant claimedUntil, final int limit) {
		return jdbc.query("""
				WITH candidates AS(
					SELECT id
					FROM outbox_events
					WHERE published_at IS NULL
						AND next_attempt_at <= ?
						AND (claimed_until IS NULL OR claimed_until <= ?)
					ORDER BY occurred_at
					LIMIT ?
					FOR UPDATE SKIP LOCKED
				)
				UPDATE outbox_events AS event
				SET claim_token = gen_random_uuid(),
					claimed_until = ?
				FROM candidates
				WHERE event.id = candidates.id
				RETURNING
					event.id,
					event.event_type,
					event.payload::text AS payload,
					event.attempts,
					event.claim_token
				""",
				(rs, row) -> new OutboxEvent(rs.getObject("id", UUID.class), rs.getString("event_type"),
						rs.getString("payload"), rs.getInt("attempts"), rs.getObject("claim_token", UUID.class)),
				JdbcConverters.toTimestamp(now), JdbcConverters.toTimestamp(now), limit,
				JdbcConverters.toTimestamp(claimedUntil));
	}

	@Override
	@Transactional
	public boolean markPublished(final UUID id, final UUID claimToken, final Instant at) {
		int updated = jdbc.update("""
				UPDATE outbox_events
				SET published_at = ?,
					payload = '{}'::jsonb,
					claim_token = NULL,
					claimed_until = NULL
				WHERE id = ?
				AND claim_token = ?
				AND claimed_until > ?
				AND published_at IS NULL
				""", JdbcConverters.toTimestamp(at), id, claimToken, JdbcConverters.toTimestamp(at));
		return updated == 1;
	}

	@Override
	@Transactional
	public boolean scheduleRetry(final UUID id, final UUID claimToken, final int attempts, final Instant nextAttempt,
			final String error, final Instant current_time) {
		String safeError = error == null ? null : error.substring(0, Math.min(1000, error.length()));

		int updated = jdbc.update("""
				UPDATE outbox_events
				SET attempts = ?,
					next_attempt_at = ?,
					last_error = ?,
					claim_token = NULL,
					claimed_until = NULL
				WHERE id = ?
					AND claim_token = ?
					AND claimed_until > ?
					AND published_at IS NULL
				""", attempts, 
				JdbcConverters.toTimestamp(nextAttempt), 
				safeError, 
				id,
				claimToken, 
				JdbcConverters.toTimestamp(current_time));

		return updated == 1;
	}
}
