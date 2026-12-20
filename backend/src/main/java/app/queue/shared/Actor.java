package app.queue.shared;

import java.util.Objects;
import java.util.UUID;

/**
 * Who did something, for the history: a customer, a member of staff, or the system itself.
 *
 * @param userId the login of the employee or owner; null for customers and the system
 */
public record Actor(Kind kind, UUID userId) {

	public enum Kind {
		CUSTOMER, EMPLOYEE, OWNER, SYSTEM
	}

	public Actor {
		Objects.requireNonNull(kind);
		boolean staff = kind == Kind.EMPLOYEE || kind == Kind.OWNER;
		if (staff != (userId != null)) {
			throw new IllegalArgumentException("Staff actors have a user id; customers and the system don't");
		}
	}

	public static Actor customer() {
		return new Actor(Kind.CUSTOMER, null);
	}

	public static Actor system() {
		return new Actor(Kind.SYSTEM, null);
	}
}
