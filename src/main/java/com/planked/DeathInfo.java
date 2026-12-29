package com.planked;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import lombok.Value;
import net.runelite.api.Actor;
import net.runelite.api.Client;
import net.runelite.api.Player;
import net.runelite.api.WorldType;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.util.Text;
import okhttp3.HttpUrl;

/** Where a clip goes and what it says, fixed at the moment of death. */
@Value
class DeathInfo
{
	private static final int MAX_MESSAGE_LENGTH = 2000;

	List<HttpUrl> urls;
	String message;
	/** Empty for none. */
	String insult;
	String fileName;

	/** Call on the client thread. */
	static DeathInfo capture(Client client, String webhookUrls, String template, String insult, boolean test)
	{
		Player player = client.getLocalPlayer();
		String name = player.getName() == null ? "Unknown" : player.getName();
		String killer = killer(client, player);
		String message = test ? "Test clip from " + name : fill(template, name, killer)
			.replace("%WORLD%", String.valueOf(client.getWorld()));
		return new DeathInfo(WebhookSender.parseUrls(webhookUrls),
			message.length() > MAX_MESSAGE_LENGTH ? message.substring(0, MAX_MESSAGE_LENGTH) : message,
			fill(insult, name, killer),
			fileName(name, LocalDateTime.now()));
	}

	private static String fill(String template, String name, String killer)
	{
		return template.replace("%USERNAME%", name).replace("%KILLER%", killer);
	}

	/** Best guess: whoever is attacking the player at the moment of death. Poison and similar give "unknown causes". */
	private static String killer(Client client, Player player)
	{
		if (client.getVarbitValue(VarbitID.INSIDE_WILDERNESS) > 0 || WorldType.isPvpWorld(client.getWorldType()))
		{
			String pker = nearestAttacker(client.getTopLevelWorldView().players().stream()
				.filter(p -> p != player), player);
			if (pker != null)
			{
				return pker;
			}
		}
		String npc = nearestAttacker(client.getTopLevelWorldView().npcs().stream()
			.filter(n -> n.getCombatLevel() > 0), player);
		return npc != null ? npc : "unknown causes";
	}

	private static String nearestAttacker(Stream<? extends Actor> actors, Player player)
	{
		return actors
			.filter(a -> a.getInteracting() == player && a.getName() != null)
			.min(Comparator.comparingInt(a -> a.getLocalLocation().distanceTo(player.getLocalLocation())))
			.map(a -> Text.removeTags(a.getName()))
			.orElse(null);
	}

	static String fileName(String player, LocalDateTime time)
	{
		return player.replaceAll("[^A-Za-z0-9-]+", "_")
			+ "-" + time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) + ".mp4";
	}
}
