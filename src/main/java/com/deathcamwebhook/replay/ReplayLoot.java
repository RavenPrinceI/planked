package com.deathcamwebhook.replay;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;

/** One interval per visible tile/item/quantity, in the coordinates of the current replay scene. */
final class ReplayLoot {
  static final int RADIUS = 20, SIDE = RADIUS * 2 + 1, MAX = 4096;
  final List<Drop> drops = new ArrayList<>();

  @AllArgsConstructor
  static final class Stack {
    final int x, y, id;
    final long amount;
  }

  @AllArgsConstructor
  static final class Drop {
    final int tile, id;
    final long amount;
    final int start;
    int end;

    boolean visible(int time) { return start <= time && time < end; }
    int key() { return tile << 16 | id; }
    int distance() {
      int x = tile / SIDE - RADIUS, y = tile % SIDE - RADIUS;
      return x * x + y * y;
    }
  }

  /** Construct on the worker once the death tile and all respawns are known. */
  static final class Recorder {
    private List<Stack> last = List.of();
    private ReplayClip.Location previous;
    private Map<Integer, Drop> active = Map.of();

    void observe(ReplayClip clip, int time, List<Stack> stacks) {
      ReplayClip.Location base = clip.location(clip.sceneAt(time));
      if (last == stacks && previous == base) return;
      Map<Integer, Drop> next = new HashMap<>();
      for (Stack s : stacks) {
        int x = s.x - base.x + RADIUS, y = s.y - base.y + RADIUS;
        if (x < 0 || y < 0 || x >= SIDE || y >= SIDE) continue;
        int tile = x * SIDE + y, key = tile << 16 | s.id;
        Drop d = previous == base ? active.get(key) : null;
        if (d == null || d.amount != s.amount) {
          if (clip.loot.drops.size() >= MAX) continue;
          d = new Drop(tile, s.id, s.amount, time, clip.duration + 1);
          clip.loot.drops.add(d);
        }
        next.put(key, d);
      }
      for (Drop d : active.values()) {
        if (next.get(d.key()) != d) d.end = time;
      }
      active = next;
      previous = base;
      last = stacks;
    }
  }

  void finish() {
    drops.removeIf(d -> d.start == d.end);
    drops.sort(Comparator.comparingInt(Drop::distance).thenComparingInt(d -> d.tile));
  }
}
