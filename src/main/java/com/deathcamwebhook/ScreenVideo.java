package com.deathcamwebhook;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** Resamples unevenly captured screen frames to a steady rate, so playback runs at real speed. */
class ScreenVideo implements VideoSource
{
	private final List<CapturedFrame> frames;
	private final int fps;
	private final int width;
	private final int height;
	private int shown = -1;

	ScreenVideo(List<CapturedFrame> frames, int fps) throws IOException
	{
		this.frames = frames;
		this.fps = fps;
		// The client may have been resized mid-clip; everything is fitted to the first frame
		BufferedImage first = decode(frames.get(0));
		width = first.getWidth();
		height = first.getHeight();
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
	public int count()
	{
		long millis = frames.get(frames.size() - 1).getTimeMillis() - frames.get(0).getTimeMillis();
		return (int) (millis * fps / 1000) + 1;
	}

	@Override
	public void read(int index, int[] argb) throws IOException
	{
		if (index == 0)
		{
			shown = -1;
		}
		long time = frames.get(0).getTimeMillis() + index * 1000L / fps;
		int next = Math.max(0, shown);
		while (next + 1 < frames.size() && frames.get(next + 1).getTimeMillis() <= time)
		{
			next++;
		}
		// Unchanged frames keep the pixels already in the buffer
		if (next != shown)
		{
			FrameRecorder.resize(decode(frames.get(next)), width, height).getRGB(0, 0, width, height, argb, 0, width);
			shown = next;
		}
	}

	private static BufferedImage decode(CapturedFrame frame) throws IOException
	{
		return ImageIO.read(new MemoryCacheImageInputStream(new ByteArrayInputStream(frame.getJpeg())));
	}
}
