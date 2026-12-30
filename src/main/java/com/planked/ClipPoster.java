package com.planked;

import java.io.IOException;
import java.io.OutputStream;
import java.util.function.BooleanSupplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.util.Filepath;
import okhttp3.HttpUrl;

/** Encodes a clip, uploads it, and tells the player how it went. */
@Slf4j
@RequiredArgsConstructor
class ClipPoster
{
	interface Folder
	{
		Filepath get() throws IOException;
	}

	private static final long MEGABYTE = 1024 * 1024;

	private final String plugin;
	private final Client client;
	private final ClientThread clientThread;
	private final WebhookSender sender;
	private final Folder folder;
	private final BooleanSupplier running;

	/** Slow; call on a background thread. */
	void post(DeathInfo info, VideoSource source, int fps, int maxMegabytes, boolean keepLocalCopy)
	{
		byte[] video;
		long started = System.nanoTime();
		try
		{
			video = ClipEncoder.encode(source, fps, maxMegabytes * MEGABYTE, () -> !running.getAsBoolean());
		}
		catch (IOException | RuntimeException e)
		{
			log.warn("Unable to encode death clip", e);
			video = null;
		}
		if (!running.getAsBoolean())
		{
			return;
		}
		if (video == null)
		{
			tell("couldn't make a video of that death.");
			return;
		}
		log.debug("{}: {} bytes in {} ms", plugin, video.length, (System.nanoTime() - started) / 1_000_000);

		byte[] clip = video;
		boolean saved = keepLocalCopy && save(info.getFileName(), clip);
		for (HttpUrl url : info.getUrls())
		{
			sender.send(url, info.getMessage(), info.getFileName(), clip, status ->
			{
				if (status == WebhookSender.OK)
				{
					tell("clip posted to Discord.");
					return;
				}
				boolean kept = saved || save(info.getFileName(), clip);
				tell("upload failed (" + reason(status) + ")."
					+ (kept ? " The clip was saved in the plugin's data folder." : ""));
			});
		}
	}

	private static String reason(int status)
	{
		switch (status)
		{
			case WebhookSender.NETWORK_ERROR:
				return "couldn't reach Discord";
			case 401:
			case 404:
				return "the webhook URL is wrong or was deleted";
			case 413:
				return "too big, lower Max upload in the settings";
			default:
				return "HTTP " + status;
		}
	}

	private boolean save(String fileName, byte[] clip)
	{
		try
		{
			Filepath directory = folder.get();
			directory.createDirectories();
			try (OutputStream out = directory.joinSegment(fileName).openOutputStream())
			{
				out.write(clip);
			}
			return true;
		}
		catch (IOException | RuntimeException e)
		{
			log.warn("Unable to save death clip", e);
			return false;
		}
	}

	/** Shows a game message, from any thread. */
	void tell(String message)
	{
		clientThread.invokeLater(() ->
		{
			if (client.getGameState() == GameState.LOGGED_IN)
			{
				client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", plugin + ": " + message, null);
			}
		});
	}
}
