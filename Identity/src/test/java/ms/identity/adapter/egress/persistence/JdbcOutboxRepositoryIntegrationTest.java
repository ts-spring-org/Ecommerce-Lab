package ms.identity.adapter.egress.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;

import ms.identity.application.port.egress.OutboxRepositoryPort;
import ms.identity.application.port.egress.OutboxRepositoryPort.OutboxEvent;
import ms.identity.integration.AbstractIntegrationTest;

public class JdbcOutboxRepositoryIntegrationTest extends AbstractIntegrationTest {
	@Autowired
	private JdbcOutboxRepository repository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private static final Instant NOW = Instant.parse("2026-11-20T10:00:00Z");
	private static final UUID AGGREGATED_ID = UUID.fromString("e89b12d3-123e-4567-a456-420014174000");

	@BeforeEach
	void cleanDatabase() {
		jdbcTemplate.update("DELETE FROM outbox_events");
	}

	@Test
	void shouldPersistOutboxEvent() {
		final UUID eventId = UUID.randomUUID();
		repository.enqueue(eventId, "USER", AGGREGATED_ID, "USER_EMAIL_VERIFICATION_REQUESTED", """
				{
				  "email":"user@example.com"
				}
				""", NOW);

		Map<String, Object> row = jdbcTemplate.queryForMap("SELECT * FROM outbox_events WHERE id = ?", eventId);

		assertEquals(row.get("id"), eventId);
		assertEquals(row.get("event_type"), "USER_EMAIL_VERIFICATION_REQUESTED");
		assertTrue(row.get("payload").toString().contains("user@example.com"));
	}

	@Test
	void shouldClaimPendingEvent() {
		final UUID eventId = insertPendingEvent();
		List<OutboxRepositoryPort.OutboxEvent> claimed = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)),
				25);

		assertEquals(claimed.size(), 1);
		assertNotNull(claimed.get(0).claimToken());

		Map<String, Object> row = jdbcTemplate.queryForMap("SELECT * FROM outbox_events WHERE id = ?", eventId);

		assertNotNull(row.get("claim_token"));
		assertNotNull(row.get("claimed_until"));
	}

	@Test
	void shouldNotClaimFutureEvent() {
		insertEventWithNextAttempt(NOW.plus(Duration.ofHours(1)));

		List<OutboxRepositoryPort.OutboxEvent> claimed = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)),
				25);

		assertEquals(claimed.size(), 0);
	}

	@Test
	void shouldNotClaimEventWithActiveLease() {
		insertLeasedEvent(NOW.plus(Duration.ofMinutes(10)));

		List<OutboxRepositoryPort.OutboxEvent> claimed = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)),
				25);

		assertEquals(claimed.size(), 0);
	}

	@Test
	void shouldMarkEventPublished() {

		insertPendingEvent();

		OutboxRepositoryPort.OutboxEvent claimed = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 1)
				.get(0);

		boolean updated = repository.markPublished(claimed.id(), claimed.claimToken(), NOW);

		assertTrue(updated);

		Map<String, Object> row = jdbcTemplate.queryForMap("SELECT * FROM outbox_events WHERE id = ?", claimed.id());

		assertNotNull(row.get("published_at"));
		assertNull(row.get("claim_token"));
		assertNull(row.get("claimed_until"));

		assertEquals(row.get("payload").toString(), "{}");
	}

	@Test
	void shouldRejectPublicationWithStaleToken() {

		insertPendingEvent();

		OutboxRepositoryPort.OutboxEvent claimed = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 1)
				.get(0);

		boolean updated = repository.markPublished(claimed.id(), UUID.randomUUID(), NOW);

		assertFalse(updated);
	}

	@Test
	void shouldRejectPublicationWhenLeaseExpired() {

		insertPendingEvent();

		OutboxRepositoryPort.OutboxEvent claimed = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 1)
				.get(0);

		boolean updated = repository.markPublished(claimed.id(), claimed.claimToken(), NOW.plus(Duration.ofHours(1)));

		assertFalse(updated);
	}

	@Test
	void shouldScheduleRetry() {

		insertPendingEvent();

		OutboxRepositoryPort.OutboxEvent claimed = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 1)
				.get(0);

		Instant nextAttempt = NOW.plus(Duration.ofMinutes(10));

		boolean updated = repository.scheduleRetry(claimed.id(), claimed.claimToken(), 3, nextAttempt, "smtp failure",
				NOW);

		assertTrue(updated);

		Map<String, Object> row = jdbcTemplate.queryForMap("SELECT * FROM outbox_events WHERE id = ?", claimed.id());

		assertEquals(row.get("attempts"), 3);
		assertEquals(row.get("last_error"), "smtp failure");
		assertNull(row.get("claim_token"));
		assertNull(row.get("claimed_until"));

		assertEquals(((Timestamp) row.get("next_attempt_at")).toInstant(), nextAttempt.truncatedTo(ChronoUnit.MILLIS));
	}

	@Test
	void shouldRejectRetryWithStaleToken() {

		insertPendingEvent();

		OutboxRepositoryPort.OutboxEvent claimed = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 1)
				.get(0);

		boolean updated = repository.scheduleRetry(claimed.id(), UUID.randomUUID(), 3, NOW.plusSeconds(60), "error",
				NOW);

		assertFalse(updated);
	}

	@Test
	void shouldContainOutboxPartialIndex() {

		List<String> indexes = jdbcTemplate.queryForList("""
				SELECT indexdef
				FROM pg_indexes
				WHERE schemaname = current_schema()
				  AND tablename = 'outbox_events'
				""", String.class);

		assertTrue(indexes.stream().anyMatch(index -> index.contains("published_at IS NULL")));
	}

	@Test
	void shouldRespectBatchLimit() {

		for (int i = 0; i < 30; i++) {
			insertPendingEvent();
		}

		List<OutboxRepositoryPort.OutboxEvent> claimed = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)),
				10);

		assertEquals(claimed.size(), 10);
	}

	@Test
	void shouldContainClaimColumns() {
		List<String> columns = jdbcTemplate.queryForList("""
				SELECT column_name
				FROM information_schema.columns
				WHERE table_schema = current_schema()
				  AND table_name = 'outbox_events'
				""", String.class);

		assertTrue(columns.contains("claim_token"));
		assertTrue(columns.contains("claimed_until"));
	}

	@Test
	void shouldRejectRetryWhenLeaseExpired() {

		insertPendingEvent();

		OutboxRepositoryPort.OutboxEvent claimed = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 1)
				.get(0);

		boolean updated = repository.scheduleRetry(claimed.id(), claimed.claimToken(), 1, NOW.plusSeconds(2),
				"smtp failure", NOW.plus(Duration.ofHours(1)));

		assertFalse(updated);
	}

	@Test
	void shouldReclaimEventWithNewClaimTokenAfterLeaseExpiration() {
		final UUID eventId = insertPendingEvent();

		final OutboxRepositoryPort.OutboxEvent firstClaim = repository
				.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 1).get(0);

		jdbcTemplate.update("""
				UPDATE outbox_events
				SET claimed_until = ?
				WHERE id = ?
				""", Timestamp.from(NOW.minusSeconds(1)), eventId);

		OutboxRepositoryPort.OutboxEvent secondClaim = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 1)
				.get(0);

		boolean publishedWithOldToken = repository.markPublished(eventId, firstClaim.claimToken(), NOW);
		boolean publishedWithNewToken = repository.markPublished(eventId, secondClaim.claimToken(), NOW);

		assertEquals(secondClaim.id(), eventId);
		assertNotEquals(secondClaim.claimToken(), firstClaim.claimToken());
		assertFalse(publishedWithOldToken);
		assertTrue(publishedWithNewToken);
	}

	@Test
	void shouldRejectRetryFromPreviousClaimAfterEventIsReclaimed() {
		UUID eventId = insertPendingEvent();

		OutboxRepositoryPort.OutboxEvent firstClaim = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 1)
				.get(0);

		jdbcTemplate.update("""
				UPDATE outbox_events
				SET claimed_until = ?
				WHERE id = ?
				""", Timestamp.from(NOW.minusSeconds(1)), eventId);

		OutboxRepositoryPort.OutboxEvent secondClaim = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 1)
				.get(0);

		assertNotEquals(secondClaim.claimToken(), firstClaim.claimToken());

		boolean updated = repository.scheduleRetry(eventId, firstClaim.claimToken(), 1, NOW.plusSeconds(2),
				"stale worker error", NOW);

		assertFalse(updated);
	}

	@Test
	void shouldSkipLockedEventAndClaimNextAvailableEvent() throws Exception {

		UUID firstEventId = UUID.randomUUID();
		UUID secondEventId = UUID.randomUUID();

		jdbcTemplate.update("""
				INSERT INTO outbox_events(
				    id,
				    aggregate_type,
				    aggregate_id,
				    event_type,
				    payload,
				    occurred_at,
				    next_attempt_at,
				    attempts
				)
				VALUES(
				    ?,
				    'USER',
				    ?,
				    'USER_EMAIL_VERIFICATION_REQUESTED',
				    '{}'::jsonb,
				    ?,
				    ?,
				    0
				)
				""", firstEventId, UUID.randomUUID(), Timestamp.from(NOW.minusSeconds(10)),
				Timestamp.from(NOW.minusSeconds(10)));

		jdbcTemplate.update("""
				INSERT INTO outbox_events(
				    id,
				    aggregate_type,
				    aggregate_id,
				    event_type,
				    payload,
				    occurred_at,
				    next_attempt_at,
				    attempts
				)
				VALUES(
				    ?,
				    'USER',
				    ?,
				    'USER_EMAIL_VERIFICATION_REQUESTED',
				    '{}'::jsonb,
				    ?,
				    ?,
				    0
				)
				""", secondEventId, UUID.randomUUID(), Timestamp.from(NOW.minusSeconds(5)),
				Timestamp.from(NOW.minusSeconds(5)));

		Connection lockingConnection = DataSourceUtils.getConnection(jdbcTemplate.getDataSource());

		lockingConnection.setAutoCommit(false);

		PreparedStatement statement = lockingConnection.prepareStatement("""
				SELECT id
				FROM outbox_events
				WHERE id = ?
				FOR UPDATE
				""");

		statement.setObject(1, firstEventId);

		statement.executeQuery();

		List<OutboxEvent> claimed;

		try {
			claimed = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 1);

			assertEquals(claimed.size(), 1);

			assertEquals(claimed.get(0).id(), secondEventId);

		} finally {
			lockingConnection.rollback();
			lockingConnection.close();
		}

		List<OutboxEvent> reclaimed = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 1);

		assertEquals(reclaimed.size(), 1);

		assertEquals(reclaimed.get(0).id(), firstEventId);
	}

	private UUID insertPendingEvent() {
		final UUID id = UUID.randomUUID();
		jdbcTemplate.update("""
				INSERT INTO outbox_events(
				    id,
				    aggregate_type,
				    aggregate_id,
				    event_type,
				    payload,
				    occurred_at,
				    next_attempt_at,
				    attempts
				)
				VALUES(
				    ?,
				    'USER',
				    ?,
				    'USER_EMAIL_VERIFICATION_REQUESTED',
				    '{}'::jsonb,
				    ?,
				    ?,
				    0
				)
				""", id, UUID.randomUUID(), Timestamp.from(NOW), Timestamp.from(NOW));

		return id;
	}

	private void insertEventWithNextAttempt(Instant nextAttempt) {
		jdbcTemplate.update("""
				INSERT INTO outbox_events(
				    id,
				    aggregate_type,
				    aggregate_id,
				    event_type,
				    payload,
				    occurred_at,
				    next_attempt_at
				)
				VALUES(
				    ?,
				    'USER',
				    ?,
				    'USER_EMAIL_VERIFICATION_REQUESTED',
				    '{}'::jsonb,
				    ?,
				    ?
				)
				""", UUID.randomUUID(), UUID.randomUUID(), Timestamp.from(NOW), Timestamp.from(nextAttempt));
	}

	private void insertLeasedEvent(Instant claimedUntil) {
		jdbcTemplate.update("""
				INSERT INTO outbox_events(
				    id,
				    aggregate_type,
				    aggregate_id,
				    event_type,
				    payload,
				    occurred_at,
				    next_attempt_at,
				    claim_token,
				    claimed_until
				)
				VALUES(
				    ?,
				    'USER',
				    ?,
				    'USER_EMAIL_VERIFICATION_REQUESTED',
				    '{}'::jsonb,
				    ?,
				    ?,
				    ?,
				    ?
				)
				""", UUID.randomUUID(), UUID.randomUUID(), Timestamp.from(NOW), Timestamp.from(NOW), UUID.randomUUID(),
				Timestamp.from(claimedUntil));
	}
}
