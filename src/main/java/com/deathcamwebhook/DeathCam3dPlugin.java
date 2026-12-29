package com.deathcamwebhook;

import com.deathcamwebhook.replay.ReplayCapture;
import com.deathcamwebhook.replay.ReplayClip;
import com.deathcamwebhook.replay.ReplayVideo;
import com.google.gson.Gson;
import com.google.inject.Provides;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.BooleanSupplier;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.events.CommandExecuted;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.FontManager;
import okhttp3.OkHttpClient;

@Slf4j
@PluginDescriptor(
	name = DeathCam3dPlugin.NAME,
	description = "Posts a 3D replay of your death to your own Discord webhook, recorded as data to keep the game smooth",
	tags = {"death", "video", "clip", "replay", "discord", "webhook", "hardcore", "killcam"}
)
public class DeathCam3dPlugin extends Plugin implements ReplayCapture.Listener
{
	static final String NAME = "Death Cam 3D";
	private static final long RETRY_MILLIS = 2_000;

	@Inject
	private Client client;
	@Inject
	private ClientThread clientThread;
	@Inject
	private DeathCam3dConfig config;
	@Inject
	private EventBus eventBus;
	@Inject
	private OkHttpClient httpClient;
	@Inject
	private Gson gson;
	@Inject
	private ScheduledExecutorService scheduler;

	private final FrameCost cost = new FrameCost();
	private ReplayCapture capture;
	private ExecutorService renderer;
	private ClipPoster poster;
	/** One per start, so work left over from before a restart stays cancelled. */
	private Session session;
	private volatile DeathInfo death;

	private static final class Session
	{
		private volatile boolean running = true;
	}

	@Provides
	DeathCam3dConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(DeathCam3dConfig.class);
	}

	@Override
	protected void startUp()
	{
		Session started = new Session();
		session = started;
		renderer = Executors.newSingleThreadExecutor(r ->
		{
			Thread thread = new Thread(r, "death-cam-3d-render");
			thread.setDaemon(true);
			thread.setPriority(Thread.MIN_PRIORITY);
			return thread;
		});
		poster = new ClipPoster(NAME, client, clientThread, new WebhookSender(httpClient, gson, scheduler, RETRY_MILLIS),
			this::getPluginDirectory, () -> started.running);
		capture = new ReplayCapture(client, () -> !config.webhookUrl().trim().isEmpty(), cost, this);
		eventBus.register(capture);
	}

	@Override
	protected void shutDown()
	{
		session.running = false;
		eventBus.unregister(capture);
		capture.close();
		renderer.shutdown();
	}

	@Override
	public void marked(boolean test)
	{
		death = DeathInfo.capture(client, config.webhookUrl(), config.message(), "3d-", test);
	}

	@Override
	public void recorded(ReplayClip clip)
	{
		DeathInfo info = death;
		Session current = session;
		ClipPoster target = poster;
		int fps = config.fps();
		if (info.getUrls().isEmpty() || !current.running)
		{
			return;
		}
		try
		{
			ReplayVideo.load(clip, config.followCamera(), fps, FontManager.getRunescapeBoldFont(), client, clientThread,
				this::timed, renderer, () -> current.running, video ->
				{
					if (video == null)
					{
						target.tell("couldn't load the models for that death.");
						return;
					}
					target.post(info, video, fps, config.maxMegabytes(), config.keepLocalCopy());
				});
		}
		catch (RejectedExecutionException e)
		{
			log.debug("Stopped before the clip was drawn");
		}
	}

	private boolean timed(BooleanSupplier step)
	{
		long started = System.nanoTime();
		boolean finished = step.getAsBoolean();
		cost.add(System.nanoTime() - started);
		return finished;
	}

	@Subscribe
	public void onCommandExecuted(CommandExecuted event)
	{
		if ("deathcamtest".equalsIgnoreCase(event.getCommand()))
		{
			poster.tell(capture.test() ? "test clip started. It ends in 4 seconds."
				: "can't record right now. Check the webhook URL is set.");
		}
		else if ("deathcamperf".equalsIgnoreCase(event.getCommand()))
		{
			poster.tell(cost.report("game thread", client.getFPS()));
		}
	}
}
