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

	private static final Instant NOW = Instant.parse("2026-11-20T10:00:00Z");
	private VerificationOutboxWorker worker;

	@BeforeEach
	void setUp() {
		worker = new VerificationOutboxWorker(outboxMock, emailSender, new ObjectMapper(),
				Clock.fixed(NOW, ZoneOffset.UTC));
	}

	@Test
	void shouldSendVerificationEmailAndMarkEventAsPublished() {
		UUID id = UUID.randomUUID();
		UUID claimToken = UUID.randomUUID();
		String payload = """
				{
				"email": "user@example.com",
				"firstName": "Test",
				"verificationUrl": "https://app.example/verify#token=abc"
				}
				""";
		OutboxEvent outboxEvent = new OutboxRepositoryPort.OutboxEvent(id, "USER_EMAIL_VERIFICATION_REQUESTED", payload,
				0, claimToken);
		when(outboxMock.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 25)).thenReturn(List.of(outboxEvent));
		when(outboxMock.markPublished(any(), any(), any())).thenReturn(true);
		worker.publishPending();

		verify(emailSender).sendVerificationEmail("user@example.com", "Test", "https://app.example/verify#token=abc");
		verify(outboxMock).markPublished(id, claimToken, NOW);
		verify(outboxMock, never()).scheduleRetry(any(), any(), anyInt(), any(), anyString(), any());
	}

	@Test
	void shouldScheduleRetryWhenMarkPublishedReturnsFalse() {

		UUID id = UUID.randomUUID();
		UUID claimToken = UUID.randomUUID();

		String payload = """
				{
				  "email":"user@example.com",
				  "firstName":"Test",
				  "verificationUrl":"https://app.example/verify#token=abc"
				}
				""";

		OutboxEvent event = new OutboxEvent(id, "USER_EMAIL_VERIFICATION_REQUESTED", payload, 0, claimToken);

		when(outboxMock.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 25)).thenReturn(List.of(event));

		when(outboxMock.markPublished(any(), any(), any())).thenReturn(false);

		worker.publishPending();

		verify(emailSender).sendVerificationEmail("user@example.com", "Test", "https://app.example/verify#token=abc");

		verify(outboxMock).markPublished(id, claimToken, NOW);

		verify(outboxMock).scheduleRetry(eq(id), eq(claimToken), eq(1), eq(NOW.plusSeconds(2)),
				contains("Failed to mark outbox event as published"), eq(NOW));
	}

	@Test
	void schedulesExponentialRetryWhenEmailDeliveryFails() {
		UUID id = UUID.randomUUID();
		UUID claimToken = UUID.randomUUID();

		String payload = """
				{
				  "email":"user@example.com",
				  "firstName":"Test",
				  "verificationUrl":"https://app.example/verify#token=abc"
				}
				""";

		when(outboxMock.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 25))
				.thenReturn(List.of(new OutboxEvent(id, "USER_EMAIL_VERIFICATION_REQUESTED", payload, 1, claimToken)));

		doThrow(new IllegalStateException("SMTP unavailable")).when(emailSender)
				.sendVerificationEmail("user@example.com", "Test", "https://app.example/verify#token=abc");

		worker.publishPending();

		verify(outboxMock).scheduleRetry(eq(id), eq(claimToken), eq(2), eq(NOW.plusSeconds(4)),
				contains("SMTP unavailable"), eq(NOW));

		verify(outboxMock, never()).markPublished(any(), any(), any());
	}

	@Test
	void shouldScheduleRetryWhenEventTypeIsUnsupported() {
		UUID id = UUID.randomUUID();
		UUID claimToken = UUID.randomUUID();

		OutboxEvent eventMock = mock(OutboxEvent.class);

		when(eventMock.id()).thenReturn(id);
		when(eventMock.claimToken()).thenReturn(claimToken);
		when(eventMock.attempts()).thenReturn(0);
		when(eventMock.eventType()).thenReturn("USER_EMAIL_VERIFICATION");

		when(outboxMock.claimPending(NOW, NOW.plus(Duration.ofMinutes(5)), 25)).thenReturn(List.of(eventMock));

		worker.publishPending();

		verify(outboxMock).scheduleRetry(eq(id), eq(claimToken), eq(1), eq(NOW.plusSeconds(2)),
				contains("Unsupported outbox event type"), eq(NOW));

		verifyNoInteractions(emailSender);

		verify(outboxMock, never()).markPublished(any(), any(), any());
	}
	
	@Test
	void shouldScheduleRetryWhenPayloadIsInvalid() {
		UUID id = UUID.randomUUID();
	    UUID claimToken = UUID.randomUUID();
	    Instant instant = NOW.plus(Duration.ofMinutes(5));

	    String payload = "{invalid-json}";
	    
	    OutboxEvent event = new OutboxEvent(id, "USER_EMAIL_VERIFICATION_REQUESTED", payload, 0, claimToken);

		when(outboxMock.claimPending(NOW, instant, 25)).thenReturn(List.of(event));

	    worker.publishPending();

	    verify(outboxMock).claimPending(NOW, instant, 25);
	    verify(outboxMock, never()).scheduleRetry(eq(id), eq(claimToken), eq(1), eq(NOW.plus(Duration.ofMinutes(5))),
	            contains("Json"), eq(NOW));
	    verifyNoInteractions(emailSender);

	    verifyNoInteractions(emailSender);

	    verify(outboxMock, never()).markPublished(any(), any(), any());
	}
	
	@Test
	void shouldDoNothingWhenNoEventsExist() {
		when(outboxMock.claimPending(
	            NOW,
	            NOW.plus(Duration.ofMinutes(5)),
	            25))
	        .thenReturn(List.of());
		
		worker.publishPending();
		
		verifyNoInteractions(emailSender);
		verify(outboxMock, never()).markPublished(any(), any(), any());
		verify(outboxMock, never()).scheduleRetry(any(), any(), anyInt(), any(), anyString(), any());
	}
}
