package ms.identity.adapter.egress.persistence;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

@ExtendWith(MockitoExtension.class)
public class JdbcEmailVerificationRepositoryTest {
	@Mock
	private JdbcTemplate jdbcMock;
	@Mock
	private JdbcConverters converterMock;

	@InjectMocks
	private JdbcEmailVerificationRepository jdbcEmailVerificationRepository;
	private static final UUID USER_ID = UUID.randomUUID();
	private static final Instant CONSUMED_AT = Instant.parse("2026-11-15T10:00:00Z");
	private static final String UPDATE_QUERY = "UPDATE email_verification_tokens SET consumed_at=? WHERE user_id=? AND consumed_at IS NULL";

	@Test
	void shouldUpdateCallsTheCorrectSQL() {
		
		jdbcEmailVerificationRepository.invalidateOutstanding(USER_ID, CONSUMED_AT);
		
		
		verify(jdbcMock).update(UPDATE_QUERY, Timestamp.from(CONSUMED_AT), USER_ID);
	}

	@Test
	void shouldConsumeThrownAnExceptionWhenRowIsUpdated() {
		final Timestamp timestamp = Timestamp.from(CONSUMED_AT);
		when(jdbcMock.update(UPDATE_QUERY, timestamp)).thenThrow(IllegalArgumentException.class);
		assertThrows(IllegalArgumentException.class, () -> 
			jdbcEmailVerificationRepository.consume(USER_ID, CONSUMED_AT));
		
		verify(jdbcMock).update(UPDATE_QUERY, timestamp);

	}

	@Test
	void shouldReturnTheExpectedOptional() {

	}
}
