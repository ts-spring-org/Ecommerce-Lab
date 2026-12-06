package ms.identity.application.port.egress;

public interface RefreshTokenGeneratorPort {
	String generate();

	String hash(final String rawToken);
}
