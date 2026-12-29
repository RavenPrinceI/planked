package com.deathcamwebhook;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class FrameBufferTest
{
	private static CapturedFrame frame(long time, int size)
	{
		return new CapturedFrame(time, new byte[size]);
	}

	@Test
	public void dropsFramesOlderThanTheWindow()
	{
		FrameBuffer buffer = new FrameBuffer(1000);
		for (int t = 0; t <= 100; t += 10)
		{
			buffer.add(frame(t, 1), 50);
		}
		assertEquals(6, buffer.between(0, 1000).size());
		assertEquals(50, buffer.between(0, 1000).get(0).getTimeMillis());
	}

	@Test
	public void staysUnderTheMemoryLimit()
	{
		FrameBuffer buffer = new FrameBuffer(100);
		for (int t = 0; t < 10; t++)
		{
			buffer.add(frame(t, 40), 1000);
		}
		assertEquals(2, buffer.between(0, 1000).size());
	}

	@Test
	public void selectsOnlyTheRequestedSpan()
	{
		FrameBuffer buffer = new FrameBuffer(1000);
		for (int t = 0; t < 10; t++)
		{
			buffer.add(frame(t, 1), 1000);
		}
		assertEquals(4, buffer.between(3, 6).size());
	}
}
