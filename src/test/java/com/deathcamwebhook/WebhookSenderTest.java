package com.deathcamwebhook;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import com.google.gson.Gson;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class WebhookSenderTest
{
	private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
	private final List<String> bodies = new CopyOnWriteArrayList<>();
	private HttpServer server;
	private int[] statuses;

	@Before
	public void start() throws Exception
	{
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", exchange ->
		{
			bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1));
			int status = statuses[Math.min(bodies.size(), statuses.length) - 1];
			exchange.sendResponseHeaders(status, -1);
			exchange.close();
		});
		server.start();
	}

	@After
	public void stop()
	{
		server.stop(0);
		scheduler.shutdownNow();
	}

	private int send(int... statuses) throws Exception
	{
		this.statuses = statuses;
		CompletableFuture<Integer> result = new CompletableFuture<>();
		HttpUrl url = HttpUrl.get("http://127.0.0.1:" + server.getAddress().getPort() + "/hook");
		new WebhookSender(new OkHttpClient(), new Gson(), scheduler, 1)
			.send(url, "Zezima was killed by \"Obor\"", "clip.mp4", "VIDEO".getBytes(), result::complete);
		return result.get(10, TimeUnit.SECONDS);
	}

	@Test
	public void uploadsTheVideoAsAnAttachment() throws Exception
	{
		assertEquals(WebhookSender.OK, send(200));
		String body = bodies.get(0);
		assertTrue(body, body.contains("name=\"payload_json\""));
		assertTrue(body, body.contains("Zezima was killed by \\\"Obor\\\""));
		assertTrue(body, body.contains("\"allowed_mentions\":{\"parse\":[]}"));
		assertTrue(body, body.contains("name=\"files[0]\"; filename=\"clip.mp4\""));
		assertTrue(body, body.contains("VIDEO"));
	}

	@Test
	public void retriesWhenDiscordIsBusy() throws Exception
	{
		assertEquals(WebhookSender.OK, send(429, 503, 200));
		assertEquals(3, bodies.size());
	}

	@Test
	public void givesUpAfterFourAttempts() throws Exception
	{
		assertEquals(500, send(500));
		assertEquals(4, bodies.size());
	}

	@Test
	public void doesNotRetryADeletedWebhook() throws Exception
	{
		assertEquals(404, send(404));
		assertEquals(1, bodies.size());
	}

	@Test
	public void readsOneUrlPerLineAndIgnoresJunk()
	{
		assertEquals(2, WebhookSender.parseUrls(
			"https://discord.com/api/webhooks/1/a\n\nnot a url\nhttp://insecure.example\nhttps://discord.com/api/webhooks/2/b").size());
		assertTrue(WebhookSender.parseUrls("").isEmpty());
	}
}
