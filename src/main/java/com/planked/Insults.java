package com.planked;

import java.util.List;
import java.util.Random;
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

	/** Lines written by the player, one per row, replace the built-in ones. Doesn't give the same line twice running. */
	String next(String ownLines)
	{
		List<String> own = ownLines.lines().map(String::trim).filter(line -> !line.isEmpty())
			.map(line -> line.length() > MAX_LENGTH ? line.substring(0, MAX_LENGTH) : line)
			.distinct().collect(Collectors.toList());
		List<String> lines = own.isEmpty() ? BUILT_IN : own;
		int pick = random.nextInt(lines.size());
		if (lines.get(pick).equals(last))
		{
			pick = (pick + 1) % lines.size();
		}
		last = lines.get(pick);
		return last;
	}
}
