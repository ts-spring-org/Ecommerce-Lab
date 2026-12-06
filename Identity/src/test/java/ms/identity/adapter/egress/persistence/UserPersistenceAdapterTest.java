package ms.identity.adapter.egress.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import ms.identity.application.exception.EmailAlreadyRegisteredException;
import ms.identity.domain.model.EmailAddress;
import ms.identity.domain.model.PasswordHash;
import ms.identity.domain.model.User;

@ExtendWith(MockitoExtension.class)
public class UserPersistenceAdapterTest {
	@Mock
	private SpringDataUserRepository repositoryMock;
	@Mock
	private UserPersistenceMapper mapperMock;

	@InjectMocks
	private UserPersistenceAdapter adapter;

	private final String EMAIL = "user@email.com";
	private final UUID ID = UUID.randomUUID();
	private final User USER = User.register(UUID.randomUUID(), EmailAddress.of(EMAIL),
			new PasswordHash("encodedPassword"), "First", "Last", Instant.now());
	private final UserJpaEntity USER_JPA_ENTITY = new UserJpaEntity(USER.getId(), EMAIL,
			USER.getPasswordHash().encodedValue(), USER.getFirstName(), USER.getLastName(), USER.getStatus(),
			USER.getCreatedAt(), USER.getUpdatedAt());

	@Test
	void shouldReturnTrueWhenEmailExists() {
		when(repositoryMock.existsByEmail(EMAIL)).thenReturn(true);

		boolean existsByEmail = adapter.existsByEmail(EmailAddress.of("User@Email.COM"));

		assertTrue(existsByEmail);
		verify(repositoryMock).existsByEmail(EMAIL);
	}

	@Test
	void shouldReturnFalseWhenEmailDoesNotExist() {
		when(repositoryMock.existsByEmail(EMAIL)).thenReturn(false);

		boolean existsByEmail = adapter.existsByEmail(EmailAddress.of(EMAIL));

		assertFalse(existsByEmail);
		verify(repositoryMock).existsByEmail(EMAIL);
	}

	@Test
	void shouldReturnUserWhenFindByEmailExists() {
		when(mapperMock.mapToUserDomain(USER_JPA_ENTITY)).thenReturn(USER);
		when(repositoryMock.findByEmail(EMAIL)).thenReturn(Optional.of(USER_JPA_ENTITY));

		Optional<User> user = adapter.findByEmail(EmailAddress.of(EMAIL));

		assertEquals(USER.getId(), user.get().getId());
		assertEquals(USER.getEmail(), user.get().getEmail());
		assertEquals(USER.getFirstName(), user.get().getFirstName());
		assertEquals(USER.getLastName(), user.get().getLastName());
		assertEquals(USER.getPasswordHash(), user.get().getPasswordHash());
		assertEquals(USER.getStatus(), user.get().getStatus());

		verify(mapperMock).mapToUserDomain(USER_JPA_ENTITY);
		verify(repositoryMock).findByEmail(EMAIL);
	}

	@Test
	void shouldReturnEmptyWhenFindByEmailNotFound() {
		when(repositoryMock.findByEmail(EMAIL)).thenReturn(Optional.empty());

		adapter.findByEmail(EmailAddress.of(EMAIL));

		verify(repositoryMock).findByEmail(EMAIL);
		verify(mapperMock, never()).mapToUserDomain(USER_JPA_ENTITY);
	}

	@Test
	void shouldReturnUserWhenFindByIdExists() {
		when(mapperMock.mapToUserDomain(USER_JPA_ENTITY)).thenReturn(USER);
		when(repositoryMock.findById(ID)).thenReturn(Optional.of(USER_JPA_ENTITY));

		Optional<User> user = adapter.findById(ID);

		assertEquals(USER.getId(), user.get().getId());
		assertEquals(USER.getEmail(), user.get().getEmail());
		assertEquals(USER.getFirstName(), user.get().getFirstName());
		assertEquals(USER.getLastName(), user.get().getLastName());
		assertEquals(USER.getPasswordHash(), user.get().getPasswordHash());
		assertEquals(USER.getStatus(), user.get().getStatus());

		verify(mapperMock).mapToUserDomain(USER_JPA_ENTITY);
		verify(repositoryMock).findById(ID);
	}

	@Test
	void shouldReturnEmptyWhenFindByIdNotFound() {
		when(repositoryMock.findById(ID)).thenReturn(Optional.empty());

		adapter.findById(ID);

		verify(repositoryMock).findById(ID);
		verify(mapperMock, never()).mapToUserDomain(USER_JPA_ENTITY);
	}

	@Test
	void shouldSaveUserSuccessfully() {
		when(mapperMock.mapToUserJpaEntity(USER)).thenReturn(USER_JPA_ENTITY);
		when(repositoryMock.saveAndFlush(USER_JPA_ENTITY)).thenReturn(USER_JPA_ENTITY);

		adapter.save(USER);

		verify(mapperMock).mapToUserJpaEntity(USER);
		verify(repositoryMock).saveAndFlush(USER_JPA_ENTITY);
	}

	@Test
	void shouldThrowEmailAlreadyRegisteredExceptionWhenEmailConstraintViolated() {
		ConstraintViolationException violation = mock(ConstraintViolationException.class);
		when(mapperMock.mapToUserJpaEntity(USER)).thenReturn(USER_JPA_ENTITY);

		when(violation.getConstraintName()).thenReturn("uk_users_email");

		DataIntegrityViolationException exception = new DataIntegrityViolationException("duplicate email", violation);
		when(repositoryMock.saveAndFlush(USER_JPA_ENTITY)).thenThrow(exception);

		assertThrows(EmailAlreadyRegisteredException.class, () -> adapter.save(USER));

		verify(mapperMock).mapToUserJpaEntity(USER);
		verify(repositoryMock).saveAndFlush(USER_JPA_ENTITY);
	}

	@Test
	void shouldRethrowDataIntegrityViolationExceptionWhenConstraintIsDifferent() {
		ConstraintViolationException violation = mock(ConstraintViolationException.class);
		when(mapperMock.mapToUserJpaEntity(USER)).thenReturn(USER_JPA_ENTITY);

		when(violation.getConstraintName()).thenReturn("uk_users_username");
		DataIntegrityViolationException exception = new DataIntegrityViolationException("duplicate", violation);
		when(repositoryMock.saveAndFlush(USER_JPA_ENTITY)).thenThrow(exception);
		
		assertThrows(DataIntegrityViolationException.class, () -> adapter.save(USER));

		verify(mapperMock).mapToUserJpaEntity(USER);
		verify(repositoryMock).saveAndFlush(USER_JPA_ENTITY);
	}

	@Test
	void shouldRethrowDataIntegrityViolationExceptionWhenNoConstraintViolationExists() {
		when(mapperMock.mapToUserJpaEntity(USER)).thenReturn(USER_JPA_ENTITY);
		DataIntegrityViolationException exception = new DataIntegrityViolationException("Database error");

		when(repositoryMock.saveAndFlush(USER_JPA_ENTITY)).thenThrow(exception);

		assertThrows(DataIntegrityViolationException.class, () -> adapter.save(USER));

		verify(mapperMock).mapToUserJpaEntity(USER);
		verify(repositoryMock).saveAndFlush(USER_JPA_ENTITY);
	}

	@Test
	void shouldDetectConstraintViolationInNestedCauseChain() {

	}
}
