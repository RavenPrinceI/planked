package com.deathcamwebhook;

/**
 * Tells a new death from a repeat of the last one. The game can report a death more than once, even after the
 * respawn, and either signal can be the first to arrive. Only used on the game thread.
 */
public final class DeathSignals
{
	/** After this long any signal counts as a new death, in case the last one was never seen to end. */
	private static final long FORGET_MILLIS = 60_000;

	private int lastHitpoints = -1;
	private boolean died;
	private long diedAt;
	private boolean reachedZero;
	private boolean recovered;

	/** Call when hitpoints change. True if this is a new death. */
	public boolean hitpoints(int hitpoints, long millis)
	{
		boolean fatal = hitpoints == 0 && lastHitpoints > 0;
		observe(hitpoints);
		return fatal && accept(hitpoints, millis);
	}

	/** Call when the game says the player died. True if this is a new death. */
	public boolean death(int hitpoints, long millis)
	{
		observe(hitpoints);
		return accept(hitpoints, millis);
	}

	/** Call on logout or a world hop. */
	public void reset()
	{
		lastHitpoints = -1;
		died = false;
	}

	private void observe(int hitpoints)
	{
		lastHitpoints = hitpoints;
		if (hitpoints == 0)
		{
			reachedZero = true;
		}
		else if (reachedZero)
		{
			recovered = true;
		}
	}

	private boolean accept(int hitpoints, long millis)
	{
		if (died && millis - diedAt < FORGET_MILLIS && !(recovered && hitpoints == 0))
		{
			return false;
		}
		died = true;
		diedAt = millis;
		reachedZero = hitpoints == 0;
		recovered = false;
		return true;
	}
}
