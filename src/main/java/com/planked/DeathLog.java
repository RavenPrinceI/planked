package com.planked;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import lombok.RequiredArgsConstructor;
import lombok.Value;

/** Counts one account's deaths, in RuneLite's own settings for that account. */
@RequiredArgsConstructor
class DeathLog
{
	private static final Duration SOON = Duration.ofMinutes(10);

	interface Store
	{
		/** Null if nothing was saved. */
		String get(String key);

		void set(String key, String value);
	}

	@Value
	static class Entry
	{
		ZonedDateTime time;
		String killer;
		int today;
		int total;
		boolean sameKiller;
		boolean soon;
	}

	private final Store store;

	/** What a death now would count as. The killer is null if unknown. Saves nothing. */
	Entry next(ZonedDateTime time, String killer)
	{
		boolean sameDay = time.toLocalDate().toString().equals(store.get("deathDay"));
		long since = time.toEpochSecond() - number("deathTime");
		return new Entry(time, killer, sameDay ? (int) number("deathsToday") + 1 : 1, (int) number("deathsTotal") + 1,
			killer != null && killer.equals(store.get("deathKiller")), since >= 0 && since < SOON.getSeconds());
	}

	void save(Entry entry)
	{
		LocalDate day = entry.getTime().toLocalDate();
		store.set("deathDay", day.toString());
		store.set("deathTime", String.valueOf(entry.getTime().toEpochSecond()));
		store.set("deathsToday", String.valueOf(entry.getToday()));
		store.set("deathsTotal", String.valueOf(entry.getTotal()));
		store.set("deathKiller", entry.getKiller() == null ? "" : entry.getKiller());
	}

	private long number(String key)
	{
		String value = store.get(key);
		try
		{
			return value == null ? 0 : Long.parseLong(value);
		}
		catch (NumberFormatException e)
		{
			return 0;
		}
	}
}
