package com.deathcamwebhook.replay;

import lombok.AllArgsConstructor;

final class ReplayPrecision {
  static final int MAX_SPOTS = 3;

  @AllArgsConstructor
  static final class Spot {
    final int id, frame, height;
  }

  private ReplayPrecision() {}
}
