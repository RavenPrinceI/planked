package com.deathcamwebhook.replay;

/** A ground item and the mesh that shows it. */
final class ReplayLootView {
  static final class Item {
    final int mesh;

    Item(int variant) { mesh = ReplayMeshId.LOOT.key(variant); }
  }

  private ReplayLootView() {}
}
