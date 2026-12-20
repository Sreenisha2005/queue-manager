package app.queue.demo;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Glow Salon, the sample salon behind the demo story: Priya runs late, and Ravi, the only other
 * stylist who cuts hair, is the one real alternative for her next customer.
 *
 * <p>Each call makes a new, independent salon with fresh ids, so every demo visitor can have
 * their own copy.
 *
 * <p>When {@code queue.sample-salon.password} is set (dev only, from .env), the owner
 * ({@code owner@<slug>.example}) and each stylist ({@code priya@<slug>.example} and so on) can sign
 * in with it. Without it the salon has no logins at all. The password is stored only as a hash.
 */
@Component
public class SampleSalon {

	private static final LocalTime OPENS = LocalTime.of(10, 0);
	private static final LocalTime CLOSES = LocalTime.of(20, 0);
	private static final List<String> STYLISTS = List.of("Priya", "Ravi", "Sana");
	private static final String OWNER = "Meera";

	private record Service(String name, int minutes, int bufferMinutes, long priceMinor, List<String> who) {
	}

	private static final List<Service> SERVICES = List.of(
			new Service("Haircut", 45, 0, 60000, List.of("Priya", "Ravi")),
			new Service("Hair colour", 60, 0, 250000, List.of("Priya", "Sana")),
			new Service("Beard trim", 20, 5, 30000, List.of("Ravi")),
			new Service("Facial", 45, 10, 150000, List.of("Sana")));

	private final JdbcClient jdbc;
	private final PasswordEncoder passwordEncoder;
	private final String password;

	/** Hashed once and shared by every sample login: hashing is slow on purpose. */
	private volatile @Nullable String passwordHash;

	SampleSalon(JdbcClient jdbc, PasswordEncoder passwordEncoder,
			@Value("${queue.sample-salon.password:}") String password) {
		this.jdbc = jdbc;
		this.passwordEncoder = passwordEncoder;
		this.password = password;
	}

	/** Creates a new Glow Salon at this slug and returns its organization id. */
	@Transactional
	public UUID create(String slug) {
		Objects.requireNonNull(slug);
		UUID orgId = UUID.randomUUID();
		UUID branchId = UUID.randomUUID();
		jdbc.sql("INSERT INTO organization (id, slug, name, currency) VALUES (?, ?, 'Glow Salon', 'INR')")
			.params(orgId, slug)
			.update();
		jdbc.sql("INSERT INTO branch (id, org_id, name, time_zone) VALUES (?, ?, 'Glow Salon', 'Asia/Kolkata')")
			.params(branchId, orgId)
			.update();
		for (DayOfWeek day : DayOfWeek.values()) {
			jdbc.sql("INSERT INTO opening_hours (id, org_id, branch_id, weekday, opens, closes) VALUES (?, ?, ?, ?, ?, ?)")
				.params(UUID.randomUUID(), orgId, branchId, day.getValue(), OPENS, CLOSES)
				.update();
		}

		login(orgId, slug, OWNER, "owner", "OWNER");

		Map<String, UUID> stylists = new HashMap<>();
		for (String name : STYLISTS) {
			UUID staffId = UUID.randomUUID();
			stylists.put(name, staffId);
			// The membership must exist before the stylist points at it (staff_member's foreign key).
			UUID userId = login(orgId, slug, name, name.toLowerCase(Locale.ROOT), "EMPLOYEE");
			jdbc.sql("INSERT INTO staff_member (id, org_id, branch_id, user_id, display_name) VALUES (?, ?, ?, ?, ?)")
				.params(staffId, orgId, branchId, userId, name)
				.update();
			for (DayOfWeek day : DayOfWeek.values()) {
				jdbc.sql("INSERT INTO shift (id, org_id, staff_id, weekday, starts, ends) VALUES (?, ?, ?, ?, ?, ?)")
					.params(UUID.randomUUID(), orgId, staffId, day.getValue(), OPENS, CLOSES)
					.update();
			}
		}

		for (Service service : SERVICES) {
			UUID serviceId = UUID.randomUUID();
			jdbc.sql("""
					INSERT INTO service (id, org_id, name, duration_min, buffer_min, price_minor)
					VALUES (?, ?, ?, ?, ?, ?)""")
				.params(serviceId, orgId, service.name(), service.minutes(), service.bufferMinutes(), service.priceMinor())
				.update();
			for (String who : service.who()) {
				jdbc.sql("INSERT INTO staff_skill (org_id, staff_id, service_id) VALUES (?, ?, ?)")
					.params(orgId, stylists.get(who), serviceId)
					.update();
			}
		}
		return orgId;
	}

	/** A login and membership in this salon, or none (null) when no sample password is set. */
	private @Nullable UUID login(UUID orgId, String slug, String name, String mailbox, String role) {
		if (password.isBlank()) {
			return null;
		}
		UUID userId = UUID.randomUUID();
		jdbc.sql("INSERT INTO app_user (id, email, password_hash, display_name) VALUES (?, ?, ?, ?)")
			.params(userId, mailbox + "@" + slug + ".example", passwordHash(), name)
			.update();
		jdbc.sql("INSERT INTO membership (id, org_id, user_id, role) VALUES (?, ?, ?, ?)")
			.params(UUID.randomUUID(), orgId, userId, role)
			.update();
		return userId;
	}

	private String passwordHash() {
		String hash = passwordHash;
		if (hash == null) {
			hash = passwordEncoder.encode(password);
			passwordHash = hash;
		}
		return hash;
	}
}
