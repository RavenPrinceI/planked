package com.planked;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import org.junit.Test;

public class InsultsTest
{
	private static final Set<Situation> NONE = EnumSet.noneOf(Situation.class);
	private static final Set<Situation> FOOD = EnumSet.of(Situation.FOOD);

	private final Insults insults = new Insults(new Random(1));

	@Test
	public void neverRepeatsStraightAway()
	{
		String last = "";
		for (int i = 0; i < 1000; i++)
		{
			String next = insults.next(" \n", NONE, 100);
			assertTrue(Insults.BUILT_IN.contains(next));
			assertNotEquals(last, next);
			last = next;
		}
	}

	@Test
	public void ownLinesReplaceTheBuiltInOnes()
	{
		assertEquals("sit", insults.next("\n  sit \r\n\n", NONE, 100));
		assertEquals("the only line may repeat", "sit", insults.next("sit", NONE, 100));
		assertEquals(120, insults.next("x".repeat(500), NONE, 100).length());
	}

	@Test
	public void reactsAsOftenAsAsked()
	{
		int reactions = 0;
		for (int i = 0; i < 1000; i++)
		{
			assertTrue(Situation.FOOD.getLines().contains(insults.next("", FOOD, 100)));
			assertTrue(Insults.BUILT_IN.contains(insults.next("", FOOD, 0)));
			reactions += Situation.FOOD.getLines().contains(insults.next("", FOOD, 60)) ? 1 : 0;
		}
		assertEquals(600, reactions, 60);
	}

	@Test
	public void usesEverySituationThatApplies()
	{
		Set<String> seen = new HashSet<>();
		for (int i = 0; i < 200; i++)
		{
			seen.add(insults.next("[food] a\n[SPEC] b", EnumSet.of(Situation.FOOD, Situation.SPEC), 100));
		}
		assertEquals(Set.of("a", "b"), seen);
	}

	@Test
	public void ownTaggedLinesStayWithTheirSituation()
	{
		String own = "[food] eat\ngeneral\n[other] kept as it is";
		assertEquals("eat", insults.next(own, FOOD, 100));
		assertTrue(Situation.SPEC.getLines().contains(insults.next(own, EnumSet.of(Situation.SPEC), 100)));
		for (int i = 0; i < 100; i++)
		{
			assertTrue(Set.of("general", "[other] kept as it is").contains(insults.next(own, NONE, 100)));
		}
		assertTrue(Insults.BUILT_IN.contains(insults.next("[food] eat\n[food]", NONE, 100)));
	}
}
