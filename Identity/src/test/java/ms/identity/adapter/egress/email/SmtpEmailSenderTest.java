package ms.identity.adapter.egress.email;

import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.javamail.JavaMailSender;

import jakarta.mail.internet.MimeMessage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(MockitoExtension.class)
public class SmtpEmailSenderTest {
	@Mock
	private JavaMailSender javaMailSenderMock;
	private SmtpEmailSender smtpEmailSender;
	private static final String SENDER = "from@user.com";
	private static final String FIRST_NAME = "sender";
	private static final String RECEIPIENT = "to@user.com";
	private static final String VERIFICATION_URL = "<a href=\"https://example.com/verify\" ...>https://example.com/verify</a>";

	@BeforeEach
	void setUp() {
		smtpEmailSender = new SmtpEmailSender(javaMailSenderMock, SENDER);
	}

	@Test
	public void shouldSendVerificationEmailSuccessfully() {
		MimeMessage messageMock = mock(MimeMessage.class);

		when(javaMailSenderMock.createMimeMessage()).thenReturn(messageMock);

		smtpEmailSender.sendVerificationEmail(RECEIPIENT, FIRST_NAME, VERIFICATION_URL);

		verify(javaMailSenderMock).createMimeMessage();
		verify(javaMailSenderMock).send(messageMock);
	}

	@Test
	public void shouldThrowIllegalStateExceptionWhenCreateMimeMessageFails() {
		MimeMessage messageMock = mock(MimeMessage.class);

		when(javaMailSenderMock.createMimeMessage()).thenReturn(messageMock);
		doThrow(new IllegalStateException("SMTP server not available")).when(javaMailSenderMock).send(messageMock);

		IllegalStateException exception = assertThrows(IllegalStateException.class,
				() -> smtpEmailSender.sendVerificationEmail(RECEIPIENT, FIRST_NAME, VERIFICATION_URL));

		assertEquals("Unable to send verification email", exception.getMessage());

		verify(javaMailSenderMock).createMimeMessage();
		verify(javaMailSenderMock).send(messageMock);
	}
}
