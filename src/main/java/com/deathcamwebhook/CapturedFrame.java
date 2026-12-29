package com.deathcamwebhook;

import lombok.Value;

@Value
class CapturedFrame
{
	long timeMillis;
	byte[] jpeg;
}
