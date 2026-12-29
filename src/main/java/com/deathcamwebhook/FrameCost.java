package com.deathcamwebhook;

import java.util.Locale;

/** Measures how long a plugin holds up the game thread. Only used on that thread. */
public final class FrameCost
{
	private long since = System.nanoTime();
	private long total;
	private long worst;

	public void add(long nanos)
	{
		total += nanos;
		worst = Math.max(worst, nanos);
	}

	/** Summarises the time since the last report, then starts again. */
	String report(String plugin, int fps)
	{
		long now = System.nanoTime();
		double seconds = Math.max(1e-9, (now - since) / 1e9);
		String text = String.format(Locale.ROOT,
			"%s: %.2f ms of game time per second, worst single hit %.2f ms, over the last %.0f s (now %d FPS).",
			plugin, total / 1e6 / seconds, worst / 1e6, seconds, fps);
		since = now;
		total = worst = 0;
		return text;
	}
}
