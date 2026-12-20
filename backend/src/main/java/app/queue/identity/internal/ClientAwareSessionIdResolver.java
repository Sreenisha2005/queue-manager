package app.queue.identity.internal;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.springframework.session.web.http.CookieHttpSessionIdResolver;
import org.springframework.session.web.http.DefaultCookieSerializer;
import org.springframework.session.web.http.HeaderHttpSessionIdResolver;
import org.springframework.session.web.http.HttpSessionIdResolver;

/**
 * Where the session id travels, by kind of client.
 *
 * <ul>
 * <li>A request with {@code X-Queue-Client: app} comes from the phone app. Its session id is in the
 * {@code X-Auth-Token} header, both ways, and no cookie is read or written.
 * <li>Anything else is a browser: an HttpOnly, SameSite=Lax {@code SESSION} cookie, and the header
 * is ignored.
 * </ul>
 */
final class ClientAwareSessionIdResolver implements HttpSessionIdResolver {

	static final String CLIENT_HEADER = "X-Queue-Client";

	private final HttpSessionIdResolver app = HeaderHttpSessionIdResolver.xAuthToken();

	private final HttpSessionIdResolver browser;

	ClientAwareSessionIdResolver() {
		DefaultCookieSerializer cookie = new DefaultCookieSerializer();
		cookie.setCookieName("SESSION");
		cookie.setCookiePath("/");
		cookie.setUseHttpOnlyCookie(true);
		cookie.setSameSite("Lax");
		// Secure is decided per request (HTTPS or not), so local http development still works.
		CookieHttpSessionIdResolver cookies = new CookieHttpSessionIdResolver();
		cookies.setCookieSerializer(cookie);
		this.browser = cookies;
	}

	static boolean isApp(HttpServletRequest request) {
		return "app".equals(request.getHeader(CLIENT_HEADER));
	}

	@Override
	public List<String> resolveSessionIds(HttpServletRequest request) {
		return pick(request).resolveSessionIds(request);
	}

	@Override
	public void setSessionId(HttpServletRequest request, HttpServletResponse response, String sessionId) {
		pick(request).setSessionId(request, response, sessionId);
	}

	@Override
	public void expireSession(HttpServletRequest request, HttpServletResponse response) {
		pick(request).expireSession(request, response);
	}

	private HttpSessionIdResolver pick(HttpServletRequest request) {
		return isApp(request) ? app : browser;
	}
}
