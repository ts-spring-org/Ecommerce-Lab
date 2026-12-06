package ms.identity.application.service;

import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import ms.identity.application.port.egress.RefreshTokenGeneratorPort;
import ms.identity.application.port.egress.RefreshTokenRepositoryPort;
import ms.identity.application.port.ingress.LogoutUseCase;

@Service
public class LogoutService implements LogoutUseCase {
	private final RefreshTokenRepositoryPort tokens;
	private final RefreshTokenGeneratorPort generator;
	private final Clock clock;

	public LogoutService(final RefreshTokenRepositoryPort tokens, final RefreshTokenGeneratorPort generator, final Clock clock) {
		this.tokens = tokens;
		this.generator = generator;
		this.clock = clock;
	}

	@Override
	@Transactional
	public void logout(final String rawRefreshToken, final String expectedClientType) {
		if (rawRefreshToken == null || rawRefreshToken.isBlank())
			return;
		String client = LoginService.normalizeClient(expectedClientType);
		Instant now = Instant.now(clock);
		tokens.findByHashForUpdate(generator.hash(rawRefreshToken)).ifPresent(token -> {
			if (token.clientType().equals(client))
				tokens.revokeFamily(token.familyId(), now);
		});
	}
}
