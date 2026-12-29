package com.planked;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

/** Picks the line that is written across the end of a clip. */
class Insults
{
	private static final int MAX_LENGTH = 120;

	static final List<String> BUILT_IN = List.of(
		"nice clicks",
		"L",
		"rip",
		"skill issue",
		"you've been planked",
		"GG EZ",
		"imagine dying to that",
		"click better",
		"moment of silence for their knees",
		"another one for the highlight reel",
		"everyone saw that coming",
		"F in chat",
		"classic",
		"get rekt",
		"down bad",
		"you click like a storm trooper",
		"I would tell everyone that you were hacked tbh",
		"were you even looking at the screen",
		"prayer flicking? more like prayer flickering out",
		"you tank like a wet napkin",
		"Jagex should refund your membership",
		"even Zezima is embarrassed for you",
		"your gravestone spawned before you hit the floor",
		"that mob had 12 HP bro",
		"logout button was right there",
		"did you forget food exists",
		"your inventory was full of cope",
		"that was genuinely hard to watch",
		"RuneLite can't save you from yourself",
		"even the rats in Lumbridge are talking",
		"protection prayers? never heard of her",
		"actual NPC behaviour",
		"you play like your monitor is off",
		"Hans has seen fewer deaths",
		"bold of you to enter that fight with those stats",
		"the death office is naming a wing after you",
		"your clicks have a 3-tick delay and it shows",
		"somewhere a spec bar is crying",
		"eating? in this economy?",
		"your food was decorative apparently",
		"tutorial island wants you back",
		"another rep on the death animation",
		"absolute cinema for everyone else in the room",
		"POV: you lied about your KC",
		"the wiki literally has a guide for this",
		"death speedrun any%",
		"the grave digger knows you by name",
		"you play like you're on hotel wifi",
		"whoever taught you to PvM owes you an apology",
		"you just made that monster's highlight reel",
		"the only tick-perfect thing about you is dying",
		"you got outplayed by something with no brain",
		"your gear was mid and your gameplay was worse",
		"you fight like a 2005 account with 2025 gear",
		"somebody check if they were AFK or just bad");

	private final Random random;
	private String last;

	Insults(Random random)
	{
		this.random = random;
	}

	/**
	 * Lines written by the player, one per row, replace the built-in ones of the same kind. A line for one of the
	 * situations is used in the given percentage of cases. Doesn't give the same line twice running if it can help it.
	 */
	String next(String ownLines, Set<Situation> situations, int percent)
	{
		Situation situation = null;
		if (!situations.isEmpty() && random.nextInt(100) < percent)
		{
			List<Situation> choices = new ArrayList<>(situations);
			situation = choices.get(random.nextInt(choices.size()));
		}
		List<String> lines = own(ownLines, situation);
		if (lines.isEmpty())
		{
			lines = situation == null ? BUILT_IN : situation.getLines();
		}
		int pick = random.nextInt(lines.size());
		if (lines.get(pick).equals(last))
		{
			pick = (pick + 1) % lines.size();
		}
		last = lines.get(pick);
		return last;
	}

	/** The player's lines for a situation, or their general ones if it is null. */
	private static List<String> own(String ownLines, Situation situation)
	{
		return ownLines.lines().map(String::trim)
			.filter(line -> situation(line) == situation)
			.map(line -> situation == null ? line : line.substring(situation.getTag().length() + 2).trim())
			.filter(line -> !line.isEmpty())
			.map(line -> line.length() > MAX_LENGTH ? line.substring(0, MAX_LENGTH) : line)
			.distinct().collect(Collectors.toList());
	}

	private static Situation situation(String line)
	{
		String lower = line.toLowerCase(Locale.ROOT);
		for (Situation situation : Situation.values())
		{
			if (lower.startsWith("[" + situation.getTag() + "]"))
			{
				return situation;
			}
		}
		return null;
	}
}
