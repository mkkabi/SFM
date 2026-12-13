package com.dnu.sfm.exception;

/**
 * Thrown when a {@link com.dnu.sfm.model.FinancialGoal} referenced by a
 * service operation does not exist - an unknown goal id passed to the
 * progress projection, an update or a delete. Mirrors
 * {@link AccountNotFoundException}: an unchecked exception carrying a plain
 * English message, so the web layer can surface it as a user-facing flash
 * message instead of a raw error page.
 */
public class GoalNotFoundException extends RuntimeException {

    public GoalNotFoundException(String message) {
        super(message);
    }

    /**
     * Convenience constructor for the by-far-most-common case of a missing
     * goal id; produces the standard message
     * "Financial goal not found: &lt;id&gt;".
     *
     * @param goalId primary key that does not match any stored goal
     */
    public GoalNotFoundException(Long goalId) {
        super("Financial goal not found: " + goalId);
    }
}
