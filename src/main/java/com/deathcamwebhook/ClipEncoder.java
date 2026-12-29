package com.deathcamwebhook;

import com.deathcamwebhook.video.H264Encoder;
import com.deathcamwebhook.video.Mp4Writer;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** Turns buffered frames into an MP4 that fits a size limit. */
final class ClipEncoder
{
	private static final int START_QP = 24;
	private static final int MAX_QP = 48;
	private static final int QP_STEP = 6;
	/** Room for the MP4 index: a few bytes per frame plus fixed headers. */
	private static final int INDEX_BYTES = 16 * 1024;

	private ClipEncoder()
	{
	}

	/**
	 * Lowers quality until the clip fits. Each step of 6 roughly halves the size, and an attempt is abandoned
	 * as soon as it goes over.
	 *
	 * @return the video, or null if it can't be made small enough or was cancelled
	 */
	static byte[] encode(List<CapturedFrame> frames, int fps, long maxBytes, BooleanSupplier cancelled)
		throws IOException
	{
		for (int qp = START_QP; qp <= MAX_QP && !cancelled.getAsBoolean(); qp += QP_STEP)
		{
			byte[] video = attempt(frames, fps, qp, maxBytes, cancelled);
			if (video != null)
			{
				return video;
			}
		}
		return null;
	}

	private static byte[] attempt(List<CapturedFrame> frames, int fps, int qp, long maxBytes, BooleanSupplier cancelled)
		throws IOException
	{
		// The client may have been resized mid-clip; everything is fitted to the first frame
		BufferedImage image = decode(frames.get(0));
		int width = image.getWidth();
		int height = image.getHeight();
		int[] pixels = image.getRGB(0, 0, width, height, null, 0, width);

		H264Encoder encoder = new H264Encoder(width, height, fps);
		encoder.setKeyInterval(fps * 4);
		encoder.setQp(qp);
		Mp4Writer mp4 = new Mp4Writer(width, height, fps, encoder.sps(), encoder.pps());
		ByteArrayOutputStream media = new ByteArrayOutputStream(1 << 20);

		// Frames arrive unevenly, so resample them to a steady rate to keep playback at real speed
		long start = frames.get(0).getTimeMillis();
		long end = frames.get(frames.size() - 1).getTimeMillis();
		int count = (int) ((end - start) * fps / 1000) + 1;
		int shown = 0;
		for (int i = 0; i < count; i++)
		{
			long time = start + i * 1000L / fps;
			int index = shown;
			while (index + 1 < frames.size() && frames.get(index + 1).getTimeMillis() <= time)
			{
				index++;
			}
			if (index != shown)
			{
				image = FrameRecorder.resize(decode(frames.get(index)), width, height);
				image.getRGB(0, 0, width, height, pixels, 0, width);
				shown = index;
			}
			mp4.addFrame(encoder.encode(pixels, i == 0), media);
			if (media.size() > maxBytes - INDEX_BYTES || cancelled.getAsBoolean())
			{
				return null;
			}
		}

		ByteArrayOutputStream out = new ByteArrayOutputStream(media.size() + INDEX_BYTES);
		mp4.finish(out, new ByteArrayInputStream(media.toByteArray()));
		return out.toByteArray();
	}

	private static BufferedImage decode(CapturedFrame frame) throws IOException
	{
		return ImageIO.read(new MemoryCacheImageInputStream(new ByteArrayInputStream(frame.getJpeg())));
	}
}
