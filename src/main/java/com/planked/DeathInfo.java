package com.planked;

import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import lombok.Value;
import net.runelite.api.Actor;
import net.runelite.api.Client;
import net.runelite.api.Item;
import net.runelite.api.ItemComposition;
import net.runelite.api.ItemContainer;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.Skill;
import net.runelite.api.SkullIcon;
import net.runelite.api.WorldType;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.VarPlayerID;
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
	/** Empty for none. */
	String count;
	String fileName;

	/** Call on the client thread. Tests are not counted, but show what the next death would. */
	static DeathInfo capture(Client client, PlankedConfig config, Insults insults, DeathLog log, boolean test)
	{
		Player player = client.getLocalPlayer();
		String name = player.getName() == null ? "Unknown" : player.getName();
		Actor killer = killer(client, player);
		String killerName = killer == null ? null : Text.removeTags(killer.getName());
		DeathLog.Entry entry = log.next(ZonedDateTime.now(), killerName);
		if (!test)
		{
			log.save(entry);
		}
		int food = food(client);
		UnaryOperator<String> fill = template -> template
			.replace("%USERNAME%", name)
			.replace("%KILLER%", killerName == null ? "unknown causes" : killerName)
			.replace("%WORLD%", String.valueOf(client.getWorld()))
			.replace("%LEVEL%", killer == null ? "?" : String.valueOf(killer.getCombatLevel()))
			.replace("%FOOD%", String.valueOf(food))
			.replace("%TODAY%", String.valueOf(entry.getToday()))
			.replace("%TOTAL%", String.valueOf(entry.getTotal()));

		String insult = "";
		if (config.insult())
		{
			Set<Situation> situations = EnumSet.noneOf(Situation.class);
			if (config.situational())
			{
				situations.addAll(situations(client, player, killer, entry, food));
				situations.retainAll(config.situations());
			}
			insult = fill.apply(insults.next(config.ownInsults(), situations, config.situationalChance()));
		}
		String message = test ? "Test clip from " + name : fill.apply(config.message()).replace("%INSULT%", insult);
		return new DeathInfo(WebhookSender.parseUrls(config.webhookUrl()),
			message.length() > MAX_MESSAGE_LENGTH ? message.substring(0, MAX_MESSAGE_LENGTH) : message,
			insult, fill.apply(config.deathCount().template), fileName(name, LocalDateTime.now()));
	}

	private static Set<Situation> situations(Client client, Player player, Actor killer, DeathLog.Entry entry, int food)
	{
		Set<Situation> found = EnumSet.noneOf(Situation.class);
		add(found, Situation.FOOD, food >= 2);
		// Below the level for protection prayers, an empty bar says nothing
		add(found, Situation.PRAYER, client.getRealSkillLevel(Skill.PRAYER) >= 43
			&& client.getBoostedSkillLevel(Skill.PRAYER) == 0);
		add(found, Situation.SPEC, client.getVarpValue(VarPlayerID.SA_ENERGY) >= 1000);
		add(found, Situation.PVP, killer instanceof Player);
		add(found, Situation.SKULL, player.getSkullIcon() != SkullIcon.NONE);
		add(found, Situation.WEAK, killer instanceof NPC && killer.getCombatLevel() * 2 < player.getCombatLevel());
		add(found, Situation.AGAIN, entry.isSameKiller());
		add(found, Situation.SOON, entry.isSoon());
		add(found, Situation.STREAK, entry.getToday() >= 3);
		return found;
	}

	private static void add(Set<Situation> found, Situation situation, boolean applies)
	{
		if (applies)
		{
			found.add(situation);
		}
	}

	private static int food(Client client)
	{
		ItemContainer inventory = client.getItemContainer(InventoryID.INV);
		int count = 0;
		if (inventory != null)
		{
			for (Item item : inventory.getItems())
			{
				if (item.getId() >= 0 && edible(client.getItemDefinition(item.getId())))
				{
					count++;
				}
			}
		}
		return count;
	}

	/** Rock cakes are there to hurt. */
	private static boolean edible(ItemComposition item)
	{
		String name = item.getName();
		return name.startsWith("Saradomin brew")
			|| Arrays.asList(item.getInventoryActions()).contains("Eat") && !name.contains("rock cake");
	}

	/** Best guess: whoever is attacking the player at the moment of death. Null for poison and similar. */
	private static Actor killer(Client client, Player player)
	{
		if (client.getVarbitValue(VarbitID.INSIDE_WILDERNESS) > 0 || WorldType.isPvpWorld(client.getWorldType()))
		{
			Actor pker = nearestAttacker(client.getTopLevelWorldView().players().stream()
				.filter(p -> p != player), player);
			if (pker != null)
			{
				return pker;
			}
		}
		return nearestAttacker(client.getTopLevelWorldView().npcs().stream()
			.filter(n -> n.getCombatLevel() > 0), player);
	}

	private static Actor nearestAttacker(Stream<? extends Actor> actors, Player player)
	{
		return actors
			.filter(a -> a.getInteracting() == player && a.getName() != null)
			.min(Comparator.comparingInt(a -> a.getLocalLocation().distanceTo(player.getLocalLocation())))
			.orElse(null);
	}

	static String fileName(String player, LocalDateTime time)
	{
		return player.replaceAll("[^A-Za-z0-9-]+", "_")
			+ "-" + time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) + ".mp4";
	}
}
