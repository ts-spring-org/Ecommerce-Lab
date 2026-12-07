package ms.identity.adapter.egress.persistence;

import static org.assertj.core.api.Assertions.assertThat;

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

import ms.identity.application.port.egress.OutboxRepositoryPort;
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

		assertThat(row.get("id")).isEqualTo(eventId);
		assertThat(row.get("event_type")).isEqualTo("USER_EMAIL_VERIFICATION_REQUESTED");
		assertThat(row.get("payload").toString()).contains("user@example.com");
	}

	@Test
	void shouldClaimPendingEvent() {
		final UUID eventId = insertPendingEvent();
		List<OutboxRepositoryPort.OutboxEvent> claimed = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)),
				25);

		assertThat(claimed).hasSize(1);
		assertThat(claimed.get(0).claimToken()).isNotNull();

		Map<String, Object> row = jdbcTemplate.queryForMap("SELECT * FROM outbox_events WHERE id = ?", eventId);

		assertThat(row.get("claim_token")).isNotNull();
		assertThat(row.get("claimed_until")).isNotNull();
	}

	@Test
	void shouldNotClaimFutureEvent() {
		insertEventWithNextAttempt(NOW.plus(Duration.ofHours(1)));

		List<OutboxRepositoryPort.OutboxEvent> claimed = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)),
				25);

		assertThat(claimed).isEmpty();
	}

	@Test
	void shouldNotClaimEventWithActiveLease() {
		insertLeasedEvent(NOW.plus(Duration.ofMinutes(10)));

		List<OutboxRepositoryPort.OutboxEvent> claimed = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)),
				25);

		assertThat(claimed).isEmpty();
	}

	@Test
	void shouldMarkEventPublished() {

		insertPendingEvent();

		OutboxRepositoryPort.OutboxEvent claimed = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 1)
				.get(0);

		boolean updated = repository.markPublished(claimed.id(), claimed.claimToken(), NOW);

		assertThat(updated).isTrue();

		Map<String, Object> row = jdbcTemplate.queryForMap("SELECT * FROM outbox_events WHERE id = ?", claimed.id());

		assertThat(row.get("published_at")).isNotNull();
		assertThat(row.get("claim_token")).isNull();
		assertThat(row.get("claimed_until")).isNull();

		assertThat(row.get("payload").toString()).isEqualTo("{}");
	}

	@Test
	void shouldRejectPublicationWithStaleToken() {

		insertPendingEvent();

		OutboxRepositoryPort.OutboxEvent claimed = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 1)
				.get(0);

		boolean updated = repository.markPublished(claimed.id(), UUID.randomUUID(), NOW);

		assertThat(updated).isFalse();
	}

	@Test
	void shouldRejectPublicationWhenLeaseExpired() {

		insertPendingEvent();

		OutboxRepositoryPort.OutboxEvent claimed = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 1)
				.get(0);

		boolean updated = repository.markPublished(claimed.id(), claimed.claimToken(), NOW.plus(Duration.ofHours(1)));

		assertThat(updated).isFalse();
	}

	@Test
	void shouldScheduleRetry() {

		insertPendingEvent();

		OutboxRepositoryPort.OutboxEvent claimed = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 1)
				.get(0);

		Instant nextAttempt = NOW.plus(Duration.ofMinutes(10));

		boolean updated = repository.scheduleRetry(claimed.id(), claimed.claimToken(), 3, nextAttempt, "smtp failure",
				NOW);

		assertThat(updated).isTrue();

		Map<String, Object> row = jdbcTemplate.queryForMap("SELECT * FROM outbox_events WHERE id = ?", claimed.id());

		assertThat(row.get("attempts")).isEqualTo(3);
		assertThat(row.get("last_error")).isEqualTo("smtp failure");
		assertThat(row.get("claim_token")).isNull();
		assertThat(row.get("claimed_until")).isNull();

		assertThat(((Timestamp) row.get("next_attempt_at")).toInstant())
				.isEqualTo(nextAttempt.truncatedTo(ChronoUnit.MILLIS));
	}

	@Test
	void shouldRejectRetryWithStaleToken() {

		insertPendingEvent();

		OutboxRepositoryPort.OutboxEvent claimed = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 1)
				.get(0);

		boolean updated = repository.scheduleRetry(claimed.id(), UUID.randomUUID(), 3, NOW.plusSeconds(60), "error",
				NOW);

		assertThat(updated).isFalse();
	}

	@Test
	void shouldContainOutboxPartialIndex() {

		List<String> indexes = jdbcTemplate.queryForList("""
				SELECT indexdef
				FROM pg_indexes
				WHERE schemaname = current_schema()
				  AND tablename = 'outbox_events'
				""", String.class);

		assertThat(indexes).anyMatch(index -> index.contains("published_at IS NULL"));
	}

	@Test
	void shouldRespectBatchLimit() {

		for (int i = 0; i < 30; i++) {
			insertPendingEvent();
		}

		List<OutboxRepositoryPort.OutboxEvent> claimed = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)),
				10);

		assertThat(claimed).hasSize(10);
	}

	@Test
	void shouldContainClaimColumns() {
		List<String> columns = jdbcTemplate.queryForList("""
				SELECT column_name
				FROM information_schema.columns
				WHERE table_schema = current_schema()
				  AND table_name = 'outbox_events'
				""", String.class);

		assertThat(columns).contains("claim_token");
		assertThat(columns).contains("claimed_until");
	}

	@Test
	void shouldRejectRetryWhenLeaseExpired() {

		insertPendingEvent();

		OutboxRepositoryPort.OutboxEvent claimed = repository.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 1)
				.get(0);

		boolean updated = repository.scheduleRetry(claimed.id(), claimed.claimToken(), 1, NOW.plusSeconds(2),
				"smtp failure", NOW.plus(Duration.ofHours(1)));

		assertThat(updated).isFalse();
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

		assertThat(secondClaim.id()).isEqualTo(eventId);
		assertThat(secondClaim.claimToken()).isNotEqualTo(firstClaim.claimToken());
		assertThat(publishedWithOldToken).isFalse();
		assertThat(publishedWithNewToken).isTrue();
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

		assertThat(secondClaim.claimToken()).isNotEqualTo(firstClaim.claimToken());

		boolean updated = repository.scheduleRetry(eventId, firstClaim.claimToken(), 1, NOW.plusSeconds(2),
				"stale worker error", NOW);

		assertThat(updated).isFalse();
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
