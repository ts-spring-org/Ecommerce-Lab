package ms.identity.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ms.identity.application.port.egress.UserRepositoryPort;
import ms.identity.application.port.egress.VerificationEmailRequestPort;
import ms.identity.application.port.ingress.ResendVerificationEmailUseCase;
import ms.identity.domain.model.EmailAddress;
import ms.identity.domain.model.UserStatus;

@Service
public class ResendVerificationEmailService implements ResendVerificationEmailUseCase {
	private final UserRepositoryPort users;
	private final VerificationEmailRequestPort requests;

	public ResendVerificationEmailService(final UserRepositoryPort users, final VerificationEmailRequestPort requests) {
		this.users = users;
		this.requests = requests;
	}

	@Override
	@Transactional
	public void resend(final String email) {
		users.findByEmail(EmailAddress.of(email)).filter(user -> user.getStatus() == UserStatus.PENDING_VERIFICATION)
				.ifPresent(requests::requestVerification);
		// Same response for unknown, active, blocked and pending addresses prevents
		// account enumeration.
	}
}
