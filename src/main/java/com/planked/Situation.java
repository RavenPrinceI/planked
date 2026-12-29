package com.planked;

import java.util.List;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** Something about a death that has insults of its own. */
@Getter
@RequiredArgsConstructor
public enum Situation
{
	FOOD("Food left", "food", List.of(
		"%FOOD% food left. saving it for a picnic?",
		"you know you can eat the food, right?",
		"died with %FOOD% food in the bag",
		"the food goes in your mouth, not your inventory")),
	PRAYER("Out of prayer", "prayer", List.of(
		"out of prayer and out of luck",
		"0 prayer points, 0 hitpoints, 0 excuses",
		"the altar misses you")),
	SPEC("Full spec bar", "spec", List.of(
		"100% spec, 0% hitpoints",
		"saving that spec for the next life?",
		"full spec bar, empty health bar")),
	PVP("Player killer", "pvp", List.of(
		"%KILLER% is telling the whole clan about this",
		"outclicked by %KILLER%",
		"free kill for %KILLER%")),
	SKULL("Skulled", "skull", List.of(
		"skulled, confident, dead",
		"the skull was a nice touch",
		"nobody made you skull up")),
	WEAK("Weak killer", "weak", List.of(
		"you lost to a level %LEVEL%",
		"level %LEVEL%. let that sink in",
		"%KILLER% wasn't even trying")),
	AGAIN("Same killer", "again", List.of(
		"%KILLER% again?",
		"%KILLER% has your number",
		"%KILLER% is starting to feel bad for you")),
	SOON("Died just before", "soon", List.of(
		"back already?",
		"that didn't take long",
		"the gravestone from last time is still warm")),
	STREAK("3+ deaths today", "streak", List.of(
		"that's %TODAY% today. want a loyalty card?",
		"%TODAY% deaths today and the day isn't over",
		"plank number %TODAY%. collect them all"));

	private final String label;
	/** Starts a player's own line for this situation, as in "[food] eat something". */
	private final String tag;
	private final List<String> lines;

	/** Shown in the settings. */
	@Override
	public String toString()
	{
		return label + " [" + tag + "]";
	}
}
