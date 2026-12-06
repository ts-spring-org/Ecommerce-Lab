package ms.identity.application.port.ingress;

public interface LogoutUseCase {
	void logout(final String rawRefreshToken, final String expectedClientType);
}
