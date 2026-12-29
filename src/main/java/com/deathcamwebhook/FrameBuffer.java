package com.deathcamwebhook;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** Recent frames, oldest first, bounded by age and by size. */
class FrameBuffer
{
	private final long maxBytes;
	private final ArrayDeque<CapturedFrame> frames = new ArrayDeque<>();
	private long bytes;

	FrameBuffer(long maxBytes)
	{
		this.maxBytes = maxBytes;
	}

	synchronized void add(CapturedFrame frame, long keepMillis)
	{
		frames.addLast(frame);
		bytes += frame.getJpeg().length;
		while (frames.size() > 1
			&& (bytes > maxBytes || frames.peekFirst().getTimeMillis() < frame.getTimeMillis() - keepMillis))
		{
			bytes -= frames.removeFirst().getJpeg().length;
		}
	}

	synchronized List<CapturedFrame> between(long from, long to)
	{
		List<CapturedFrame> result = new ArrayList<>();
		for (CapturedFrame frame : frames)
		{
			if (frame.getTimeMillis() >= from && frame.getTimeMillis() <= to)
			{
				result.add(frame);
			}
		}
		return result;
	}

	synchronized void clear()
	{
		frames.clear();
		bytes = 0;
	}
}
