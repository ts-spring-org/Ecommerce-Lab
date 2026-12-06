package ms.identity.adapter.egress.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.sql.Timestamp;
import java.time.Instant;

import org.junit.jupiter.api.Test;

public class JdbcConvertersTest {

	private static final Instant NOW = Instant.parse("2026-11-15T10:00:00Z");
	
	@Test
	void shouldNotConvertToTimeStampInstantNull() {
		final Timestamp timestamp = JdbcConverters.toTimestamp(null);
		
		assertNull(timestamp);
	}
	
	@Test
	void shouldConvertToATimestamp() {
		final Timestamp timestamp = JdbcConverters.toTimestamp(NOW);
		final Timestamp expected = Timestamp.from(NOW);
		
		assertEquals(expected, timestamp);
	}
}
