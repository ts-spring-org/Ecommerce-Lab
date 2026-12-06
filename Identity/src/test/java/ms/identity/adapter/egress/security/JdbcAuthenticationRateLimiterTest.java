package ms.identity.adapter.egress.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

@ExtendWith(MockitoExtension.class)
public class JdbcAuthenticationRateLimiterTest {
	@Mock
	private JdbcTemplate jdbc;

	@InjectMocks
	private JdbcAuthenticationRateLimiter rateLimiter;

	private static final Instant NOW = Instant.parse("2026-11-10T12:00:00Z");
	private static final Timestamp BLOCKED_FUTURE = Timestamp.from(NOW.plusSeconds(300));
	private static final Timestamp BLOCKED_PASST = Timestamp.from(NOW.minusSeconds(300));

	@Test
	void shouldDenyRequestWhenBucketIsStillBlocked() {
		when(jdbc.queryForObject(anyString(), ArgumentMatchers.<RowMapper<Timestamp>>any(), any(Object[].class)))
				.thenReturn(BLOCKED_FUTURE);
		boolean result = rateLimiter.allow("bucketKey", NOW, 5, Duration.ofSeconds(60));

		assertFalse(result);
	}

	@Test
	void shouldAllowRequestWhenBlockedUntilIsNull() {
		when(jdbc.queryForObject(anyString(), ArgumentMatchers.<RowMapper<Timestamp>>any(), any(Object[].class)))
				.thenReturn(null);
		boolean result = rateLimiter.allow("bucketKey", NOW, 5, Duration.ofSeconds(60));

		assertTrue(result);
	}

	@Test
	void shouldAllowRequestWhenBlockHasExpired() {
		when(jdbc.queryForObject(anyString(), ArgumentMatchers.<RowMapper<Timestamp>>any(), any(Object[].class)))
				.thenReturn(BLOCKED_PASST);
		boolean result = rateLimiter.allow("bucketKey", NOW, 5, Duration.ofSeconds(60));

		assertTrue(result);
	}

	@Test
	void shouldAllowWhenBlockedUntilEqualsNow() {
		when(jdbc.queryForObject(anyString(), ArgumentMatchers.<RowMapper<Timestamp>>any(), any(Object[].class)))
				.thenReturn(Timestamp.from(NOW));

		boolean result = rateLimiter.allow("bucketKey", NOW, 5, Duration.ofSeconds(60));

		assertTrue(result);
	}

	@Test
	void shouldDeleteExpiredBuckets() {
		when(jdbc.update(anyString(), any(Timestamp.class))).thenReturn(5);

		int deleteExpired = rateLimiter.deleteExpired(Instant.now());
		assertEquals(5, deleteExpired);
	}
	
	@Test
	void shouldInvokeDeleteExpiredDuringCleanup() {
		when(jdbc.update(anyString(), any(Timestamp.class))).thenReturn(1);

		int deleted = rateLimiter.cleanupOldBuckets();
		assertEquals(1, deleted);
	}
}
