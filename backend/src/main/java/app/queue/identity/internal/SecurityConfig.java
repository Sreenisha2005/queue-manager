package app.queue.identity.internal;

import app.queue.shared.ErrorCode;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.session.web.http.HttpSessionIdResolver;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import tools.jackson.databind.json.JsonMapper;

/**
 * Who may call what, for the two kinds of client.
 *
 * <p>Open: the health check, {@code /api/public/**} and signing in ({@code POST /api/session}).
 * {@code /api/owner/**} needs an owner, {@code /api/staff/**} an owner or employee, and reading or
 * ending your own sign-in needs one. Everything else is refused.
 *
 * <p><b>Apps</b> ({@code X-Queue-Client: app}) carry their session id in the {@code X-Auth-Token}
 * header and get no cookies, so there is nothing a forged page could borrow: no CSRF check.
 * <b>Browsers</b> get an HttpOnly session cookie, so every change they send must also carry the
 * CSRF token from the readable {@code XSRF-TOKEN} cookie in an {@code X-XSRF-TOKEN} header
 * (Spring's single-page-app setup), and only the websites in {@code queue.web.origins} may call
 * with credentials. A forged page can't use the app path instead: without the token the request
 * has no session at all.
 */
@Configuration(proxyBeanMethods = false)
class SecurityConfig {

	@Bean
	HttpSessionIdResolver httpSessionIdResolver() {
		return new ClientAwareSessionIdResolver();
	}

	@Bean
	PasswordEncoder passwordEncoder() {
		// BCrypt today; stored hashes name their scheme ({bcrypt}...), so a stronger one can follow.
		return PasswordEncoderFactories.createDelegatingPasswordEncoder();
	}

	/** Checks an email and password. DaoAuthenticationProvider spends the same time on unknown emails. */
	@Bean
	AuthenticationManager signInAuthentication(SalonUserDetailsService users, PasswordEncoder passwordEncoder) {
		DaoAuthenticationProvider provider = new DaoAuthenticationProvider(users);
		provider.setPasswordEncoder(passwordEncoder);
		return new ProviderManager(provider);
	}

	@Bean
	CookieCsrfTokenRepository browserCsrfTokens() {
		CookieCsrfTokenRepository tokens = CookieCsrfTokenRepository.withHttpOnlyFalse();
		tokens.setCookiePath("/");
		return tokens;
	}

	@Bean
	@Order(1)
	SecurityFilterChain appRequests(HttpSecurity http, JsonMapper json) throws Exception {
		return common(http.securityMatcher(ClientAwareSessionIdResolver::isApp), json)
			.csrf(csrf -> csrf.disable())
			.build();
	}

	@Bean
	@Order(2)
	SecurityFilterChain browserRequests(HttpSecurity http, JsonMapper json, CookieCsrfTokenRepository csrfTokens)
			throws Exception {
		return common(http, json)
			.csrf(csrf -> csrf.spa()
				.csrfTokenRepository(csrfTokens)
				// The public booking pages carry no signed-in identity to abuse.
				.ignoringRequestMatchers("/api/public/**"))
			.addFilterAfter(new CsrfCookieFilter(), CsrfFilter.class)
			.cors(cors -> {
			})
			.build();
	}

	@Bean
	CorsConfigurationSource corsConfigurationSource(@Value("${queue.web.origins:}") String[] origins) {
		CorsConfiguration web = new CorsConfiguration();
		web.setAllowedOrigins(Arrays.stream(origins).map(String::strip).filter(o -> !o.isEmpty()).toList());
		web.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
		web.setAllowedHeaders(List.of("Content-Type", "X-XSRF-TOKEN", "Idempotency-Key"));
		web.setAllowCredentials(true);
		web.setMaxAge(Duration.ofHours(1));
		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/api/**", web);
		return source;
	}

	private static HttpSecurity common(HttpSecurity http, JsonMapper json) throws Exception {
		return http
			.authorizeHttpRequests(requests -> requests
				// Error pages rendered after a failure further in; they carry no data of their own.
				.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
				.requestMatchers(EndpointRequest.to(HealthEndpoint.class)).permitAll()
				.requestMatchers("/api/public/**").permitAll()
				.requestMatchers(HttpMethod.POST, "/api/session").permitAll()
				.requestMatchers(HttpMethod.GET, "/api/session").authenticated()
				.requestMatchers(HttpMethod.DELETE, "/api/session").authenticated()
				.requestMatchers("/api/owner/**").hasRole("OWNER")
				.requestMatchers("/api/staff/**").hasAnyRole("OWNER", "EMPLOYEE")
				.anyRequest().denyAll())
			.exceptionHandling(errors -> errors
				.authenticationEntryPoint((request, response, e) -> problem(response, json, ErrorCode.NOT_SIGNED_IN,
						"Please sign in."))
				.accessDeniedHandler((request, response, e) -> problem(response, json, ErrorCode.FORBIDDEN,
						"You can't do that.")))
			// Nothing is saved for "after sign-in": the API answers 401 and the screen decides.
			.requestCache(cache -> cache.disable())
			.formLogin(form -> form.disable())
			.httpBasic(basic -> basic.disable())
			.logout(logout -> logout.disable());
	}

	/** Same shape as ApiErrorHandler's responses, written before any controller is reached. */
	private static void problem(HttpServletResponse response, JsonMapper json, ErrorCode code, String detail)
			throws IOException {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("type", "about:blank");
		body.put("title", code == ErrorCode.FORBIDDEN ? "Forbidden" : "Unauthorized");
		body.put("status", code.httpStatus());
		body.put("detail", detail);
		body.put("code", code.name());
		response.setStatus(code.httpStatus());
		response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
		json.writeValue(response.getOutputStream(), body);
	}
}
