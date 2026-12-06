package ms.identity.adapter.ingress.web;

import static org.hamcrest.CoreMatchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import jakarta.servlet.http.Cookie;
import ms.identity.adapter.ingress.web.dtos.AccessTokenResponse;
import ms.identity.adapter.ingress.web.exceptions.GlobalExceptionHandler;
import ms.identity.application.command.LoginCommand;
import ms.identity.application.exception.InvalidCredentialsException;
import ms.identity.application.port.ingress.LoginUseCase;
import ms.identity.application.port.ingress.LogoutUseCase;
import ms.identity.application.port.ingress.RefreshTokenUseCase;
import ms.identity.application.port.ingress.ResendVerificationEmailUseCase;
import ms.identity.application.port.ingress.VerifyEmailUseCase;
import ms.identity.application.results.TokenPair;

@ExtendWith(MockitoExtension.class)
public class AuthControllerTest {
	@Mock
	private LoginUseCase loginUseCaseMock;
	@Mock
	private RefreshTokenUseCase refreshTokenUseCaseMock;
	@Mock
	private LogoutUseCase logoutUseCaseMock;
	@Mock
	private VerifyEmailUseCase verifyEmailUseCaseMock;
	@Mock
	private ResendVerificationEmailUseCase resendVerificationEmailUseCaseMock;

	private MockMvc mockMvc;
	private AuthController authController;

	private static final TokenPair TOKEN_PAIR = new TokenPair("accessToken", "refreshToken", 3600, "Bearer");
	private static final String WEB_CHANNEL = "WEB";
	private static final String TOKEN = "token";
	private static final String REFRESH_TOKEN = "refresh_token";
	private static final String MOBILE_CHANNEL = "MOBILE";
	private static final String VALID_EMAIL = "user@Email.com";
	private static final String INVALID_EMAIL = "invalid-email";
	private static final String VALID_PASSWORD = "StrongPassword123!";

	@BeforeEach
	void setup() {
		Duration refreshTtl = Duration.ofDays(7);
		authController = new AuthController(loginUseCaseMock, refreshTokenUseCaseMock, logoutUseCaseMock,
				verifyEmailUseCaseMock, resendVerificationEmailUseCaseMock, refreshTtl, true, "Lax");

		LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
		validator.afterPropertiesSet();
		
		mockMvc = MockMvcBuilders
				.standaloneSetup(authController)
				.setControllerAdvice(new GlobalExceptionHandler(), new AuthenticationExceptionHandler())
				.setValidator(validator)
				.build();
	}

	//region Web Login Tests
	@Test
	void shouldLoginInWebUserAndReturnTokenResponse() throws Exception {
		when(loginUseCaseMock.login(any(LoginCommand.class))).thenReturn(TOKEN_PAIR);

		final String request = buildLoginRequest(VALID_EMAIL, VALID_PASSWORD);
		
		mockMvc.perform(post("/api/v1/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.content(request))
				.andExpect(status().isOk());

		verify(loginUseCaseMock).login(any(LoginCommand.class));
	}
	
	@Test
	void shouldSetRefreshCookieAfterWebLogin() throws Exception {
		when(loginUseCaseMock.login(any(LoginCommand.class))).thenReturn(TOKEN_PAIR);
		AccessTokenResponse expectedResponse = new AccessTokenResponse(TOKEN_PAIR.accessToken(), TOKEN_PAIR.tokenType(),
				TOKEN_PAIR.expiresInSeconds());

		final String request = buildLoginRequest(VALID_EMAIL, VALID_PASSWORD);
		
		mockMvc.perform(post("/api/v1/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.content(request))
		.andExpect(status().isOk())
		.andExpect(jsonPath("$.accessToken").value(expectedResponse.accessToken()))
		.andExpect(jsonPath("$.tokenType").value(expectedResponse.tokenType()))
		.andExpect(jsonPath("$.expiresInSeconds").value(expectedResponse.expiresInSeconds()))
		.andExpect(header().exists(HttpHeaders.SET_COOKIE))
		.andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("refresh_token=")));
		
		verify(loginUseCaseMock).login(any(LoginCommand.class));
	}
	
	@Test
	void shouldPassWebChannelToLoginUseCase() throws Exception {
		when(loginUseCaseMock.login(any(LoginCommand.class))).thenReturn(TOKEN_PAIR);

		final String request = buildLoginRequest(VALID_EMAIL, VALID_PASSWORD);
	
		mockMvc.perform(post("/api/v1/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.content(request))
		.andExpect(status().isOk());
		ArgumentCaptor<LoginCommand> captor = ArgumentCaptor.forClass(LoginCommand.class);
		
		verify(loginUseCaseMock).login(captor.capture());
		assertEquals(WEB_CHANNEL, captor.getValue().clientType());
		assertEquals(VALID_EMAIL, captor.getValue().email());
		assertEquals(VALID_PASSWORD, captor.getValue().password());
		
	}

	@Test
	void shouldReturnBadRequestWhenEmailIsInvalid() throws Exception {
		final String request = buildLoginRequest(INVALID_EMAIL, VALID_PASSWORD);
		
		mockMvc.perform(post("/api/v1/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.content(request))
		.andExpect(status().isBadRequest());
		
		verifyNoInteractions(loginUseCaseMock);
	}
	
	@Test
	void shouldReturnBadRequestWhenPasswordTooShort() throws Exception {
		final String request = buildLoginRequest(VALID_EMAIL, "Strong3");
	
		mockMvc.perform(post("/api/v1/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.content(request))
		.andExpect(status().isBadRequest());
		
		verifyNoInteractions(loginUseCaseMock);
	}
	
	@Test
	void shouldReturnBadRequestWhenPasswordIsBlank() throws Exception {
		final String request = buildLoginRequest(VALID_EMAIL, "");
	
		mockMvc.perform(post("/api/v1/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.content(request))
		.andExpect(status().isBadRequest());
		
		verifyNoInteractions(loginUseCaseMock);
	}
	
	@Test
	void shouldReturnUnauthorizedWhenCredentialsAreInvalid() throws Exception {
		when(loginUseCaseMock.login(any(LoginCommand.class)))
        .thenThrow(new InvalidCredentialsException("Invalid email or password"));
		
		final String request = buildLoginRequest(VALID_EMAIL, "WrongPassword");
		
		mockMvc.perform(post("/api/v1/auth/login")
				.contentType(MediaType.APPLICATION_JSON)
				.content(request))
		.andExpect(status().isUnauthorized());
		
		verify(loginUseCaseMock).login(any(LoginCommand.class));
	}
	
	// REFRESH TOKEN TESTS
	@Test
	void shouldRefreshWebToken() throws Exception {
		when(refreshTokenUseCaseMock.refresh(TOKEN, WEB_CHANNEL)).thenReturn(TOKEN_PAIR);
		
		mockMvc.perform(post("/api/v1/auth/refresh")
				.cookie(new Cookie(REFRESH_TOKEN, TOKEN))
				.contentType(MediaType.APPLICATION_JSON))
		.andExpect(status().isOk())
		.andExpect(jsonPath("$.accessToken").value(TOKEN_PAIR.accessToken()))
		.andExpect(jsonPath("$.tokenType").value(TOKEN_PAIR.tokenType()))
		.andExpect(jsonPath("$.expiresInSeconds").value(TOKEN_PAIR.expiresInSeconds()))
		.andExpect(header().exists(HttpHeaders.SET_COOKIE))
		.andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("refresh_token=")));

		verify(refreshTokenUseCaseMock).refresh(TOKEN, WEB_CHANNEL);
	}
	
	@Test
	void shouldReadRefreshTokenFromCookie() throws Exception {
		when(refreshTokenUseCaseMock.refresh(TOKEN, WEB_CHANNEL)).thenReturn(TOKEN_PAIR);
		
		mockMvc.perform(post("/api/v1/auth/refresh")
				.cookie(new Cookie(REFRESH_TOKEN, TOKEN))
				.contentType(MediaType.APPLICATION_JSON))
		.andExpect(status().isOk());
		
		ArgumentCaptor<String> tokenCaptor = ArgumentCaptor.forClass(String.class);
		verify(refreshTokenUseCaseMock).refresh(tokenCaptor.capture(), eq(WEB_CHANNEL));
		assertEquals(TOKEN, tokenCaptor.getValue());
	}
	
	@Test
	void shouldRefreshWebTokenWhenCookieMissing() throws Exception {
		when(refreshTokenUseCaseMock.refresh(any(), eq(WEB_CHANNEL))).thenReturn(TOKEN_PAIR);
		
		mockMvc.perform(post("/api/v1/auth/refresh")
				.contentType(MediaType.APPLICATION_JSON))
		.andExpect(status().isOk())
		.andExpect(jsonPath("$.accessToken").value(TOKEN_PAIR.accessToken()))
		.andExpect(jsonPath("$.tokenType").value(TOKEN_PAIR.tokenType()))
		.andExpect(jsonPath("$.expiresInSeconds").value(TOKEN_PAIR.expiresInSeconds()))
		.andExpect(header().exists(HttpHeaders.SET_COOKIE))
		.andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("refresh_token=")));
		
		verify(refreshTokenUseCaseMock).refresh(null, WEB_CHANNEL);
	}
	
	// logout tests
	@Test
	void shouldLogoutWebUser() throws Exception {
		mockMvc.perform(post("/api/v1/auth/logout")
				.contentType(MediaType.APPLICATION_JSON)
				.cookie(new Cookie(REFRESH_TOKEN, TOKEN)))
			.andExpect(status().isNoContent());
			
		verify(logoutUseCaseMock).logout(TOKEN, WEB_CHANNEL);
	}
	
	@Test
	void shouldClearRefreshCookieOnWebLogout() throws Exception {
		mockMvc.perform(post("/api/v1/auth/logout")
				.contentType(MediaType.APPLICATION_JSON)
				.cookie(new Cookie(REFRESH_TOKEN, TOKEN)))
			.andExpect(status().isNoContent())
			.andExpect(header().exists(HttpHeaders.SET_COOKIE))
			.andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("refresh_token=")))
			.andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Max-Age=0")));
			
		verify(logoutUseCaseMock).logout(TOKEN, WEB_CHANNEL);
	}
	
	// VERIFY EMAIL
	@Test
	void shouldVerifyEmail() throws Exception {
		final String request = """
				{
				  "token": "verification-token"
				}
				""";
		
		mockMvc.perform(post("/api/v1/auth/verify-email")
				.contentType(MediaType.APPLICATION_JSON)
				.content(request))
		.andExpect(status().isNoContent());
		
		verify(verifyEmailUseCaseMock).verify("verification-token");
	}
	
	// RESEND VERIFICATION EMAIL
	@Test
	void shouldResendVerificationEmail() throws Exception {
		final String request = """
					{
				  		"email": "user@email.com"
				 	}
				""";
		
		mockMvc.perform(post("/api/v1/auth/resend-verification")
				.contentType(MediaType.APPLICATION_JSON)
				.content(request))
		.andExpect(status().isAccepted());

		verify(resendVerificationEmailUseCaseMock).resend("user@email.com");
	}
	
	@Test
	void shouldReturnBadRequestWhenVerificationTokenMissing() throws Exception{
		final String request = """
					{
						"token": ""
					}
				""";
		
		mockMvc.perform(post("/api/v1/auth/verify-email")
				.contentType(MediaType.APPLICATION_JSON)
				.content(request))
		.andExpect(status().isBadRequest());
		
		verifyNoInteractions(verifyEmailUseCaseMock);
	}
	//end region
	
	//region Mobile Login Tests
	@Test
	void shouldLoginMobileAndReturnTokenPair() throws Exception {
		when(loginUseCaseMock.login(any(LoginCommand.class))).thenReturn(TOKEN_PAIR);
		
		final String request = buildLoginRequest(VALID_EMAIL, VALID_PASSWORD);
		
		mockMvc.perform(post("/api/v1/auth/mobile/login")
				.contentType(MediaType.APPLICATION_JSON)
				.content(request))
		.andExpect(status().isOk())
		.andExpect(jsonPath("$.accessToken").value(TOKEN_PAIR.accessToken()))
		.andExpect(jsonPath("$.refreshToken").value(TOKEN_PAIR.refreshToken()))
		.andExpect(jsonPath("$.tokenType").value(TOKEN_PAIR.tokenType()))
		.andExpect(jsonPath("$.expiresInSeconds").value(TOKEN_PAIR.expiresInSeconds()))
		.andExpect(header().string("Pragma", "no-cache"));
		
		verify(loginUseCaseMock).login(any(LoginCommand.class));
	}

	@Test
	void shouldPassMobileChannelToLoginUseCase() throws Exception {
		when(loginUseCaseMock.login(any(LoginCommand.class))).thenReturn(TOKEN_PAIR);
		
		final String request = buildLoginRequest(VALID_EMAIL, VALID_PASSWORD);
		
		mockMvc.perform(post("/api/v1/auth/mobile/login")
				.contentType(MediaType.APPLICATION_JSON)
				.content(request))
		.andExpect(status().isOk());
		
		ArgumentCaptor<LoginCommand> captor = ArgumentCaptor.forClass(LoginCommand.class);
		
		verify(loginUseCaseMock).login(captor.capture());
		assertEquals(MOBILE_CHANNEL, captor.getValue().clientType());
		assertEquals(VALID_EMAIL, captor.getValue().email());
		assertEquals(VALID_PASSWORD, captor.getValue().password());
	}
	
	// Refresh Token Test	
	@Test
	void shouldRefreshMobileToken() throws Exception {
		when(refreshTokenUseCaseMock.refresh(TOKEN, MOBILE_CHANNEL)).thenReturn(TOKEN_PAIR);
		
		mockMvc.perform(post("/api/v1/auth/mobile/refresh")
				.header("X-Refresh-Token", TOKEN)
				.contentType(MediaType.APPLICATION_JSON))
		.andExpect(status().isOk())
		.andExpect(jsonPath("$.accessToken").value(TOKEN_PAIR.accessToken()))
		.andExpect(jsonPath("$.refreshToken").value(TOKEN_PAIR.refreshToken()))
		.andExpect(jsonPath("$.tokenType").value(TOKEN_PAIR.tokenType()))
		.andExpect(jsonPath("$.expiresInSeconds").value(TOKEN_PAIR.expiresInSeconds()))
		.andExpect(header().string("Pragma", "no-cache"));
		
		verify(refreshTokenUseCaseMock).refresh(TOKEN, MOBILE_CHANNEL);
	}
	
	@Test
	void shouldRefreshMobileTokenWhenHeaderMissing() throws Exception{
		when(refreshTokenUseCaseMock.refresh(eq(null), eq(MOBILE_CHANNEL))).thenReturn(TOKEN_PAIR);
		
		mockMvc.perform(post("/api/v1/auth/mobile/refresh")
				.contentType(MediaType.APPLICATION_JSON))
		.andExpect(status().isOk());
		
		verify(refreshTokenUseCaseMock).refresh(null, MOBILE_CHANNEL);
	}
	
	@Test
	void shouldReadRefreshTokenFromHeader() throws Exception {
		when(refreshTokenUseCaseMock.refresh(TOKEN, MOBILE_CHANNEL)).thenReturn(TOKEN_PAIR);
		
		mockMvc.perform(post("/api/v1/auth/mobile/refresh")
				.header("X-Refresh-Token", TOKEN)
				.contentType(MediaType.APPLICATION_JSON))
		.andExpect(status().isOk())
		.andExpect(jsonPath("$.accessToken").value(TOKEN_PAIR.accessToken()))
		.andExpect(jsonPath("$.refreshToken").value(TOKEN_PAIR.refreshToken()))
		.andExpect(jsonPath("$.tokenType").value(TOKEN_PAIR.tokenType()))
		.andExpect(jsonPath("$.expiresInSeconds").value(TOKEN_PAIR.expiresInSeconds()))
		.andExpect(header().string("Pragma", "no-cache"));
		
		verify(refreshTokenUseCaseMock).refresh(TOKEN, MOBILE_CHANNEL);
	}
	
	@Test
	void shouldReturnBadRequestWhenEmailForResendVerificationIsInvalid()
	        throws Exception {

	    String request = """
	        {
	            "email":"invalid-email"
	        }
	        """;

	    mockMvc.perform(post("/api/v1/auth/resend-verification")
	                    .contentType(MediaType.APPLICATION_JSON)
	                    .content(request))
	            .andExpect(status().isBadRequest());

	    verifyNoInteractions(resendVerificationEmailUseCaseMock);
	}
	// Logout Mobile Tests
	@Test
	void shouldLogoutMobileUser() throws Exception {
		mockMvc.perform(post("/api/v1/auth/mobile/logout")
				.contentType(MediaType.APPLICATION_JSON)
				.header("X-Refresh-Token", TOKEN))
		.andExpect(status().isNoContent())
		.andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
		
		verify(logoutUseCaseMock).logout(TOKEN, MOBILE_CHANNEL);
	}
	
	@Test
	void shouldLogoutMobileUsingHeaderToken() throws Exception {
		mockMvc.perform(post("/api/v1/auth/mobile/logout")
				.contentType(MediaType.APPLICATION_JSON)
				.header("X-Refresh-Token", TOKEN))
		.andExpect(status().isNoContent())
		.andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));

		ArgumentCaptor<String> tokenCaptor = ArgumentCaptor.forClass(String.class);
		verify(logoutUseCaseMock).logout(tokenCaptor.capture(), eq(MOBILE_CHANNEL));
		assertEquals(TOKEN, tokenCaptor.getValue());
	}
	//end region
	
	@Test
	void shouldReturnCurrentUserInformation() throws Exception {
		Jwt jwt = Jwt.withTokenValue("token")
	            .header("alg", "none")
	            .claim("roles", List.of("USER"))
	            .subject("123")
	            .build();

	    ResponseEntity<Map<String, Object>> response = authController.me(jwt);

	    assertEquals(HttpStatus.OK, response.getStatusCode());

	    assertEquals("123", response.getBody().get("userId"));

	    assertEquals(List.of("USER"), response.getBody().get("roles"));
	}
	
	private String buildLoginRequest(final String email, final String password) {	
		return String.format("""
				{
				    "email": "%s",
				    "password": "%s"
				}
				""", email, password);
	}
}