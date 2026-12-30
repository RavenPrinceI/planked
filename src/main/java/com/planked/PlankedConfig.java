package com.planked;

import java.util.EnumSet;
import java.util.Set;
import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Range;
import net.runelite.client.config.Units;

@ConfigGroup(PlankedConfig.GROUP)
public interface PlankedConfig extends Config
{
	String GROUP = "planked";

	@ConfigItem(keyName = "webhookUrl", name = "Discord webhook URL", position = 0, secret = true,
		warning = "This feature submits your IP address to a 3rd-party server not controlled or verified by RuneLite developers",
		description = "Channel settings > Integrations > Webhooks > Copy URL. One per line for several channels."
			+ "<br>Recording is off until a Discord webhook URL is set.")
	default String webhookUrl()
	{
		return "";
	}

	@ConfigSection(name = "Insults", description = "Text across the end of the clip", position = 1)
	String INSULTS = "insults";

	@ConfigItem(keyName = "insult", name = "Show an insult", position = 0, section = INSULTS,
		description = "Writes a random insult across the end of the clip")
	default boolean insult()
	{
		return true;
	}

	@ConfigItem(keyName = "ownInsults", name = "Your own insults", position = 1, section = INSULTS,
		description = "One per line. These replace the built-in ones."
			+ "<br>Start a line with a tag such as [food] to keep it for that situation."
			+ "<br>%USERNAME%, %KILLER%, %LEVEL% (the killer's), %FOOD%, %TODAY% and %TOTAL% are filled in.")
	default String ownInsults()
	{
		return "";
	}

	@ConfigItem(keyName = "situational", name = "React to the situation", position = 2, section = INSULTS,
		description = "Sometimes picks an insult about how you died, such as dying with food left.<br>Needs insults to be on.")
	default boolean situational()
	{
		return true;
	}

	@ConfigItem(keyName = "situations", name = "React to", position = 3, section = INSULTS,
		description = "Which situations to react to. Ctrl-click to pick several.")
	default Set<Situation> situations()
	{
		return EnumSet.allOf(Situation.class);
	}

	@Range(max = 100)
	@Units(Units.PERCENT)
	@ConfigItem(keyName = "situationalChance", name = "React how often", position = 4, section = INSULTS,
		description = "When a situation applies, the chance that the insult is about it")
	default int situationalChance()
	{
		return 60;
	}

	@ConfigSection(name = "Death count", description = "How often this account has died while Planked was recording", position = 2)
	String COUNT = "count";

	@ConfigItem(keyName = "deathCount", name = "Show on the clip", position = 0, section = COUNT,
		description = "Writes a line such as Plank #3 today at the end of the clip.<br>Counted per account, on this computer or your RuneLite profile.")
	default DeathCountStyle deathCount()
	{
		return DeathCountStyle.TODAY;
	}

	@ConfigSection(name = "Video", description = "How the clip is drawn and saved", position = 3)
	String VIDEO = "video";

	@ConfigItem(keyName = "followCamera", name = "Use my camera angle", position = 0, section = VIDEO,
		description = "Turns the replay camera the way yours was facing. Off gives a steady view facing north.")
	default boolean followCamera()
	{
		return true;
	}

	@Range(min = 10, max = 50)
	@ConfigItem(keyName = "fps", name = "Frame rate", position = 1, section = VIDEO,
		description = "Higher is smoother but takes longer to post. Doesn't affect the game while you play.")
	default int fps()
	{
		return 25;
	}

	@Range(min = 1, max = 500)
	@ConfigItem(keyName = "maxMegabytes", name = "Max upload (MB)", position = 2, section = VIDEO,
		description = "Quality is lowered until the clip fits. Discord allows 20 MB on servers without boosts.")
	default int maxMegabytes()
	{
		return 19;
	}

	@ConfigItem(keyName = "keepLocalCopy", name = "Keep a local copy", position = 3, section = VIDEO,
		description = "Also saves each clip in this plugin's RuneLite data folder."
			+ "<br>Clips that fail to upload are always saved there.")
	default boolean keepLocalCopy()
	{
		return false;
	}

	@ConfigSection(name = "Discord message", description = "The text posted with the clip", position = 4)
	String DISCORD = "discord";

	@ConfigItem(keyName = "message", name = "Message", position = 0, section = DISCORD,
		description = "%USERNAME%, %KILLER%, %WORLD%, %TODAY%, %TOTAL% and %INSULT% are filled in")
	default String message()
	{
		return "%USERNAME% was killed by %KILLER%";
	}}
