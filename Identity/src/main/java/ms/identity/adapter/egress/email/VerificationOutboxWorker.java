package ms.identity.adapter.egress.email;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

//import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import ms.identity.application.port.egress.EmailSenderPort;
import ms.identity.application.port.egress.OutboxRepositoryPort;
import ms.identity.application.port.egress.OutboxRepositoryPort.OutboxEvent;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
@ConditionalOnProperty(name = "identity.outbox.enabled", havingValue = "true", matchIfMissing = true)
public class VerificationOutboxWorker {
	private static final int BATCH_SIZE = 25;
    private static final Duration CLAIM_DURATION = Duration.ofMinutes(5);
    private static final long MAX_RETRY_DELAY_SECONDS = 3600;
	
	private final OutboxRepositoryPort outbox;
	private final EmailSenderPort emailSender;
	private final ObjectMapper mapper;
	private final Clock clock;

	public VerificationOutboxWorker(final OutboxRepositoryPort outbox, final EmailSenderPort emailSender,
			final ObjectMapper mapper, final Clock clock) {
		this.outbox = outbox;
		this.emailSender = emailSender;
		this.mapper = mapper;
		this.clock = clock;
	}

	@Scheduled(fixedDelayString = "${identity.outbox.poll-interval:5000}")
	public void publishPending() {
		Instant now = Instant.now(clock);
		List<OutboxEvent> events = outbox.claimPending(now, now.plus(CLAIM_DURATION), BATCH_SIZE);
		for (OutboxEvent event : events) {
			publish(event);
		}
	}
	
	private void publish(final OutboxEvent event) {
		try {
			if (!"USER_EMAIL_VERIFICATION_REQUESTED".equals(event.eventType())) {
				throw new IllegalArgumentException("Unsupported outbox event type: " + event.eventType());
			}
			
			JsonNode payload = mapper.readTree(event.payload());
			emailSender.sendVerificationEmail(
					payload.path("email").asString(),
					payload.path("firstName").asString(),
					payload.path("verificationUrl").asString()
					);
			
			boolean published = outbox.markPublished(event.id(), event.claimToken(), Instant.now(clock));
			
			if (!published) {
				// The claim expired or was replaced.
                // A later worker may retry this event.
				throw new IllegalStateException("Failed to mark outbox event as published: " + event.id());
			}
		} catch (Exception exception) {
			Instant now = Instant.now(clock);
            int attempts = event.attempts() + 1;

            long delay = Math.min(
                    MAX_RETRY_DELAY_SECONDS,
                    1L << Math.min(attempts, 12)
            );

            outbox.scheduleRetry(
                    event.id(),
                    event.claimToken(),
                    attempts,
                    now.plusSeconds(delay),
                    exception.toString(),
                    now
            );
		}
	}
}
