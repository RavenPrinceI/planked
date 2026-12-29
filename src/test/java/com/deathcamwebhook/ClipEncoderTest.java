package com.deathcamwebhook;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.Test;

public class ClipEncoderTest
{
	/** Noisy frames, which compress badly, with a moving square. */
	private static List<CapturedFrame> frames(int count, int width, int height) throws Exception
	{
		Random random = new Random(1);
		List<CapturedFrame> frames = new ArrayList<>();
		for (int i = 0; i < count; i++)
		{
			BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
			for (int y = 0; y < height; y++)
			{
				for (int x = 0; x < width; x++)
				{
					image.setRGB(x, y, random.nextInt(0x1000000));
				}
			}
			Graphics2D g = image.createGraphics();
			g.setColor(Color.RED);
			g.fillRect(i * 4, 20, 40, 40);
			g.dispose();
			frames.add(new CapturedFrame(i * 100L, FrameRecorder.jpeg(image)));
		}
		return frames;
	}

	@Test
	public void lowersQualityToFitTheLimit() throws Exception
	{
		List<CapturedFrame> frames = frames(10, 320, 240);
		byte[] big = ClipEncoder.encode(new ScreenVideo(frames, 10), 10, 100_000_000, () -> false);
		byte[] small = ClipEncoder.encode(new ScreenVideo(frames, 10), 10, big.length / 2, () -> false);
		assertNotNull(small);
		assertTrue(small.length <= big.length / 2);
		assertEquals("ftyp", new String(small, 4, 4));
	}

	@Test
	public void givesUpWhenItCannotFit() throws Exception
	{
		assertNull(ClipEncoder.encode(new ScreenVideo(frames(3, 320, 240), 10), 10, 17_000, () -> false));
	}

	@Test
	public void stopsWhenCancelled() throws Exception
	{
		assertNull(ClipEncoder.encode(new ScreenVideo(frames(3, 64, 64), 10), 10, 1_000_000, () -> true));
	}

	@Test
	public void survivesAResizeMidClip() throws Exception
	{
		List<CapturedFrame> frames = frames(2, 64, 64);
		frames.add(new CapturedFrame(300, frames(1, 96, 48).get(0).getJpeg()));
		assertNotNull(ClipEncoder.encode(new ScreenVideo(frames, 10), 10, 1_000_000, () -> false));
	}

	@Test
	public void scalesToEvenSizes()
	{
		BufferedImage scaled = FrameRecorder.scale(new BufferedImage(1921, 1081, BufferedImage.TYPE_INT_RGB), 1280);
		assertEquals(1280, scaled.getWidth());
		assertEquals(720, scaled.getHeight());
		assertEquals(764, FrameRecorder.scale(new BufferedImage(765, 503, BufferedImage.TYPE_INT_RGB), 1280).getWidth());
	}
}
