package ms.identity.adapter.egress.email;

import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import ms.identity.application.port.egress.EmailSenderPort;
import ms.identity.application.port.egress.OutboxRepositoryPort;
import ms.identity.application.port.egress.OutboxRepositoryPort.OutboxEvent;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class VerificationOutboxWorkerTest {
	@Mock
	private OutboxRepositoryPort outboxMock;
	@Mock
	private EmailSenderPort emailSender;

	private VerificationOutboxWorker worker;
	private static final UUID ID = UUID.fromString("12a34567-e89b-12d3-a456-426614174000");
	private static final UUID CLAIM_TOKEN = UUID.fromString("e1234567-b9e8-12d3-a416-428314152000");
	private static final Instant NOW = Instant.parse("2026-11-20T10:00:00Z");
	private static final String FIRST_NAME = "John";
	private static final String VALID_EMAIL = "user@example.com";
	private static final String VERIFICATION_URL = "https://app.example/verify#token=abc";
	private static final String USER_EMAIL_VERIFICATION_REQUESTED = "USER_EMAIL_VERIFICATION_REQUESTED";

	@BeforeEach
	void setUp() {
		worker = new VerificationOutboxWorker(outboxMock, emailSender, new ObjectMapper(),
				Clock.fixed(NOW, ZoneOffset.UTC));
	}

	@Test
	void shouldSendVerificationEmailAndMarkEventAsPublished() {
		final String payload = validPayload();

		final OutboxEvent outboxEvent = new OutboxRepositoryPort.OutboxEvent(ID, USER_EMAIL_VERIFICATION_REQUESTED,
				payload, 0, CLAIM_TOKEN);
		when(outboxMock.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 25)).thenReturn(List.of(outboxEvent));
		when(outboxMock.markPublished(any(), any(), any())).thenReturn(true);

		worker.publishPending();

		verify(emailSender).sendVerificationEmail(VALID_EMAIL, FIRST_NAME, VERIFICATION_URL);
		verify(outboxMock).markPublished(ID, CLAIM_TOKEN, NOW);
		verify(outboxMock, never()).scheduleRetry(any(), any(), anyInt(), any(), anyString(), any());
	}

	@Test
	void shouldStopWithoutRetryWhenMarkPublishedReturnsFalse() {
		final String payload = validPayload();

		OutboxEvent event = new OutboxEvent(ID, USER_EMAIL_VERIFICATION_REQUESTED, payload, 0, CLAIM_TOKEN);
		when(outboxMock.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 25)).thenReturn(List.of(event));
		when(outboxMock.markPublished(ID, CLAIM_TOKEN, NOW)).thenReturn(false);

		worker.publishPending();

		verify(emailSender).sendVerificationEmail(anyString(), anyString(), anyString());
		verify(outboxMock).markPublished(ID, CLAIM_TOKEN, NOW);
		verify(outboxMock, never()).scheduleRetry(any(), any(), anyInt(), any(), anyString(), any());
	}

	@Test
	void schedulesExponentialRetryWhenEmailDeliveryFails() {
		final String payload = validPayload();

		when(outboxMock.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 25))
				.thenReturn(List.of(new OutboxEvent(ID, USER_EMAIL_VERIFICATION_REQUESTED, payload, 1, CLAIM_TOKEN)));

		doThrow(new IllegalStateException("SMTP unavailable")).when(emailSender).sendVerificationEmail(VALID_EMAIL,
				FIRST_NAME, VERIFICATION_URL);

		worker.publishPending();

		verify(outboxMock).scheduleRetry(eq(ID), eq(CLAIM_TOKEN), eq(2), eq(NOW.plusSeconds(4)),
				contains("SMTP unavailable"), eq(NOW));

		verify(outboxMock, never()).markPublished(any(), any(), any());
	}

	@Test
	void shouldScheduleRetryWhenEventTypeIsUnsupported() {
		OutboxEvent eventMock = mock(OutboxEvent.class);

		when(eventMock.id()).thenReturn(ID);
		when(eventMock.claimToken()).thenReturn(CLAIM_TOKEN);
		when(eventMock.attempts()).thenReturn(0);
		when(eventMock.eventType()).thenReturn("USER_EMAIL_VERIFICATION");

		when(outboxMock.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 25)).thenReturn(List.of(eventMock));

		worker.publishPending();

		verify(outboxMock).scheduleRetry(eq(ID), eq(CLAIM_TOKEN), eq(1), eq(NOW.plusSeconds(2)),
				contains("Unsupported outbox event type"), eq(NOW));

		verifyNoInteractions(emailSender);

		verify(outboxMock, never()).markPublished(any(), any(), any());
	}

	@Test
	void shouldScheduleRetryWhenPayloadIsInvalid() {
		final Instant instant = NOW.plus(Duration.ofMinutes(5));

		final String payload = "{invalid-json}";

		final OutboxEvent event = new OutboxEvent(ID, USER_EMAIL_VERIFICATION_REQUESTED, payload, 0, CLAIM_TOKEN);

		when(outboxMock.claimPending(NOW, instant, 25)).thenReturn(List.of(event));

		worker.publishPending();

		verify(outboxMock).claimPending(NOW, instant, 25);
		verify(outboxMock).scheduleRetry(eq(ID), eq(CLAIM_TOKEN), eq(1), eq(NOW.plusSeconds(2)),
				contains("Unexpected character"), eq(NOW));
		verifyNoInteractions(emailSender);
		verify(outboxMock, never()).markPublished(any(), any(), any());
	}

	@Test
	void shouldDoNothingWhenNoEventsExist() {
		when(outboxMock.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 25)).thenReturn(List.of());

		worker.publishPending();

		verifyNoInteractions(emailSender);
		verify(outboxMock, never()).markPublished(any(), any(), any());
		verify(outboxMock, never()).scheduleRetry(any(), any(), anyInt(), any(), anyString(), any());
	}

	@Test
	void shouldSendEmailBeforeMarkPublished() {
		final String payload = validPayload();

		final OutboxEvent event = new OutboxEvent(ID, USER_EMAIL_VERIFICATION_REQUESTED, payload, 0, CLAIM_TOKEN);

		when(outboxMock.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 25)).thenReturn(List.of(event));

		when(outboxMock.markPublished(any(), any(), any())).thenReturn(true);

		worker.publishPending();

		final InOrder inOrder = inOrder(emailSender, outboxMock);

		inOrder.verify(emailSender).sendVerificationEmail(VALID_EMAIL, FIRST_NAME, VERIFICATION_URL);

		inOrder.verify(outboxMock).markPublished(ID, CLAIM_TOKEN, NOW);
	}

	@Test
	void shouldCapRetryDelayAtOneHour() {
		final String payload = validPayload();

		when(outboxMock.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 25))
				.thenReturn(List.of(new OutboxEvent(ID, USER_EMAIL_VERIFICATION_REQUESTED, payload, 20, CLAIM_TOKEN)));

		doThrow(new IllegalStateException("SMTP unavailable")).when(emailSender).sendVerificationEmail(VALID_EMAIL,
				FIRST_NAME, VERIFICATION_URL);

		worker.publishPending();

		verify(outboxMock).scheduleRetry(eq(ID), eq(CLAIM_TOKEN), eq(21), eq(NOW.plusSeconds(3600)),
				contains("SMTP unavailable"), eq(NOW));
	}

	@Test
	void shouldIncrementAttemptsWhenSchedulingRetry() {
		final String payload = validPayload();

		when(outboxMock.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 25))
				.thenReturn(List.of(new OutboxEvent(ID, USER_EMAIL_VERIFICATION_REQUESTED, payload, 5, CLAIM_TOKEN)));

		doThrow(new IllegalStateException("SMTP unavailable")).when(emailSender).sendVerificationEmail(VALID_EMAIL,
				FIRST_NAME, VERIFICATION_URL);

		worker.publishPending();

		verify(outboxMock).scheduleRetry(eq(ID), eq(CLAIM_TOKEN), eq(6), any(), contains("SMTP unavailable"), eq(NOW));
	}

	@Test
	void shouldContinueWhenRetrySchedulingFails() {
		final String payload = validPayload();

		final OutboxEvent event = new OutboxEvent(ID, USER_EMAIL_VERIFICATION_REQUESTED, payload, 0, CLAIM_TOKEN);

		when(outboxMock.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 25)).thenReturn(List.of(event));

		doThrow(new IllegalStateException("SMTP unavailable")).when(emailSender).sendVerificationEmail(VALID_EMAIL,
				FIRST_NAME, VERIFICATION_URL);

		when(outboxMock.scheduleRetry(any(), any(), anyInt(), any(), anyString(), any())).thenReturn(false);

		worker.publishPending();

		verify(emailSender).sendVerificationEmail(VALID_EMAIL, FIRST_NAME, VERIFICATION_URL);

		verify(outboxMock).scheduleRetry(eq(ID), eq(CLAIM_TOKEN), eq(1), eq(NOW.plusSeconds(2)),
				contains("SMTP unavailable"), eq(NOW));

		verify(outboxMock, never()).markPublished(any(), any(), any());
	}

	@Test
	void shouldProcessRemainingEventsWhenOneEventFails() {
		final OutboxEvent failingEvent = new OutboxEvent(ID, USER_EMAIL_VERIFICATION_REQUESTED, validPayload(), 0,
				CLAIM_TOKEN);

		final UUID secondId = UUID.fromString("22a34567-e89b-12d3-a456-426614174000");

		final UUID secondClaimToken = UUID.fromString("f1234567-b9e8-12d3-a416-428314152000");

		final OutboxEvent successfulEvent = new OutboxEvent(secondId, USER_EMAIL_VERIFICATION_REQUESTED, validPayload(),
				0, secondClaimToken);

		when(outboxMock.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 25))
				.thenReturn(List.of(failingEvent, successfulEvent));

		doThrow(new IllegalStateException("SMTP unavailable")).doNothing().when(emailSender)
				.sendVerificationEmail(VALID_EMAIL, FIRST_NAME, VERIFICATION_URL);

		when(outboxMock.markPublished(eq(secondId), eq(secondClaimToken), eq(NOW))).thenReturn(true);

		worker.publishPending();

		verify(outboxMock).scheduleRetry(eq(ID), eq(CLAIM_TOKEN), eq(1), eq(NOW.plusSeconds(2)),
				contains("SMTP unavailable"), eq(NOW));

		verify(outboxMock).markPublished(secondId, secondClaimToken, NOW);

		verify(emailSender, times(2)).sendVerificationEmail(VALID_EMAIL, FIRST_NAME, VERIFICATION_URL);
	}

	private String validPayload() {
		return String.format("""
				{
				  "email":"%s",
				  "firstName":"%s",
				  "verificationUrl": "%s"
				}
				""", VALID_EMAIL, FIRST_NAME, VERIFICATION_URL);
	}
}
