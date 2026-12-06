package ms.identity.application.port.ingress;

public interface VerifyEmailUseCase {
	void verify(final String token);
}
