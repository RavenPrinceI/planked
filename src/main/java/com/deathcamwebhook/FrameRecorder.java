package com.deathcamwebhook;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.ui.DrawManager;

/**
 * Keeps the last few seconds of rendered game frames in memory as JPEGs. Frames are copied on the client
 * thread, then scaled and compressed on the executor. Adapted from Death Replay; see THIRD-PARTY-NOTICES.
 */
@Slf4j
class FrameRecorder implements Runnable
{
	/** Past this many uncompressed frames, new ones are skipped so a slow PC doesn't fall further behind. */
	private static final int MAX_PENDING = 3;
	private static final long MAX_BUFFER_BYTES = 192L * 1024 * 1024;
	private static final long EXTRA_MILLIS = 3_000;
	private static final float JPEG_QUALITY = 0.9f;

	private final Client client;
	private final DrawManager drawManager;
	private final DeathCamConfig config;
	private final ExecutorService executor;
	private final FrameBuffer buffer = new FrameBuffer(MAX_BUFFER_BYTES);
	private final AtomicInteger pending = new AtomicInteger();
	private final FrameCost cost;
	private long requestedNanos;
	private long lastCaptureNanos = System.nanoTime();

	FrameRecorder(Client client, DrawManager drawManager, DeathCamConfig config, ExecutorService executor,
		FrameCost cost)
	{
		this.client = client;
		this.drawManager = drawManager;
		this.config = config;
		this.executor = executor;
		this.cost = cost;
	}

	void start()
	{
		drawManager.registerEveryFrameListener(this);
	}

	void stop()
	{
		drawManager.unregisterEveryFrameListener(this);
		buffer.clear();
	}

	void clear()
	{
		buffer.clear();
	}

	List<CapturedFrame> between(long from, long to)
	{
		return buffer.between(from, to);
	}

	@Override
	public void run()
	{
		long now = System.nanoTime();
		if (now - lastCaptureNanos < 1_000_000_000L / Math.max(1, config.fps())
			|| pending.get() >= MAX_PENDING || !allowed())
		{
			return;
		}
		lastCaptureNanos = now;
		requestedNanos = now;
		drawManager.requestNextFrameListener(image ->
		{
			onFrame(image);
			// Includes the wait for RuneLite to read the frame back from the graphics card
			cost.add(System.nanoTime() - requestedNanos);
		});
	}

	private boolean allowed()
	{
		return client.getGameState() == GameState.LOGGED_IN
			&& !config.webhookUrl().trim().isEmpty()
			&& !visible(InterfaceID.BankpinKeypad.UNIVERSE)
			&& !visible(InterfaceID.BankpinSettings.SETTINGS)
			&& !visible(InterfaceID.WelcomeScreen.UNIVERSE);
	}

	private boolean visible(int component)
	{
		Widget widget = client.getWidget(component);
		return widget != null && !widget.isHidden();
	}

	private void onFrame(Image image)
	{
		int width = image.getWidth(null);
		int height = image.getHeight(null);
		// Checked again because a PIN screen can open between the request and the frame
		if (width < 2 || height < 2 || !allowed())
		{
			return;
		}

		// The image may be a reused back buffer, so copy it before leaving this thread
		BufferedImage copy = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = copy.createGraphics();
		g.drawImage(image, 0, 0, null);
		if (config.hideChat())
		{
			coverChat(g, width, height);
		}
		g.dispose();

		long time = System.currentTimeMillis();
		int maxWidth = config.maxWidth();
		long keep = (config.secondsBefore() + config.secondsAfter()) * 1000L + EXTRA_MILLIS;
		pending.incrementAndGet();
		try
		{
			executor.execute(() ->
			{
				try
				{
					buffer.add(new CapturedFrame(time, jpeg(scale(copy, maxWidth))), keep);
				}
				catch (IOException e)
				{
					log.debug("Unable to compress frame", e);
				}
				finally
				{
					pending.decrementAndGet();
				}
			});
		}
		catch (RejectedExecutionException e)
		{
			pending.decrementAndGet(); // shutting down
		}
	}

	private void coverChat(Graphics2D g, int width, int height)
	{
		Widget chat = client.getWidget(InterfaceID.Chatbox.UNIVERSE);
		if (chat == null || chat.isHidden())
		{
			return;
		}
		// Widgets use canvas coordinates; the frame is bigger in stretched mode
		Rectangle r = chat.getBounds();
		double sx = width / (double) client.getCanvasWidth();
		double sy = height / (double) client.getCanvasHeight();
		g.setColor(Color.BLACK);
		g.fillRect((int) (r.x * sx), (int) (r.y * sy), (int) Math.ceil(r.width * sx), (int) Math.ceil(r.height * sy));
	}

	/** Scales down to maxWidth if needed. Always returns even dimensions, which H.264 requires. */
	static BufferedImage scale(BufferedImage source, int maxWidth)
	{
		double scale = Math.min(1, maxWidth / (double) source.getWidth());
		int width = Math.max(2, (int) Math.round(source.getWidth() * scale) & ~1);
		int height = Math.max(2, (int) Math.round(source.getHeight() * scale) & ~1);
		return resize(source, width, height);
	}

	static BufferedImage resize(BufferedImage source, int width, int height)
	{
		if (width == source.getWidth() && height == source.getHeight())
		{
			return source;
		}
		BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = scaled.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		g.drawImage(source, 0, 0, width, height, null);
		g.dispose();
		return scaled;
	}

	static byte[] jpeg(BufferedImage image) throws IOException
	{
		ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
		ByteArrayOutputStream out = new ByteArrayOutputStream(128 * 1024);
		// memory-backed so ImageIO doesn't create temp files
		try (MemoryCacheImageOutputStream stream = new MemoryCacheImageOutputStream(out))
		{
			ImageWriteParam param = writer.getDefaultWriteParam();
			param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
			param.setCompressionQuality(JPEG_QUALITY);
			writer.setOutput(stream);
			writer.write(null, new IIOImage(image, null, null), param);
		}
		finally
		{
			writer.dispose();
		}
		return out.toByteArray();
	}
}
