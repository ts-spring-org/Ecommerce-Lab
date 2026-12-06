package ms.identity.application.port.ingress;

import ms.identity.application.results.TokenPair;

public interface RefreshTokenUseCase {
	TokenPair refresh(final String rawRefreshToken, final String expectedClientType);
}
