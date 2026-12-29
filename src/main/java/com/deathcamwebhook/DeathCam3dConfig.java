package com.deathcamwebhook;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.Range;

@ConfigGroup(DeathCam3dConfig.GROUP)
public interface DeathCam3dConfig extends Config
{
	String GROUP = "deathcamwebhook3d";

	@ConfigItem(keyName = "webhookUrl", name = "Discord webhook URL", position = 0, secret = true,
		description = "Channel settings > Integrations > Webhooks > Copy URL. One per line for several channels."
			+ "<br>Recording is off while this is empty.")
	default String webhookUrl()
	{
		return "";
	}

	@ConfigItem(keyName = "followCamera", name = "Use my camera angle", position = 1,
		description = "Turns the replay camera the way yours was facing. Off gives a steady view facing north.")
	default boolean followCamera()
	{
		return true;
	}

	@Range(min = 10, max = 50)
	@ConfigItem(keyName = "fps", name = "Frame rate", position = 2,
		description = "Higher is smoother but takes longer to post. Doesn't affect the game while you play.")
	default int fps()
	{
		return 25;
	}

	@Range(min = 1, max = 500)
	@ConfigItem(keyName = "maxMegabytes", name = "Max upload (MB)", position = 3,
		description = "Quality is lowered until the clip fits. Discord allows 20 MB on servers without boosts.")
	default int maxMegabytes()
	{
		return 19;
	}

	@ConfigItem(keyName = "keepLocalCopy", name = "Keep a local copy", position = 4,
		description = "Also saves each clip in this plugin's RuneLite data folder."
			+ "<br>Clips that fail to upload are always saved there.")
	default boolean keepLocalCopy()
	{
		return false;
	}

	@ConfigItem(keyName = "message", name = "Message", position = 5,
		description = "%USERNAME%, %KILLER% and %WORLD% are filled in")
	default String message()
	{
		return "%USERNAME% was killed by %KILLER%";
	}
}
