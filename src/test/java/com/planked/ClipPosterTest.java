package com.planked;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import java.util.Collections;
import net.runelite.api.Client;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.plugins.PluginDescriptor;
import okhttp3.HttpUrl;
import org.junit.Test;

public class ClipPosterTest
{
	@Test
	public void pluginDescriptorSetsInternalNameForPluginDirectory()
	{
		PluginDescriptor descriptor = PlankedPlugin.class.getAnnotation(PluginDescriptor.class);
		assertNotNull(descriptor);
		assertEquals("planked", descriptor.internalName());
	}

	@Test
	public void uploadsEvenIfLocalSaveFails()
	{
		WebhookSender sender = mock(WebhookSender.class);
		ClipPoster poster = new ClipPoster("Planked", mock(Client.class), mock(ClientThread.class), sender,
			() ->
			{
				throw new IllegalArgumentException("simulated failure");
			},
			() -> true);
		HttpUrl url = HttpUrl.get("https://discord.com/api/webhooks/1/a");
		DeathInfo info = new DeathInfo(Collections.singletonList(url), "Zezima was killed by Obor",
			"", "", "planked.mp4");
		VideoSource source = new VideoSource()
		{
			@Override
			public int count()
			{
				return 1;
			}

			@Override
			public int width()
			{
				return 64;
			}

			@Override
			public int height()
			{
				return 64;
			}

			@Override
			public void read(int index, int[] argb)
			{
			}
		};

		poster.post(info, source, 10, 19, true);

		verify(sender).send(eq(url), eq("Zezima was killed by Obor"), eq("planked.mp4"), any(byte[].class), any());
	}
}
