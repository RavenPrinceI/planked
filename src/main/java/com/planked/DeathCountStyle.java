package com.planked;

import lombok.RequiredArgsConstructor;

/** What the end of a clip says about how often the player has died. */
@RequiredArgsConstructor
public enum DeathCountStyle
{
	OFF("Off", ""),
	TODAY("Today", "Plank #%TODAY% today"),
	TOTAL("All time", "Plank #%TOTAL%"),
	BOTH("Today and all time", "Plank #%TODAY% today, #%TOTAL% all time");

	private final String label;
	final String template;

	@Override
	public String toString()
	{
		return label;
	}
}
