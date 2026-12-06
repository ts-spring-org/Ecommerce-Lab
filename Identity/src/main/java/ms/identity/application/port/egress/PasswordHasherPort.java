package ms.identity.application.port.egress;

public interface PasswordHasherPort {
	String hash(final String rawPassword);

	boolean matches(final String rawPassword, final String encodedPassword);
}
