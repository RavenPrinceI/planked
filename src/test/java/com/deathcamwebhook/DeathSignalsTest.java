package com.deathcamwebhook;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class DeathSignalsTest
{
	private final DeathSignals deaths = new DeathSignals();

	@Test
	public void countsADeathOnceWhicheverSignalComesFirst()
	{
		deaths.hitpoints(30, 0);
		assertTrue(deaths.hitpoints(0, 1_000));
		assertFalse(deaths.death(0, 1_000));

		deaths.reset();
		deaths.hitpoints(30, 0);
		assertTrue("hitpoints not updated yet", deaths.death(30, 1_000));
		assertFalse(deaths.hitpoints(0, 1_020));
	}

	@Test
	public void ignoresARepeatAfterTheRespawn()
	{
		deaths.hitpoints(30, 0);
		assertTrue(deaths.hitpoints(0, 1_000));
		deaths.hitpoints(99, 6_000);
		assertFalse(deaths.death(99, 9_000));
	}

	@Test
	public void countsTheNextDeath()
	{
		deaths.hitpoints(30, 0);
		assertTrue(deaths.hitpoints(0, 1_000));
		deaths.hitpoints(99, 6_000);
		assertTrue(deaths.hitpoints(0, 20_000));
		deaths.hitpoints(99, 25_000);
		assertFalse("hitpoints not updated yet", deaths.death(5, 40_000));
		assertTrue(deaths.hitpoints(0, 40_020));
	}

	@Test
	public void recoversIfTheLastDeathNeverEnded()
	{
		assertTrue(deaths.death(50, 0));
		assertFalse(deaths.death(50, 59_000));
		assertTrue(deaths.death(50, 60_000));
	}

	@Test
	public void loggingInIsNotADeath()
	{
		assertFalse(deaths.hitpoints(0, 0));
		assertFalse(deaths.hitpoints(99, 10));
		deaths.reset();
		assertFalse(deaths.hitpoints(0, 20));
	}
}
