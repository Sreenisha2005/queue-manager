package app.queue.identity;

import app.queue.shared.Actor;
import java.io.Serializable;
import java.security.Principal;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Who is signed in, and for which salon. Kept in the server-side session; controllers receive it
 * with {@code @AuthenticationPrincipal}.
 *
 * <p>Its {@link #getName() name} is the user id, so Spring Session indexes sign-ins by id and
 * never stores an email.
 *
 * @param staffId the person's stylist record in this salon; null for an owner who doesn't cut hair
 */
public record SignedInUser(UUID userId, UUID orgId, Role role, @Nullable UUID staffId) implements Principal, Serializable {

	public enum Role {
		OWNER, EMPLOYEE
	}

	public SignedInUser {
		Objects.requireNonNull(userId);
		Objects.requireNonNull(orgId);
		Objects.requireNonNull(role);
	}

	@Override
	public String getName() {
		return userId.toString();
	}

	/** This person, as the history records them. */
	public Actor actor() {
		return new Actor(role == Role.OWNER ? Actor.Kind.OWNER : Actor.Kind.EMPLOYEE, userId);
	}
}
