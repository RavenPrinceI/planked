package com.planked;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

public class DeathLogTest
{
	private static final ZonedDateTime EVENING = ZonedDateTime.parse("2026-12-29T23:00:00Z");

	private final Map<String, String> saved = new HashMap<>();
	private final DeathLog log = new DeathLog(new DeathLog.Store()
	{
		@Override
		public String get(String key)
		{
			return saved.get(key);
		}

		@Override
		public void set(String key, String value)
		{
			saved.put(key, value);
		}
	});

	private DeathLog.Entry die(ZonedDateTime time, String killer)
	{
		DeathLog.Entry entry = log.next(time, killer);
		log.save(entry);
		return entry;
	}

	@Test
	public void startsAgainEachDayButKeepsTheTotal()
	{
		assertEquals(1, die(EVENING, "Obor").getToday());
		assertEquals(2, die(EVENING.plusMinutes(30), "Obor").getToday());
		DeathLog.Entry tomorrow = die(EVENING.plusHours(2), "Obor");
		assertEquals(1, tomorrow.getToday());
		assertEquals(3, tomorrow.getTotal());
	}

	@Test
	public void lookingDoesNotCount()
	{
		log.next(EVENING, "Obor");
		assertTrue(saved.isEmpty());
		assertEquals(1, die(EVENING, "Obor").getTotal());
	}

	@Test
	public void noticesTheSameKillerAndQuickDeaths()
	{
		DeathLog.Entry first = die(EVENING, "Obor");
		assertFalse(first.isSameKiller() || first.isSoon());
		DeathLog.Entry second = die(EVENING.plusMinutes(9), "Obor");
		assertTrue(second.isSameKiller() && second.isSoon());
		DeathLog.Entry third = die(EVENING.plusMinutes(20), null);
		assertFalse(third.isSameKiller() || third.isSoon());
		assertFalse("two unknown killers may differ", die(EVENING.plusMinutes(40), null).isSameKiller());
	}

	@Test
	public void survivesBrokenSettings()
	{
		saved.put("deathsTotal", "lots");
		assertEquals(1, die(EVENING, "Obor").getTotal());
	}
}
