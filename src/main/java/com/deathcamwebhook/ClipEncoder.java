package com.deathcamwebhook;

import com.deathcamwebhook.video.H264Encoder;
import com.deathcamwebhook.video.Mp4Writer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.function.BooleanSupplier;

/** Encodes a video as an MP4 that fits a size limit. */
final class ClipEncoder
{
	private static final int START_QP = 24;
	private static final int MAX_QP = 48;
	private static final int QP_STEP = 6;
	private static final int KEY_SECONDS = 4;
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
	static byte[] encode(VideoSource source, int fps, long maxBytes, BooleanSupplier cancelled) throws IOException
	{
		for (int qp = START_QP; qp <= MAX_QP && !cancelled.getAsBoolean(); qp += QP_STEP)
		{
			byte[] video = attempt(source, fps, qp, maxBytes, cancelled);
			if (video != null)
			{
				return video;
			}
		}
		return null;
	}

	private static byte[] attempt(VideoSource source, int fps, int qp, long maxBytes, BooleanSupplier cancelled)
		throws IOException
	{
		int width = source.width();
		int height = source.height();
		H264Encoder encoder = new H264Encoder(width, height, fps);
		encoder.setKeyInterval(fps * KEY_SECONDS);
		encoder.setQp(qp);
		Mp4Writer mp4 = new Mp4Writer(width, height, fps, encoder.sps(), encoder.pps());
		ByteArrayOutputStream media = new ByteArrayOutputStream(1 << 20);

		int[] pixels = new int[width * height];
		int count = source.count();
		for (int i = 0; i < count; i++)
		{
			source.read(i, pixels);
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
}
