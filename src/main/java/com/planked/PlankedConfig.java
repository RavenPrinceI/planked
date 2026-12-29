package com.planked;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.Range;

@ConfigGroup(PlankedConfig.GROUP)
public interface PlankedConfig extends Config
{
	String GROUP = "planked";

	@ConfigItem(keyName = "webhookUrl", name = "Discord webhook URL", position = 0, secret = true,
		description = "Channel settings > Integrations > Webhooks > Copy URL. One per line for several channels."
			+ "<br>Recording is off while this is empty.")
	default String webhookUrl()
	{
		return "";
	}

	@ConfigItem(keyName = "insult", name = "Show an insult", position = 1,
		description = "Writes a random insult across the end of the clip")
	default boolean insult()
	{
		return true;
	}

	@ConfigItem(keyName = "ownInsults", name = "Your own insults", position = 2,
		description = "One per line. These replace the built-in ones."
			+ "<br>%USERNAME% and %KILLER% are filled in.")
	default String ownInsults()
	{
		return "";
	}

	@ConfigItem(keyName = "followCamera", name = "Use my camera angle", position = 3,
		description = "Turns the replay camera the way yours was facing. Off gives a steady view facing north.")
	default boolean followCamera()
	{
		return true;
	}

	@Range(min = 10, max = 50)
	@ConfigItem(keyName = "fps", name = "Frame rate", position = 4,
		description = "Higher is smoother but takes longer to post. Doesn't affect the game while you play.")
	default int fps()
	{
		return 25;
	}

	@Range(min = 1, max = 500)
	@ConfigItem(keyName = "maxMegabytes", name = "Max upload (MB)", position = 5,
		description = "Quality is lowered until the clip fits. Discord allows 20 MB on servers without boosts.")
	default int maxMegabytes()
	{
		return 19;
	}

	@ConfigItem(keyName = "keepLocalCopy", name = "Keep a local copy", position = 6,
		description = "Also saves each clip in this plugin's RuneLite data folder."
			+ "<br>Clips that fail to upload are always saved there.")
	default boolean keepLocalCopy()
	{
		return false;
	}

	@ConfigItem(keyName = "message", name = "Message", position = 7,
		description = "%USERNAME%, %KILLER% and %WORLD% are filled in")
	default String message()
	{
		return "%USERNAME% was killed by %KILLER%";
	}
}
