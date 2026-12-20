package app.queue.identity.internal;

import app.queue.identity.SignedInUser;
import java.util.Collection;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/** A login as Spring Security checks it at sign-in. Only lives for the sign-in request. */
final class SalonUserDetails implements UserDetails, CredentialsContainer {

	private final SignedInUser user;

	private @Nullable String passwordHash;

	SalonUserDetails(SignedInUser user, String passwordHash) {
		this.user = user;
		this.passwordHash = passwordHash;
	}

	SignedInUser user() {
		return user;
	}

	static List<GrantedAuthority> authorities(SignedInUser user) {
		return List.of(new SimpleGrantedAuthority("ROLE_" + user.role().name()));
	}

	@Override
	public Collection<? extends GrantedAuthority> getAuthorities() {
		return authorities(user);
	}

	@Override
	public @Nullable String getPassword() {
		return passwordHash;
	}

	/** The user id, never the email. */
	@Override
	public String getUsername() {
		return user.getName();
	}

	@Override
	public void eraseCredentials() {
		passwordHash = null;
	}
}
