package ms.identity.application.port.egress;

public interface EmailSenderPort {
	void sendVerificationEmail(final String recipient, final String firstName, final String verificationUrl);
}
