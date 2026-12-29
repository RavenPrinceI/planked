package com.deathcamwebhook;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.Range;
import net.runelite.client.config.Units;

@ConfigGroup(DeathCamConfig.GROUP)
public interface DeathCamConfig extends Config
{
	String GROUP = "deathcamwebhook";

	@ConfigItem(keyName = "webhookUrl", name = "Discord webhook URL", position = 0, secret = true,
		description = "Channel settings > Integrations > Webhooks > Copy URL. One per line for several channels."
			+ "<br>Recording is off while this is empty.")
	default String webhookUrl()
	{
		return "";
	}

	@Range(min = 3, max = 30)
	@Units(Units.SECONDS)
	@ConfigItem(keyName = "secondsBefore", name = "Before death", position = 1,
		description = "How much of the fight to include")
	default int secondsBefore()
	{
		return 10;
	}

	@Range(min = 1, max = 10)
	@Units(Units.SECONDS)
	@ConfigItem(keyName = "secondsAfter", name = "After death", position = 2,
		description = "How long to keep filming after you die")
	default int secondsAfter()
	{
		return 4;
	}

	@Range(min = 5, max = 30)
	@ConfigItem(keyName = "fps", name = "Frame rate", position = 3,
		description = "Higher is smoother but uses more memory and CPU")
	default int fps()
	{
		return 15;
	}

	@Range(min = 480, max = 1920)
	@Units(Units.PIXELS)
	@ConfigItem(keyName = "maxWidth", name = "Max video width", position = 4,
		description = "Wider clients are scaled down to this")
	default int maxWidth()
	{
		return 1280;
	}

	@Range(min = 1, max = 500)
	@ConfigItem(keyName = "maxMegabytes", name = "Max upload (MB)", position = 5,
		description = "Quality is lowered until the clip fits. Discord allows 20 MB on servers without boosts.")
	default int maxMegabytes()
	{
		return 19;
	}

	@ConfigItem(keyName = "hideChat", name = "Black out chat box", position = 6,
		description = "Covers the chat box in the video. Private messages shown above the chat box are not covered.")
	default boolean hideChat()
	{
		return false;
	}

	@ConfigItem(keyName = "keepLocalCopy", name = "Keep a local copy", position = 7,
		description = "Also saves each clip in this plugin's RuneLite data folder."
			+ "<br>Clips that fail to upload are always saved there.")
	default boolean keepLocalCopy()
	{
		return false;
	}

	@ConfigItem(keyName = "message", name = "Message", position = 8,
		description = "%USERNAME%, %KILLER% and %WORLD% are filled in")
	default String message()
	{
		return "%USERNAME% was killed by %KILLER%";
	}
}
