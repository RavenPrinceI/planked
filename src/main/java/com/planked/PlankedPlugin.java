package com.planked;

import com.planked.replay.ReplayCapture;
import com.planked.replay.ReplayClip;
import com.planked.replay.ReplayVideo;
import com.google.gson.Gson;
import com.google.inject.Provides;
import java.util.Random;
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
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.FontManager;
import okhttp3.OkHttpClient;

@Slf4j
@PluginDescriptor(
	name = PlankedPlugin.NAME,
	internalName = PlankedConfig.GROUP,
	description = "Posts a 3D replay of your death, with an insult on top, to your own Discord webhook",
	tags = {"death", "video", "clip", "replay", "discord", "webhook", "hardcore", "killcam"}
)
public class PlankedPlugin extends Plugin implements ReplayCapture.Listener
{
	static final String NAME = "Planked";
	private static final long RETRY_MILLIS = 2_000;

	private final Insults insults = new Insults(new Random());

	@Inject
	private Client client;
	@Inject
	private ClientThread clientThread;
	@Inject
	private PlankedConfig config;
	@Inject
	private ConfigManager configManager;
	@Inject
	private EventBus eventBus;
	@Inject
	private OkHttpClient httpClient;
	@Inject
	private Gson gson;
	@Inject
	private ScheduledExecutorService scheduler;

	private final FrameCost cost = new FrameCost();
	private final DeathLog deaths = new DeathLog(new DeathLog.Store()
	{
		@Override
		public String get(String key)
		{
			return configManager.getRSProfileConfiguration(PlankedConfig.GROUP, key);
		}

		@Override
		public void set(String key, String value)
		{
			configManager.setRSProfileConfiguration(PlankedConfig.GROUP, key, value);
		}
	});
	private ReplayCapture capture;
	private ExecutorService renderer;
	private WebhookSender sender;
	private ClipPoster poster;
	private volatile boolean hasWebhooks;
	/** One per start, so work left over from before a restart stays cancelled. */
	private Session session;
	private volatile DeathInfo death;

	private static final class Session
	{
		private volatile boolean running = true;
	}

	@Provides
	PlankedConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(PlankedConfig.class);
	}

	@Override
	protected void startUp()
	{
		Session started = new Session();
		session = started;
		renderer = Executors.newSingleThreadExecutor(r ->
		{
			Thread thread = new Thread(r, "planked-render");
			thread.setDaemon(true);
			thread.setPriority(Thread.MIN_PRIORITY);
			return thread;
		});
		hasWebhooks = !WebhookSender.parseUrls(config.webhookUrl()).isEmpty();
		sender = new WebhookSender(httpClient, gson, scheduler, RETRY_MILLIS);
		poster = new ClipPoster(NAME, client, clientThread, sender,
			this::getPluginDirectory, () -> started.running);
		capture = new ReplayCapture(client, () -> hasWebhooks, cost, this);
		eventBus.register(capture);
	}

	@Override
	protected void shutDown()
	{
		session.running = false;
		eventBus.unregister(capture);
		capture.close();
		sender.close();
		renderer.shutdownNow();
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (PlankedConfig.GROUP.equals(event.getGroup()) && "webhookUrl".equals(event.getKey()))
		{
			hasWebhooks = !WebhookSender.parseUrls(config.webhookUrl()).isEmpty();
		}
	}

	@Override
	public void marked(boolean test)
	{
		death = DeathInfo.capture(client, config, insults, deaths, test);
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
			ReplayVideo.load(clip, config.followCamera(), info.getInsult(), info.getCount(), fps,
				FontManager.getRunescapeBoldFont(), client, clientThread, this::timed, renderer, () -> current.running, video ->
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
		if ("planktest".equalsIgnoreCase(event.getCommand()))
		{
			poster.tell(capture.test() ? "test clip started. It ends in 4 seconds."
				: "can't record right now. Check a Discord webhook URL is set.");
		}
		else if ("plankperf".equalsIgnoreCase(event.getCommand()))
		{
			poster.tell(cost.report(client.getFPS()));
		}
	}
}
