package ms.identity.application.port.ingress;

public interface ResendVerificationEmailUseCase {
	void resend(final String email);
}
