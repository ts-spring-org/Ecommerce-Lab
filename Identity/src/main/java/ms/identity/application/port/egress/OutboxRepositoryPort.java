package ms.identity.application.port.egress;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface OutboxRepositoryPort {
	record OutboxEvent(UUID id, String eventType, String payload, int attempts, UUID claimToken) {
	}

	void enqueue(final UUID id, final String aggregateType, final UUID aggregateId, final String eventType,
			final String payload, final Instant occurredAt);

	List<OutboxEvent> claimPending(final Instant now, final Instant claimedUntil, final int limit);

	boolean markPublished(final UUID id, final UUID claimToken, final Instant at);

	boolean scheduleRetry(final UUID id, final UUID claimToken, final int attempts, final Instant nextAttempt,
			final String error, final Instant current_time);
}
