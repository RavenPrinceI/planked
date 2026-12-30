package com.planked;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntConsumer;
import lombok.extern.slf4j.Slf4j;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/** Uploads a clip as a file attachment, retrying when Discord is busy or unreachable. */
@Slf4j
class WebhookSender implements AutoCloseable
{
	static final int OK = 0;
	/** Reported when there was no usable HTTP response. */
	static final int NETWORK_ERROR = -1;
	private static final int MAX_ATTEMPTS = 4;
	private static final long MAX_RETRY_MILLIS = 60_000;
	static final String USER_AGENT = "Planked (https://github.com/RavenPrinceI/planked)";

	private final Call.Factory httpClient;
	private final Gson gson;
	private final ScheduledExecutorService scheduler;
	private final long retryMillis;
	private final Set<Call> calls = ConcurrentHashMap.newKeySet();
	private final Set<ScheduledFuture<?>> retries = ConcurrentHashMap.newKeySet();
	private volatile boolean closed;

	WebhookSender(OkHttpClient httpClient, Gson gson, ScheduledExecutorService scheduler, long retryMillis)
	{
		// The default write timeout is too short for a slow connection sending a video
		this((Call.Factory) httpClient.newBuilder()
			.writeTimeout(2, TimeUnit.MINUTES)
			.readTimeout(1, TimeUnit.MINUTES)
			.build(), gson, scheduler, retryMillis);
	}

	WebhookSender(Call.Factory httpClient, Gson gson, ScheduledExecutorService scheduler, long retryMillis)
	{
		this.httpClient = httpClient;
		this.gson = gson;
		this.scheduler = scheduler;
		this.retryMillis = retryMillis;
	}

	@Override
	public void close()
	{
		closed = true;
		for (ScheduledFuture<?> retry : retries)
		{
			retry.cancel(false);
		}
		retries.clear();
		for (Call call : calls)
		{
			call.cancel();
		}
		calls.clear();
	}

	static List<HttpUrl> parseUrls(String setting)
	{
		List<HttpUrl> urls = new ArrayList<>();
		for (String line : setting.split("\\s+"))
		{
			HttpUrl url = HttpUrl.parse(line);
			if (isDiscordWebhook(url))
			{
				urls.add(url);
			}
		}
		return urls;
	}

	private static boolean isDiscordWebhook(HttpUrl url)
	{
		if (url == null || !url.isHttps())
		{
			return false;
		}
		String host = url.host();
		boolean discordHost = "discord.com".equals(host)
			|| "discordapp.com".equals(host)
			|| "canary.discord.com".equals(host)
			|| "ptb.discord.com".equals(host);
		return discordHost && url.encodedPath().startsWith("/api/webhooks/");
	}

	/** @param done given {@link #OK}, the HTTP status that made it give up, or {@link #NETWORK_ERROR} */
	void send(HttpUrl url, String message, String fileName, byte[] video, IntConsumer done)
	{
		if (closed)
		{
			return;
		}
		JsonObject mentions = new JsonObject();
		mentions.add("parse", new JsonArray());
		JsonObject payload = new JsonObject();
		payload.addProperty("content", message);
		payload.add("allowed_mentions", mentions);

		RequestBody body = new MultipartBody.Builder()
			.setType(MultipartBody.FORM)
			.addFormDataPart("payload_json", gson.toJson(payload))
			.addFormDataPart("files[0]", fileName, RequestBody.create(MediaType.parse("video/mp4"), video))
			.build();
		attempt(new Request.Builder()
			.url(url)
			.header("User-Agent", USER_AGENT)
			.post(body)
			.build(), 1, done);
	}

	private void attempt(Request request, int attempt, IntConsumer done)
	{
		if (closed)
		{
			return;
		}
		Call call = httpClient.newCall(request);
		calls.add(call);
		if (closed)
		{
			calls.remove(call);
			return;
		}
		call.enqueue(new Callback()
		{
			@Override
			public void onFailure(Call call, IOException e)
			{
				calls.remove(call);
				if (closed)
				{
					return;
				}
				// The webhook URL is a secret, so it is never logged
				log.debug("Upload attempt {} failed: {}", attempt, e.getClass().getSimpleName());
				retry(NETWORK_ERROR, retryMillis << (attempt - 1));
			}

			@Override
			public void onResponse(Call call, Response response)
			{
				calls.remove(call);
				try (Response r = response)
				{
					if (closed)
					{
						return;
					}
					if (r.isSuccessful())
					{
						done.accept(OK);
					}
					else if (r.code() == 429 || r.code() >= 500)
					{
						retry(r.code(), Math.max(retryAfterMillis(r), retryMillis << (attempt - 1)));
					}
					else
					{
						done.accept(r.code());
					}
				}
			}

			private void retry(int status, long delay)
			{
				if (closed)
				{
					return;
				}
				if (attempt >= MAX_ATTEMPTS)
				{
					done.accept(status);
					return;
				}
				AtomicReference<ScheduledFuture<?>> ref = new AtomicReference<>();
				try
				{
					ScheduledFuture<?> future = scheduler.schedule(() ->
					{
						ScheduledFuture<?> scheduled = ref.get();
						if (scheduled != null)
						{
							retries.remove(scheduled);
						}
						attempt(request, attempt + 1, done);
					}, Math.min(delay, MAX_RETRY_MILLIS), TimeUnit.MILLISECONDS);
					ref.set(future);
					retries.add(future);
					if (closed)
					{
						future.cancel(false);
						retries.remove(future);
					}
				}
				catch (RejectedExecutionException e)
				{
					log.debug("Retry skipped after shutdown");
				}
			}
		});
	}

	private static long retryAfterMillis(Response response)
	{
		try
		{
			return (long) (Double.parseDouble(response.header("Retry-After", "0")) * 1000);
		}
		catch (NumberFormatException e)
		{
			return 0;
		}
	}
}
