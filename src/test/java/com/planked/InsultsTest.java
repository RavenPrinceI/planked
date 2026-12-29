package com.planked;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import java.util.Random;
import org.junit.Test;

public class InsultsTest
{
	private final Insults insults = new Insults(new Random(1));

	@Test
	public void neverRepeatsStraightAway()
	{
		String last = "";
		for (int i = 0; i < 1000; i++)
		{
			String next = insults.next(" \n");
			assertTrue(Insults.BUILT_IN.contains(next));
			assertNotEquals(last, next);
			last = next;
		}
	}

	@Test
	public void ownLinesReplaceTheBuiltInOnes()
	{
		assertEquals("sit", insults.next("\n  sit \r\n\n"));
		assertEquals("the only line may repeat", "sit", insults.next("sit"));
		assertEquals(120, insults.next("x".repeat(500)).length());
	}
}
