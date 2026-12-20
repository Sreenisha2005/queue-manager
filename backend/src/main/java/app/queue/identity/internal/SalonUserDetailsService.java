package app.queue.identity.internal;

import app.queue.identity.SignedInUser;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Component;

/**
 * Finds a login by email, ignoring case, with its salon and role.
 *
 * <p>A login that belongs to no salon, or to more than one, cannot sign in yet: choosing a salon
 * at sign-in is not built. Either way the caller sees the same failure as a wrong password.
 */
@Component
class SalonUserDetailsService implements UserDetailsService {

	private final JdbcClient jdbc;

	SalonUserDetailsService(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public SalonUserDetails loadUserByUsername(String email) {
		List<SalonUserDetails> found = jdbc.sql("""
				SELECT u.id, u.password_hash, m.org_id, m.role, s.id AS staff_id
				FROM app_user u
				JOIN membership m ON m.user_id = u.id
				LEFT JOIN staff_member s ON s.org_id = m.org_id AND s.user_id = u.id
				WHERE lower(u.email) = lower(?)""")
			.param(email.strip())
			.query((rs, n) -> new SalonUserDetails(
					new SignedInUser(rs.getObject("id", UUID.class), rs.getObject("org_id", UUID.class),
							SignedInUser.Role.valueOf(rs.getString("role")), rs.getObject("staff_id", UUID.class)),
					rs.getString("password_hash")))
			.list();
		if (found.size() != 1) {
			// The message stays on the server and never names the email.
			throw new UsernameNotFoundException("No single salon login");
		}
		return found.getFirst();
	}
}
