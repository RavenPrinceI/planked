package com.deathcamwebhook;

import java.io.IOException;

/** Frames of a video at a steady rate. May be read more than once, always from the start. */
public interface VideoSource
{
	/** Must be even. */
	int width();

	/** Must be even. */
	int height();

	int count();

	/** Fills argb, which holds width x height pixels. */
	void read(int index, int[] argb) throws IOException;
}
