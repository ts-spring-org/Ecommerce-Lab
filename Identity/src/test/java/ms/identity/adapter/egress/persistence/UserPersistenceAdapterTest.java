package ms.identity.adapter.egress.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

	private User user;
	private UserJpaEntity userJpaEntity;
	private static final String EMAIL = "user@email.com";
	private static final UUID ID = UUID.randomUUID();
	private static final String EMAIL_CONSTRAINT = "uk_users_email";
	private static final String USERNAME_CONSTRAINT = "uk_users_username";

	@BeforeEach
	void setup() {
		user = User.register(UUID.randomUUID(), EmailAddress.of(EMAIL), new PasswordHash("encodedPassword"), "First",
				"Last", Instant.now());
		userJpaEntity = new UserJpaEntity(user.getId(), EMAIL, user.getPasswordHash().encodedValue(),
				user.getFirstName(), user.getLastName(), user.getStatus(), user.getCreatedAt(), user.getUpdatedAt());
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void shouldReturnExistsByEmail(final boolean exists) {
		when(repositoryMock.existsByEmail(EMAIL)).thenReturn(exists);

		boolean existsByEmail = adapter.existsByEmail(EmailAddress.of(EMAIL));

		assertEquals(exists, existsByEmail);
		verify(repositoryMock).existsByEmail(EMAIL);
	}

	@Test
	void shouldReturnUserWhenFindByEmailExists() {
		when(mapperMock.mapToUserDomain(userJpaEntity)).thenReturn(user);
		when(repositoryMock.findByEmail(EMAIL)).thenReturn(Optional.of(userJpaEntity));

		Optional<User> actualUser = adapter.findByEmail(EmailAddress.of(EMAIL));

		assertTrue(actualUser.isPresent());
		verifyUserProperties(actualUser.get());
		verify(mapperMock).mapToUserDomain(userJpaEntity);
		verify(repositoryMock).findByEmail(EMAIL);
	}

	@Test
	void shouldReturnEmptyWhenFindByEmailNotFound() {
		when(repositoryMock.findByEmail(EMAIL)).thenReturn(Optional.empty());

		adapter.findByEmail(EmailAddress.of(EMAIL));

		verify(repositoryMock).findByEmail(EMAIL);
		verify(mapperMock, never()).mapToUserDomain(userJpaEntity);
	}

	@Test
	void shouldReturnUserWhenFindByIdExists() {
		when(mapperMock.mapToUserDomain(userJpaEntity)).thenReturn(user);
		when(repositoryMock.findById(ID)).thenReturn(Optional.of(userJpaEntity));

		Optional<User> actualUser = adapter.findById(ID);

		assertTrue(actualUser.isPresent());
		verifyUserProperties(actualUser.get());
		verify(mapperMock).mapToUserDomain(userJpaEntity);
		verify(repositoryMock).findById(ID);
	}

	@Test
	void shouldReturnEmptyWhenFindByIdNotFound() {
		when(repositoryMock.findById(ID)).thenReturn(Optional.empty());

		Optional<User> actualUser = adapter.findById(ID);
		assertTrue(actualUser.isEmpty());

		verify(repositoryMock).findById(ID);
		verify(mapperMock, never()).mapToUserDomain(userJpaEntity);
	}

	@Test
	void shouldSaveUserSuccessfully() {
		stubJpaMapping();
		when(repositoryMock.saveAndFlush(userJpaEntity)).thenReturn(userJpaEntity);

		adapter.save(user);

		verifySaveInteractions();
	}

	@Test
	void shouldThrowEmailAlreadyRegisteredExceptionWhenEmailConstraintViolated() {
		stubJpaMapping();
		DataIntegrityViolationException exception = dataIntegrityViolationWithConstraint(EMAIL_CONSTRAINT);

		when(repositoryMock.saveAndFlush(userJpaEntity)).thenThrow(exception);

		assertThrows(EmailAlreadyRegisteredException.class, () -> adapter.save(user));

		verifySaveInteractions();
	}

	@Test
	void shouldRethrowDataIntegrityViolationExceptionWhenConstraintIsDifferent() {
		stubJpaMapping();
		DataIntegrityViolationException exception = dataIntegrityViolationWithConstraint(USERNAME_CONSTRAINT);

		when(repositoryMock.saveAndFlush(userJpaEntity)).thenThrow(exception);

		assertThrows(DataIntegrityViolationException.class, () -> adapter.save(user));

		verifySaveInteractions();
	}

	@Test
	void shouldRethrowDataIntegrityViolationExceptionWhenNoConstraintViolationExists() {
		stubJpaMapping();
		DataIntegrityViolationException exception = new DataIntegrityViolationException("Database error");

		when(repositoryMock.saveAndFlush(userJpaEntity)).thenThrow(exception);

		assertThrows(DataIntegrityViolationException.class, () -> adapter.save(user));

		verifySaveInteractions();
	}

	@Test
	void shouldDetectConstraintViolationInNestedCauseChain() {
		stubJpaMapping();
		ConstraintViolationException violation = mock(ConstraintViolationException.class);
		when(violation.getConstraintName()).thenReturn(EMAIL_CONSTRAINT);

		RuntimeException nestedException = new RuntimeException(violation);

		DataIntegrityViolationException exception = new DataIntegrityViolationException("wrapped exception",
				nestedException);
		when(repositoryMock.saveAndFlush(userJpaEntity)).thenThrow(exception);

		assertThrows(EmailAlreadyRegisteredException.class, () -> adapter.save(user));

		verifySaveInteractions();

	}

	private void stubJpaMapping() {
		when(mapperMock.mapToUserJpaEntity(user)).thenReturn(userJpaEntity);
	}

	private void verifyUserProperties(final User actual) {
		assertEquals(user.getId(), actual.getId());
		assertEquals(user.getEmail(), actual.getEmail());
		assertEquals(user.getFirstName(), actual.getFirstName());
		assertEquals(user.getLastName(), actual.getLastName());
		assertEquals(user.getPasswordHash(), actual.getPasswordHash());
		assertEquals(user.getStatus(), actual.getStatus());
	}

	private void verifySaveInteractions() {
		verify(mapperMock).mapToUserJpaEntity(user);
		verify(repositoryMock).saveAndFlush(userJpaEntity);
	}

	private DataIntegrityViolationException dataIntegrityViolationWithConstraint(final String constraintName) {

		ConstraintViolationException violation = mock(ConstraintViolationException.class);

		when(violation.getConstraintName()).thenReturn(constraintName);

		return new DataIntegrityViolationException("database error", violation);
	}
}
