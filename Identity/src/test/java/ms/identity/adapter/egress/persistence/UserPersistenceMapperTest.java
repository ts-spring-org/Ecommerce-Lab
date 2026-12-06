package ms.identity.adapter.egress.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ms.identity.domain.model.EmailAddress;
import ms.identity.domain.model.PasswordHash;
import ms.identity.domain.model.User;
import ms.identity.domain.model.UserStatus;

public class UserPersistenceMapperTest {
	private static final Instant CREATED_AT = Instant.parse("2026-11-15T10:00:00Z");
	private static final Instant UPDATED_AT = Instant.parse("2026-11-15T15:00:00Z");
	private static final UUID USER_ID = UUID.randomUUID();
	private static final UserJpaEntity USER_JPA_ENTITY = new UserJpaEntity(USER_ID, "user@email.com", "hashedPassword", "user", "test", UserStatus.PENDING_VERIFICATION, CREATED_AT, UPDATED_AT);
	private static final User USER_DOMAIN = User.register(USER_ID, EmailAddress.of("user@email.com"), new PasswordHash("encodedPassword"), "user", "test", CREATED_AT);
	
	private UserPersistenceMapper userPersistenceMapper;
	
	@BeforeEach
	void setup() {
		userPersistenceMapper = new UserPersistenceMapper();
	}
	
	@Test
	public void shouldMapToUserJpaEntity() {
		UserJpaEntity entity = userPersistenceMapper.mapToUserJpaEntity(USER_DOMAIN);
		
		assertEquals(entity.getId(), USER_DOMAIN.getId());
		assertEquals(entity.getEmail(), USER_DOMAIN.getEmail().toString());
		assertEquals(entity.getPasswordHash(), USER_DOMAIN.getPasswordHash().encodedValue());
		assertEquals(entity.getFirstName(), USER_DOMAIN.getFirstName());
		assertEquals(entity.getLastName(), USER_DOMAIN.getLastName());
		assertEquals(entity.getStatus(), USER_DOMAIN.getStatus());
		assertEquals(entity.getCreatedAt(), USER_DOMAIN.getCreatedAt());
		assertEquals(entity.getUpdatedAt(), USER_DOMAIN.getUpdatedAt());
	}
	
	@Test
	void shouldMapToUserDomain() {
		User user = userPersistenceMapper.mapToUserDomain(USER_JPA_ENTITY);
		
		assertEquals(user.getId(), USER_JPA_ENTITY.getId());
		assertEquals(user.getEmail().toString(), USER_JPA_ENTITY.getEmail());
		assertEquals(user.getPasswordHash().encodedValue(), USER_JPA_ENTITY.getPasswordHash());
		assertEquals(user.getFirstName(), USER_JPA_ENTITY.getFirstName());
		assertEquals(user.getLastName(), USER_JPA_ENTITY.getLastName());
		assertEquals(user.getStatus(), USER_JPA_ENTITY.getStatus());
		assertEquals(user.getCreatedAt(), USER_JPA_ENTITY.getCreatedAt());
		assertEquals(user.getUpdatedAt(), USER_JPA_ENTITY.getUpdatedAt());
	}
	
}
