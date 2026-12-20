package app.queue.identity.internal;

import app.queue.identity.SignedInUser;
import app.queue.shared.BusinessException;
import app.queue.shared.ErrorCode;
import app.queue.shared.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Signing in, seeing who you are, and signing out. Sign-ins live on the server (Spring Session),
 * so signing out ends one at once, for apps and browsers alike.
 */
@RestController
@RequestMapping("/api/session")
class SessionController {

	/** Ten attempts per five minutes, per address and email together. */
	private static final int SIGN_IN_ATTEMPTS = 10;

	private static final Duration SIGN_IN_WINDOW = Duration.ofMinutes(5);

	/** BCrypt reads at most 72 bytes; a longer password can never have been stored. */
	private static final int LONGEST_PASSWORD_BYTES = 72;

	record SignIn(@NotBlank @Size(max = 320) String email, @NotBlank @Size(max = 1000) String password) {
	}

	record SessionView(SignedInUser.Role role, String displayName, String salonName) {
	}

	private final AuthenticationManager authentication;

	private final RateLimiter rateLimiter;

	private final CookieCsrfTokenRepository browserCsrfTokens;

	private final JdbcClient jdbc;

	private final SecurityContextRepository contexts = new HttpSessionSecurityContextRepository();

	SessionController(AuthenticationManager authentication, RateLimiter rateLimiter,
			CookieCsrfTokenRepository browserCsrfTokens, JdbcClient jdbc) {
		this.authentication = authentication;
		this.rateLimiter = rateLimiter;
		this.browserCsrfTokens = browserCsrfTokens;
		this.jdbc = jdbc;
	}

	@PostMapping
	SessionView signIn(@Valid @RequestBody SignIn body, HttpServletRequest request, HttpServletResponse response) {
		String email = body.email().strip();
		rateLimiter.check("sign-in", request.getRemoteAddr() + ' ' + email.toLowerCase(Locale.ROOT), SIGN_IN_ATTEMPTS,
				SIGN_IN_WINDOW);
		SignedInUser user = check(email, body.password());

		// A new session id on every sign-in, so an id planted before sign-in is worth nothing.
		if (request.getSession(false) != null) {
			request.changeSessionId();
		}
		else {
			request.getSession(true);
		}
		SecurityContext context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(
				UsernamePasswordAuthenticationToken.authenticated(user, null, SalonUserDetails.authorities(user)));
		SecurityContextHolder.setContext(context);
		contexts.saveContext(context, request, response);

		if (!ClientAwareSessionIdResolver.isApp(request)) {
			// A fresh CSRF token too, so one seen before sign-in can't be used after it.
			browserCsrfTokens.saveToken(browserCsrfTokens.generateToken(request), request, response);
		}
		return view(user).orElseThrow();
	}

	@GetMapping
	SessionView current(@AuthenticationPrincipal SignedInUser user, HttpServletRequest request) {
		return view(user).orElseThrow(() -> {
			// The login or its membership is gone: the sign-in ends here.
			end(request);
			return new BusinessException(ErrorCode.NOT_SIGNED_IN, "Please sign in.");
		});
	}

	@DeleteMapping
	ResponseEntity<Void> signOut(HttpServletRequest request, HttpServletResponse response) {
		end(request);
		if (!ClientAwareSessionIdResolver.isApp(request)) {
			browserCsrfTokens.saveToken(null, request, response);
		}
		return ResponseEntity.noContent().build();
	}

	private SignedInUser check(String email, String password) {
		if (password.getBytes(StandardCharsets.UTF_8).length > LONGEST_PASSWORD_BYTES) {
			throw signInFailed();
		}
		try {
			Authentication result = authentication
				.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(email, password));
			return ((SalonUserDetails) result.getPrincipal()).user();
		}
		catch (AuthenticationException e) {
			throw signInFailed();
		}
	}

	/** One answer for a wrong password and an unknown email, so nobody can test which emails exist. */
	private static BusinessException signInFailed() {
		return new BusinessException(ErrorCode.SIGN_IN_FAILED, "The email or password is wrong.");
	}

	private static void end(HttpServletRequest request) {
		HttpSession session = request.getSession(false);
		if (session != null) {
			session.invalidate();
		}
		SecurityContextHolder.clearContext();
	}

	private Optional<SessionView> view(SignedInUser user) {
		return jdbc.sql("""
				SELECT m.role, u.display_name, o.name AS salon_name
				FROM membership m
				JOIN app_user u ON u.id = m.user_id
				JOIN organization o ON o.id = m.org_id
				WHERE m.user_id = ? AND m.org_id = ?""")
			.params(user.userId(), user.orgId())
			.query((rs, n) -> new SessionView(SignedInUser.Role.valueOf(rs.getString("role")),
					rs.getString("display_name"), rs.getString("salon_name")))
			.optional()
			.filter(view -> view.role() == user.role());
	}
}
