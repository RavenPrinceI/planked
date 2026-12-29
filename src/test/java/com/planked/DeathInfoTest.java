package com.planked;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;
import net.runelite.api.Client;
import net.runelite.api.IndexedObjectSet;
import net.runelite.api.Item;
import net.runelite.api.ItemComposition;
import net.runelite.api.ItemContainer;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.Skill;
import net.runelite.api.SkullIcon;
import net.runelite.api.WorldType;
import net.runelite.api.WorldView;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;
import org.junit.Before;
import org.junit.Test;

/** Dies to a level 106 Obor, at combat level 100, with nothing remarkable about it unless a test says so. */
public class DeathInfoTest
{
	private final Client client = mock(Client.class);
	private final Player player = mock(Player.class);
	private final NPC obor = mock(NPC.class);
	private final Player pker = mock(Player.class);
	private final Map<String, String> saved = new HashMap<>();
	private final DeathLog log = new DeathLog(new DeathLog.Store()
	{
		@Override
		public String get(String key)
		{
			return saved.get(key);
		}

		@Override
		public void set(String key, String value)
		{
			saved.put(key, value);
		}
	});

	private boolean insult = true;
	private boolean situational = true;
	private Set<Situation> situations = EnumSet.allOf(Situation.class);
	private DeathCountStyle style = DeathCountStyle.BOTH;
	private String message = "%USERNAME%/%KILLER%/%WORLD%/%TODAY%/%TOTAL%/%INSULT%";

	private final PlankedConfig config = new PlankedConfig()
	{
		@Override
		public boolean insult()
		{
			return insult;
		}

		/** Each situation gives its own name, and anything else gives "plain". */
		@Override
		public String ownInsults()
		{
			return "plain\n[food] food %FOOD%\n[prayer] prayer\n[spec] spec\n[pvp] pvp %KILLER%\n[skull] skull\n"
				+ "[weak] weak %LEVEL%\n[again] again\n[soon] soon\n[streak] streak %TODAY%";
		}

		@Override
		public boolean situational()
		{
			return situational;
		}

		@Override
		public Set<Situation> situations()
		{
			return situations;
		}

		@Override
		public int situationalChance()
		{
			return 100;
		}

		@Override
		public DeathCountStyle deathCount()
		{
			return style;
		}

		@Override
		public String message()
		{
			return message;
		}
	};

	@SuppressWarnings("unchecked")
	@Before
	public void setUp()
	{
		LocalPoint here = new LocalPoint(64, 64, -1);
		when(player.getName()).thenReturn("Zezima");
		when(player.getCombatLevel()).thenReturn(100);
		when(player.getSkullIcon()).thenReturn(SkullIcon.NONE);
		when(player.getLocalLocation()).thenReturn(here);
		when(obor.getName()).thenReturn("<col=ff>Obor</col>");
		when(obor.getCombatLevel()).thenReturn(106);
		when(obor.getInteracting()).thenReturn(player);
		when(obor.getLocalLocation()).thenReturn(here);
		when(pker.getName()).thenReturn("Pker");
		when(pker.getCombatLevel()).thenReturn(20);
		when(pker.getInteracting()).thenReturn(player);
		when(pker.getLocalLocation()).thenReturn(here);
		WorldView view = mock(WorldView.class);
		IndexedObjectSet<NPC> npcs = mock(IndexedObjectSet.class);
		IndexedObjectSet<Player> players = mock(IndexedObjectSet.class);
		when(npcs.stream()).thenAnswer(i -> Stream.of(obor));
		when(players.stream()).thenAnswer(i -> Stream.of(player, pker));
		doReturn(npcs).when(view).npcs();
		doReturn(players).when(view).players();
		when(client.getTopLevelWorldView()).thenReturn(view);
		when(client.getLocalPlayer()).thenReturn(player);
		when(client.getWorld()).thenReturn(302);
		when(client.getWorldType()).thenReturn(EnumSet.noneOf(WorldType.class));
		when(client.getRealSkillLevel(Skill.PRAYER)).thenReturn(70);
		when(client.getBoostedSkillLevel(Skill.PRAYER)).thenReturn(12);
	}

	private DeathInfo die()
	{
		return DeathInfo.capture(client, config, new Insults(new Random()), log, false);
	}

	private void carry(String... names)
	{
		Item[] items = new Item[names.length + 1];
		for (int i = 0; i < names.length; i++)
		{
			ItemComposition item = mock(ItemComposition.class);
			when(item.getName()).thenReturn(names[i]);
			when(item.getInventoryActions()).thenReturn(names[i].contains("brew")
				? new String[]{"Drink", null, null, null, "Drop"} : names[i].contains("rune")
				? new String[]{null, "Wield", null, null, "Drop"} : new String[]{"Eat", null, null, null, "Drop"});
			when(client.getItemDefinition(i)).thenReturn(item);
			items[i] = new Item(i, 1);
		}
		items[names.length] = new Item(-1, 0);
		ItemContainer inventory = mock(ItemContainer.class);
		when(inventory.getItems()).thenReturn(items);
		when(client.getItemContainer(InventoryID.INV)).thenReturn(inventory);
	}

	@Test
	public void fillsInTheMessage()
	{
		DeathInfo info = die();
		assertEquals("Zezima/Obor/302/1/1/plain", info.getMessage());
		assertEquals("Plank #1 today, #1 all time", info.getCount());
	}

	@Test
	public void countsFoodButNotRockCakesOrGear()
	{
		carry("Shark", "Dwarven rock cake", "rune sword", "Saradomin brew(3)");
		assertEquals("food 2", die().getInsult());
	}

	@Test
	public void oneBiteLeftIsNotRemarkable()
	{
		carry("Shark");
		assertEquals("plain", die().getInsult());
	}

	@Test
	public void noticesAnEmptyPrayerBarOnlyWithProtectionPrayers()
	{
		when(client.getBoostedSkillLevel(Skill.PRAYER)).thenReturn(0);
		assertEquals("prayer", die().getInsult());
		saved.clear();
		when(client.getRealSkillLevel(Skill.PRAYER)).thenReturn(42);
		assertEquals("plain", die().getInsult());
	}

	@Test
	public void noticesSpecSkullAndWeakKillers()
	{
		when(client.getVarpValue(VarPlayerID.SA_ENERGY)).thenReturn(1000);
		assertEquals("spec", die().getInsult());
		saved.clear();
		when(client.getVarpValue(anyInt())).thenReturn(0);
		when(player.getSkullIcon()).thenReturn(SkullIcon.SKULL);
		assertEquals("skull", die().getInsult());
		saved.clear();
		when(player.getSkullIcon()).thenReturn(SkullIcon.NONE);
		when(obor.getCombatLevel()).thenReturn(49);
		assertEquals("weak 49", die().getInsult());
	}

	@Test
	public void blamesPlayersOnlyWhereTheyCanAttack()
	{
		assertEquals("plain", die().getInsult());
		saved.clear();
		when(client.getVarbitValue(VarbitID.INSIDE_WILDERNESS)).thenReturn(1);
		assertEquals("pvp Pker", die().getInsult());
	}

	@Test
	public void noticesRepeats()
	{
		die();
		situations = EnumSet.of(Situation.AGAIN);
		assertEquals("again", die().getInsult());
		situations = EnumSet.of(Situation.SOON);
		assertEquals("soon", die().getInsult());
		situations = EnumSet.of(Situation.STREAK);
		assertEquals("streak 4", die().getInsult());
	}

	@Test
	public void everythingCanBeSwitchedOff()
	{
		carry("Shark", "Shark");
		situational = false;
		assertEquals("plain", die().getInsult());
		situational = true;
		situations = EnumSet.noneOf(Situation.class);
		assertEquals("plain", die().getInsult());
		insult = false;
		style = DeathCountStyle.OFF;
		DeathInfo info = die();
		assertEquals("", info.getInsult() + info.getCount());
	}

	@Test
	public void testsAreNotCounted()
	{
		DeathInfo info = DeathInfo.capture(client, config, new Insults(new Random()), log, true);
		assertEquals("Test clip from Zezima", info.getMessage());
		assertEquals("Plank #1 today, #1 all time", info.getCount());
		assertTrue(saved.isEmpty());
	}

	@Test
	public void survivesAnUnknownKiller()
	{
		when(obor.getInteracting()).thenReturn(null);
		message = "%KILLER% %LEVEL%";
		assertEquals("unknown causes ?", die().getMessage());
	}
}
