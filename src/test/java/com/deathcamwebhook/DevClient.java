package com.deathcamwebhook;

import net.runelite.client.RuneLite;
import net.runelite.client.externalplugins.ExternalPluginManager;

/** Starts RuneLite with the plugin loaded: ./gradlew run */
public class DevClient
{
	public static void main(String[] args) throws Exception
	{
		ExternalPluginManager.loadBuiltin(DeathCamPlugin.class);
		RuneLite.main(args);
	}
}
