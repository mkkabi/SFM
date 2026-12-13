package com.dnu.sfm.model;

/**
 * Lifecycle state of a {@link FinancialGoal}.
 * <p>
 * A goal is created as {@link #ACTIVE} and stays active while the user keeps
 * saving toward it. The state is changed explicitly through the UI (no
 * automatic transitions yet): reaching {@link #ACHIEVED} is a user decision
 * once the saved amount covers the inflation-adjusted target, and
 * {@link #PAUSED} / {@link #ARCHIVED} keep the goal in the system without it
 * participating in the active planning views.
 */
public enum GoalStatus {

    /**
     * The goal is currently being tracked and funded - the default state of
     * every newly created goal.
     */
    ACTIVE,

    /**
     * The target amount has been reached (the linked allocations cover the
     * inflation-adjusted cost); the goal is kept for history and reporting.
     */
    ACHIEVED,

    /**
     * Contributions are temporarily suspended; the goal and its allocations
     * are kept but excluded from active funding decisions.
     */
    PAUSED,

    /**
     * The goal is no longer relevant (abandoned, superseded, or cancelled);
     * kept in the database for audit purposes, hidden from the working views.
     */
    ARCHIVED
}
