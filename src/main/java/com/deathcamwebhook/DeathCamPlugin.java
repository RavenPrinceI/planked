package com.deathcamwebhook;

import com.google.gson.Gson;
import com.google.inject.Provides;
import java.io.IOException;
import java.io.OutputStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Actor;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Player;
import net.runelite.api.WorldType;
import net.runelite.api.events.ActorDeath;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.DrawManager;
import net.runelite.client.util.Filepath;
import net.runelite.client.util.Text;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;

@Slf4j
@PluginDescriptor(
	name = "Death Cam Webhook",
	description = "Posts a video of your death to your own Discord webhook",
	tags = {"death", "video", "clip", "replay", "discord", "webhook", "hardcore"}
)
public class DeathCamPlugin extends Plugin
{
	private static final int MAX_MESSAGE_LENGTH = 2000;
	private static final long MEGABYTE = 1024 * 1024;
	/** Lets frames already being compressed reach the buffer. */
	private static final long SETTLE_MILLIS = 300;
	private static final long RETRY_MILLIS = 2_000;

	@Inject
	private Client client;
	@Inject
	private ClientThread clientThread;
	@Inject
	private DrawManager drawManager;
	@Inject
	private DeathCamConfig config;
	@Inject
	private OkHttpClient httpClient;
	@Inject
	private Gson gson;
	@Inject
	private ScheduledExecutorService scheduler;

	private ExecutorService captureExecutor;
	private ExecutorService encodeExecutor;
	private FrameRecorder recorder;
	private WebhookSender sender;
	private volatile boolean running;
	/** A death whose last seconds are still being filmed. */
	private volatile boolean filming;

	@Provides
	DeathCamConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(DeathCamConfig.class);
	}

	@Override
	protected void startUp()
	{
		// Separate threads, so a long encode never costs frames of the next clip
		captureExecutor = Executors.newSingleThreadExecutor(r -> thread(r, "death-cam-capture"));
		encodeExecutor = Executors.newSingleThreadExecutor(r -> thread(r, "death-cam-encode"));
		sender = new WebhookSender(httpClient, gson, scheduler, RETRY_MILLIS);
		recorder = new FrameRecorder(client, drawManager, config, captureExecutor);
		filming = false;
		running = true;
		recorder.start();
	}

	@Override
	protected void shutDown()
	{
		running = false;
		recorder.stop();
		captureExecutor.shutdown();
		encodeExecutor.shutdown();
	}

	private static Thread thread(Runnable r, String name)
	{
		Thread thread = new Thread(r, name);
		thread.setDaemon(true);
		thread.setPriority(Thread.MIN_PRIORITY);
		return thread;
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		// Logging out right after a death must not lose the clip
		if (event.getGameState() == GameState.LOGIN_SCREEN && !filming)
		{
			recorder.clear();
		}
	}

	@Subscribe
	public void onActorDeath(ActorDeath event)
	{
		Player player = client.getLocalPlayer();
		if (event.getActor() != player || filming)
		{
			return;
		}
		List<HttpUrl> urls = WebhookSender.parseUrls(config.webhookUrl());
		if (urls.isEmpty())
		{
			return;
		}

		// Everything about the game is read now, on the client thread
		String name = player.getName() == null ? "Unknown" : player.getName();
		String message = config.message()
			.replace("%USERNAME%", name)
			.replace("%KILLER%", killerName(player))
			.replace("%WORLD%", String.valueOf(client.getWorld()));
		String text = message.length() > MAX_MESSAGE_LENGTH ? message.substring(0, MAX_MESSAGE_LENGTH) : message;
		String fileName = fileName(name, LocalDateTime.now());
		long death = System.currentTimeMillis();
		long from = death - config.secondsBefore() * 1000L;
		long to = death + config.secondsAfter() * 1000L;
		int fps = config.fps();
		long maxBytes = config.maxMegabytes() * MEGABYTE;

		filming = true;
		scheduler.schedule(() ->
		{
			List<CapturedFrame> frames = recorder.between(from, to);
			filming = false;
			if (client.getGameState() == GameState.LOGIN_SCREEN)
			{
				recorder.clear();
			}
			if (frames.isEmpty() || !running)
			{
				log.debug("No frames to post for this death");
				return;
			}
			try
			{
				encodeExecutor.execute(() -> post(urls, text, fileName, frames, fps, maxBytes));
			}
			catch (RejectedExecutionException e)
			{
				log.debug("Stopped before the clip was encoded");
			}
		}, to - death + SETTLE_MILLIS, TimeUnit.MILLISECONDS);
	}

	private void post(List<HttpUrl> urls, String text, String fileName, List<CapturedFrame> frames, int fps, long maxBytes)
	{
		byte[] video;
		try
		{
			video = ClipEncoder.encode(frames, fps, maxBytes, () -> !running);
		}
		catch (IOException | RuntimeException e)
		{
			log.warn("Unable to encode death clip", e);
			video = null;
		}
		if (!running)
		{
			return;
		}
		if (video == null)
		{
			notifyPlayer("Death Cam: couldn't make a video of that death.");
			return;
		}

		byte[] clip = video;
		boolean saved = config.keepLocalCopy() && save(fileName, clip);
		for (HttpUrl url : urls)
		{
			sender.send(url, text, fileName, clip, status ->
			{
				if (status == WebhookSender.OK)
				{
					notifyPlayer("Death Cam: clip posted to Discord.");
					return;
				}
				boolean kept = saved || save(fileName, clip);
				notifyPlayer("Death Cam: upload failed (" + reason(status) + ")."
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
			Filepath directory = getPluginDirectory();
			directory.createDirectories();
			try (OutputStream out = directory.joinSegment(fileName).openOutputStream())
			{
				out.write(clip);
			}
			return true;
		}
		catch (IOException e)
		{
			log.warn("Unable to save death clip", e);
			return false;
		}
	}

	private void notifyPlayer(String message)
	{
		clientThread.invokeLater(() ->
		{
			if (client.getGameState() == GameState.LOGGED_IN)
			{
				client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", message, null);
			}
		});
	}

	/** Best guess: whoever is attacking the player at the moment of death. Poison and similar give "unknown causes". */
	private String killerName(Player player)
	{
		if (client.getVarbitValue(VarbitID.INSIDE_WILDERNESS) > 0 || WorldType.isPvpWorld(client.getWorldType()))
		{
			String pker = nearestAttacker(client.getTopLevelWorldView().players().stream()
				.filter(p -> p != player), player);
			if (pker != null)
			{
				return pker;
			}
		}
		String npc = nearestAttacker(client.getTopLevelWorldView().npcs().stream()
			.filter(n -> n.getCombatLevel() > 0), player);
		return npc != null ? npc : "unknown causes";
	}

	private static String nearestAttacker(Stream<? extends Actor> actors, Player player)
	{
		return actors
			.filter(a -> a.getInteracting() == player && a.getName() != null)
			.min(Comparator.comparingInt(a -> a.getLocalLocation().distanceTo(player.getLocalLocation())))
			.map(a -> Text.removeTags(a.getName()))
			.orElse(null);
	}

	static String fileName(String player, LocalDateTime time)
	{
		return player.replaceAll("[^A-Za-z0-9-]+", "_")
			+ "-" + time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) + ".mp4";
	}
}
