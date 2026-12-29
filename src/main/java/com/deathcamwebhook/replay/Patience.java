package com.deathcamwebhook.replay;

import java.util.function.LongSupplier;

/** Decides when to stop waiting for things the game hasn't loaded. Slow progress is fine, no progress isn't. */
final class Patience {
  static final long LIMIT_NANOS = 3_000_000_000L;
  private final LongSupplier clock;
  private int fewest = Integer.MAX_VALUE;
  private long since;

  Patience(LongSupplier clock) { this.clock = clock; }

  /** Call after each attempt, with how many things are still missing. */
  boolean ranOut(int missing) {
    long now = clock.getAsLong();
    if (missing < fewest) {
      fewest = missing;
      since = now;
      return false;
    }
    return now - since >= LIMIT_NANOS;
  }
}
