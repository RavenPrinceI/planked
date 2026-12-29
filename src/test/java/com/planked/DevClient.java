package com.planked;

import net.runelite.client.RuneLite;
import net.runelite.client.externalplugins.ExternalPluginManager;

/** Starts RuneLite with the plugin loaded: ./gradlew run */
public class DevClient
{
	public static void main(String[] args) throws Exception
	{
		ExternalPluginManager.loadBuiltin(PlankedPlugin.class);
		RuneLite.main(args);
	}
}
