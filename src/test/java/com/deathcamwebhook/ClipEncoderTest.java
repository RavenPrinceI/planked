package com.deathcamwebhook;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import java.util.Random;
import org.junit.Test;

public class ClipEncoderTest
{
	/** Random pixels, which compress badly, but the same ones on every read. */
	private static class Noise implements VideoSource
	{
		private final int count;
		private final int width;
		private final int height;

		Noise(int count, int width, int height)
		{
			this.count = count;
			this.width = width;
			this.height = height;
		}

		@Override
		public int count()
		{
			return count;
		}

		@Override
		public int width()
		{
			return width;
		}

		@Override
		public int height()
		{
			return height;
		}

		@Override
		public void read(int index, int[] argb)
		{
			assertEquals(width * height, argb.length);
			Random random = new Random(index);
			for (int i = 0; i < argb.length; i++)
			{
				argb[i] = random.nextInt(0x1000000);
			}
		}
	}

	@Test
	public void lowersQualityToFitTheLimit() throws Exception
	{
		VideoSource noise = new Noise(10, 320, 240);
		byte[] big = ClipEncoder.encode(noise, 10, 100_000_000, () -> false);
		byte[] small = ClipEncoder.encode(noise, 10, big.length / 2, () -> false);
		assertNotNull(small);
		assertTrue(small.length <= big.length / 2);
		assertEquals("ftyp", new String(small, 4, 4));
	}

	@Test
	public void givesUpWhenItCannotFit() throws Exception
	{
		assertNull(ClipEncoder.encode(new Noise(3, 320, 240), 10, 17_000, () -> false));
	}

	@Test
	public void stopsWhenCancelled() throws Exception
	{
		assertNull(ClipEncoder.encode(new Noise(3, 64, 64), 10, 1_000_000, () -> true));
	}
}
