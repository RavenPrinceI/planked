package com.planked;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import net.runelite.http.api.RuneLiteAPI;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;
import org.junit.After;
import org.junit.Test;

public class WebhookSenderTest
{
	private static final HttpUrl HOOK = HttpUrl.get("https://discord.com/api/webhooks/1/a");
	private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();

	@After
	public void stop()
	{
		scheduler.shutdownNow();
	}

	private Call.Factory stubClient(List<Request> seen, List<String> bodies, Runnable onCall, int... statuses)
	{
		return req ->
		{
			Call call = mock(Call.class);
			doAnswer(enqueue ->
			{
				Callback cb = enqueue.getArgument(0);
				seen.add(req);
				Buffer buf = new Buffer();
				req.body().writeTo(buf);
				bodies.add(buf.readString(StandardCharsets.ISO_8859_1));
				if (onCall != null)
				{
					onCall.run();
				}
				int status = statuses[Math.min(seen.size(), statuses.length) - 1];
				Response response = new Response.Builder()
					.request(req)
					.protocol(Protocol.HTTP_1_1)
					.code(status)
					.message("status " + status)
					.body(ResponseBody.create(MediaType.parse("text/plain"), ""))
					.build();
				cb.onResponse(call, response);
				return null;
			}).when(call).enqueue(any(Callback.class));
			return call;
		};
	}

	private int send(List<Request> seen, List<String> bodies, int... statuses) throws Exception
	{
		CompletableFuture<Integer> result = new CompletableFuture<>();
		try (WebhookSender sender = new WebhookSender(stubClient(seen, bodies, null, statuses), RuneLiteAPI.GSON, scheduler, 1))
		{
			sender.send(HOOK, "Zezima was killed by \"Obor\"", "clip.mp4", "VIDEO".getBytes(), result::complete);
			return result.get(10, TimeUnit.SECONDS);
		}
	}

	@Test
	public void uploadsVideoWithUserAgentAndRetriesTransientErrors() throws Exception
	{
		List<Request> seen = new CopyOnWriteArrayList<>();
		List<String> bodies = new CopyOnWriteArrayList<>();
		assertEquals(WebhookSender.OK, send(seen, bodies, 429, 503, 200));
		assertEquals(3, seen.size());
		assertEquals(WebhookSender.USER_AGENT, seen.get(0).header("User-Agent"));
		String body = bodies.get(0);
		assertTrue(body, body.contains("name=\"payload_json\""));
		assertTrue(body, body.contains("Zezima was killed by \\\"Obor\\\""));
		assertTrue(body, body.contains("\"allowed_mentions\":{\"parse\":[]}"));
		assertTrue(body, body.contains("name=\"files[0]\"; filename=\"clip.mp4\""));
		assertTrue(body, body.contains("VIDEO"));
	}

	@Test
	public void doesNotRetryClientErrors() throws Exception
	{
		List<Request> seen = new CopyOnWriteArrayList<>();
		assertEquals(404, send(seen, new CopyOnWriteArrayList<>(), 404));
		assertEquals(1, seen.size());
	}

	@Test
	public void closeCancelsInFlightCallsAndScheduledRetries() throws Exception
	{
		List<Request> seen = new CopyOnWriteArrayList<>();
		CountDownLatch firstAttempt = new CountDownLatch(1);
		AtomicBoolean doneCalled = new AtomicBoolean();
		WebhookSender sender = new WebhookSender(
			stubClient(seen, new CopyOnWriteArrayList<>(), firstAttempt::countDown, 500),
			RuneLiteAPI.GSON, scheduler, 30);
		sender.send(HOOK, "msg", "clip.mp4", "VIDEO".getBytes(), status -> doneCalled.set(true));
		assertTrue(firstAttempt.await(5, TimeUnit.SECONDS));
		sender.close();
		scheduler.schedule(() -> { }, 120, TimeUnit.MILLISECONDS).get(5, TimeUnit.SECONDS);
		assertEquals(1, seen.size());
		assertFalse(doneCalled.get());

		Call pending = mock(Call.class);
		WebhookSender pendingSender = new WebhookSender(req -> pending, RuneLiteAPI.GSON, scheduler, 200);
		pendingSender.send(HOOK, "msg", "clip.mp4", "VIDEO".getBytes(), status -> doneCalled.set(true));
		pendingSender.close();
		verify(pending).cancel();
	}

	@Test
	public void acceptsOnlyHttpsDiscordWebhooks()
	{
		List<HttpUrl> parsed = WebhookSender.parseUrls(
			"https://discord.com/api/webhooks/1/a\n"
				+ "https://ptb.discord.com/api/webhooks/2/b\n"
				+ "https://example.com/api/webhooks/3/c\n"
				+ "http://discord.com/api/webhooks/4/d\n"
				+ "https://discord.com/not-a-webhook");
		assertEquals(2, parsed.size());
		assertTrue(WebhookSender.parseUrls("").isEmpty());
	}
}
