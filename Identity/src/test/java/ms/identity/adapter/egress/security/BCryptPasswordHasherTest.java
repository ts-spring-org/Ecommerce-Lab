package ms.identity.adapter.egress.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

public class BCryptPasswordHasherTest {

	private static final String PASSWORD = "encodedPassword";
	private static final String HASHED_PASSWORD = "$2a$12$n7QyPL338ZF.DtSjqfflGOzROS8DSduD8fZp570vgTnx4aPUScMk6";

	private BCryptPasswordHasher passwordHasher = new BCryptPasswordHasher();

	@Test
	public void shouldHashPasswordSuccessfully() {
		String hashedPassword = passwordHasher.hash(PASSWORD);

		assertNotNull(hashedPassword);
		assertNotEquals(HASHED_PASSWORD, hashedPassword);
		assertTrue(passwordHasher.matches(PASSWORD, hashedPassword));
	}

	@Test
	public void shouldMatchPasswordSuccessfully() {
		boolean isMatched = passwordHasher.matches(PASSWORD, HASHED_PASSWORD);
		
		assertTrue(isMatched);
	}

	@Test
	void shouldReturnFalseForWrongPassword() {
		boolean isMatched = passwordHasher.matches(PASSWORD, "invalidHashedPassword");
		
		assertFalse(isMatched);
	}

	@Test
	void shouldReturnFalseWhenRawPasswordIsNull() {
		boolean isMatched = passwordHasher.matches(null, HASHED_PASSWORD);
		
		assertFalse(isMatched);
	}

	@Test
	void shouldThrowExceptionWhenPasswordExceeds72Bytes() {
		// 73 characters, exceeds 72 bytes
		String longPassword = "a".repeat(73);

		IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
				() -> passwordHasher.hash(longPassword));

		assertEquals("Password exceeds maximum allowed length of 72 UTF-8 bytes", exception.getMessage());
	}
}
