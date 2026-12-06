package ms.identity.adapter.ingress.web;

import java.time.Duration;
import java.util.Map;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import ms.identity.adapter.ingress.web.dtos.AccessTokenResponse;
import ms.identity.adapter.ingress.web.dtos.LoginRequest;
import ms.identity.adapter.ingress.web.dtos.ResendVerificationRequest;
import ms.identity.adapter.ingress.web.dtos.VerifyEmailRequest;
import ms.identity.application.command.LoginCommand;
import ms.identity.application.port.ingress.LoginUseCase;
import ms.identity.application.port.ingress.LogoutUseCase;
import ms.identity.application.port.ingress.RefreshTokenUseCase;
import ms.identity.application.port.ingress.ResendVerificationEmailUseCase;
import ms.identity.application.port.ingress.VerifyEmailUseCase;
import ms.identity.application.results.TokenPair;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final LoginUseCase login;
    private final RefreshTokenUseCase refresh;
    private final LogoutUseCase logout;
    private final VerifyEmailUseCase verifyEmail;
    private final ResendVerificationEmailUseCase resendVerification;
    private final Duration refreshTtl;
    private final boolean cookieSecure;
    private final String sameSite;

    public AuthController(
    		final LoginUseCase login, 
    		final RefreshTokenUseCase refresh, 
    		final LogoutUseCase logout,
            final VerifyEmailUseCase verifyEmail, 
            final ResendVerificationEmailUseCase resendVerification,
            @Value("${identity.security.refresh-token.ttl}") final Duration refreshTtl,
            @Value("${identity.security.web.cookie-secure:true}") final boolean cookieSecure,
            @Value("${identity.security.web.cookie-same-site:Lax}") final String sameSite
    ) {
        this.login=login; this.refresh=refresh; this.logout=logout;
        this.verifyEmail=verifyEmail; this.resendVerification=resendVerification;
        this.refreshTtl=refreshTtl; this.cookieSecure=cookieSecure; this.sameSite=sameSite;
    }

    @PostMapping("/login")
    public ResponseEntity<AccessTokenResponse> webLogin(@Valid @RequestBody final LoginRequest request) {
        final TokenPair pair = login.login(new LoginCommand(request.email(), request.password(), "WEB"));
        return ResponseEntity.ok()
        		.cacheControl(CacheControl.noStore())
        		.header("Pragma","no-cache")
                .header(HttpHeaders.SET_COOKIE, refreshCookie(pair.refreshToken(), refreshTtl).toString())
                .body(new AccessTokenResponse(pair.accessToken(), pair.tokenType(), pair.expiresInSeconds()));
    }

    @PostMapping("/mobile/login")
    public ResponseEntity<TokenPair> mobileLogin(@Valid @RequestBody final LoginRequest request) {
        return ResponseEntity.ok()
        		.cacheControl(CacheControl.noStore())
        		.header("Pragma","no-cache")
                .body(login.login(new LoginCommand(request.email(), request.password(), "MOBILE")));
    }

    @PostMapping("/refresh")
    public ResponseEntity<AccessTokenResponse> webRefresh(@CookieValue(name="refresh_token", required=false) final String token) {
        final TokenPair pair = refresh.refresh(token,"WEB");
        return ResponseEntity.ok()
        		.cacheControl(CacheControl.noStore())
        		.header("Pragma","no-cache")
                .header(HttpHeaders.SET_COOKIE,refreshCookie(pair.refreshToken(), refreshTtl).toString())
                .body(new AccessTokenResponse(pair.accessToken(), pair.tokenType(), pair.expiresInSeconds()));
    }

    @PostMapping("/mobile/refresh")
    public ResponseEntity<TokenPair> mobileRefresh(@RequestHeader(name="X-Refresh-Token", required=false) final String token) {
        return ResponseEntity.ok()
        		.cacheControl(CacheControl.noStore())
        		.header("Pragma","no-cache")
                .body(refresh.refresh(token,"MOBILE"));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> webLogout(@CookieValue(name="refresh_token", required=false) final String token) {
        logout.logout(token,"WEB");
        return ResponseEntity.noContent()
        		.header(HttpHeaders.SET_COOKIE, refreshCookie("", Duration.ZERO).toString())
        		.build();
    }

    @PostMapping("/mobile/logout")
    public ResponseEntity<Void> mobileLogout(@RequestHeader(name="X-Refresh-Token", required=false) final String token) {
        logout.logout(token, "MOBILE");
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/verify-email")
    public ResponseEntity<Void> verifyEmail(@Valid @RequestBody VerifyEmailRequest request) {
        verifyEmail.verify(request.token());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/resend-verification")
    public ResponseEntity<Void> resendVerification(@Valid @RequestBody final ResendVerificationRequest request) {
        resendVerification.resend(request.email());
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/me")
    public ResponseEntity<Map<String,Object>> me(@AuthenticationPrincipal final Jwt jwt) {
        return ResponseEntity.ok()
        		.cacheControl(CacheControl.noStore())
                .body(Map.of("userId", jwt.getSubject(), "roles", jwt.getClaimAsStringList("roles")));
    }

    private ResponseCookie refreshCookie(final String token, final Duration maxAge) {
        return ResponseCookie.from("refresh_token",token).httpOnly(true).secure(cookieSecure)
                .sameSite(sameSite).path("/api/v1/auth").maxAge(maxAge).build();
    }
}
