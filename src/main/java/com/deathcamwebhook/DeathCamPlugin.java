package com.deathcamwebhook;

import com.google.gson.Gson;
import com.google.inject.Provides;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Skill;
import net.runelite.api.events.ActorDeath;
import net.runelite.api.events.CommandExecuted;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.StatChanged;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.DrawManager;
import okhttp3.OkHttpClient;

@Slf4j
@PluginDescriptor(
	name = DeathCamPlugin.NAME,
	description = "Posts a video of your death to your own Discord webhook",
	tags = {"death", "video", "clip", "replay", "discord", "webhook", "hardcore"}
)
public class DeathCamPlugin extends Plugin
{
	static final String NAME = "Death Cam Webhook";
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
	private ClipPoster poster;
	private final FrameCost cost = new FrameCost();
	private final DeathSignals deaths = new DeathSignals();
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
		poster = new ClipPoster(NAME, client, clientThread, new WebhookSender(httpClient, gson, scheduler, RETRY_MILLIS),
			this::getPluginDirectory, () -> running);
		recorder = new FrameRecorder(client, drawManager, config, captureExecutor, cost);
		filming = false;
		deaths.reset();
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
		GameState state = event.getGameState();
		if (state != GameState.LOGGED_IN && state != GameState.LOADING)
		{
			deaths.reset();
		}
		// Logging out right after a death must not lose the clip
		if (state == GameState.LOGIN_SCREEN && !filming)
		{
			recorder.clear();
		}
	}

	@Subscribe
	public void onActorDeath(ActorDeath event)
	{
		if (event.getActor() == client.getLocalPlayer()
			&& deaths.death(client.getBoostedSkillLevel(Skill.HITPOINTS), System.currentTimeMillis()))
		{
			film(false);
		}
	}

	/** Can arrive before ActorDeath, or be the only signal before the respawn. */
	@Subscribe
	public void onStatChanged(StatChanged event)
	{
		if (event.getSkill() == Skill.HITPOINTS && deaths.hitpoints(event.getBoostedLevel(), System.currentTimeMillis()))
		{
			film(false);
		}
	}

	@Subscribe
	public void onCommandExecuted(CommandExecuted event)
	{
		if ("deathcamtest".equalsIgnoreCase(event.getCommand()))
		{
			poster.tell(film(true) ? "test clip started. It ends in " + config.secondsAfter() + " seconds."
				: "can't record right now. Check the webhook URL is set.");
		}
		else if ("deathcamperf".equalsIgnoreCase(event.getCommand()))
		{
			poster.tell(cost.report("game thread", client.getFPS()));
		}
	}

	private boolean film(boolean test)
	{
		if (filming || client.getLocalPlayer() == null)
		{
			return false;
		}
		DeathInfo info = DeathInfo.capture(client, config.webhookUrl(), config.message(), "", test);
		if (info.getUrls().isEmpty())
		{
			return false;
		}

		long death = System.currentTimeMillis();
		long from = death - config.secondsBefore() * 1000L;
		long to = death + config.secondsAfter() * 1000L;
		int fps = config.fps();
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
				encodeExecutor.execute(() -> post(info, frames, fps));
			}
			catch (RejectedExecutionException e)
			{
				log.debug("Stopped before the clip was encoded");
			}
		}, to - death + SETTLE_MILLIS, TimeUnit.MILLISECONDS);
		return true;
	}

	private void post(DeathInfo info, List<CapturedFrame> frames, int fps)
	{
		try
		{
			poster.post(info, new ScreenVideo(frames, fps), fps, config.maxMegabytes(), config.keepLocalCopy());
		}
		catch (IOException e)
		{
			log.warn("Unable to read captured frames", e);
		}
	}
}
