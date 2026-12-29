package com.deathcamwebhook.replay;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;
import lombok.AllArgsConstructor;
import com.deathcamwebhook.replay.ReplayCapture.OverheadData;
import com.deathcamwebhook.replay.ReplayCapture.State;

/** Everything needed to redraw one death. Times are milliseconds from the start of the clip. */
public final class ReplayClip {
  static final int BEFORE = 10_000;
  static final int AFTER = 4_000;
  static final int LENGTH = BEFORE + AFTER;
  static final int MAX_FRAMES = 1024;
  static final int MAX_LOOKS = 256;

  int revision, duration = LENGTH, availableFrom;
  boolean followCamera;
  Location origin;
  final ReplayLoot loot = new ReplayLoot();
  final List<CacheRequest.Look> looks = new ArrayList<>();
  final List<Frame> frames = new ArrayList<>();
  final List<Overheads> overheads = new ArrayList<>();
  final ReplayCrowd crowd = new ReplayCrowd();
  final ReplayArena arena = new ReplayArena();

  static int[] standardCamera() { return new int[] {0, 320, 1600}; }

  @AllArgsConstructor
  static final class Location {
    final int time, plane, x, y;
    final int[] chunks;
  }

  @AllArgsConstructor
  static final class Frame {
    final int time, look;
    final State state;
  }

  @AllArgsConstructor
  static final class Overheads {
    final int time;
    final OverheadData icons;
  }

  int eventTime() { return BEFORE; }

  int frameAt(int time) {
    return Math.max(0, lastAt(frames, time, f -> f.time));
  }

  /** Last sample at or before time, or -1 if the track has not begun. */
  static <T> int lastAt(List<T> samples, int time, ToIntFunction<T> timestamp) {
    int lo = 0, hi = samples.size();
    while (lo < hi) {
      int mid = (lo + hi) / 2;
      if (timestamp.applyAsInt(samples.get(mid)) <= time) lo = mid + 1;
      else hi = mid;
    }
    return lo - 1;
  }

  // A clip ends when the player respawns or teleports, so it only ever has one scene.
  int sceneAt(int time) { return 0; }

  Location location(int scene) { return origin; }

  OverheadData overheadAt(int time) {
    for (int i = overheads.size() - 1; i >= 0; i--) {
      Overheads entry = overheads.get(i);
      if (entry.time <= time) return entry.icons;
    }
    return null;
  }

  static int hitsplatId(int[] hit) {
    int type = hit[0];
    if (type == 0 || type == 1) return hit[1] == 0 ? 12 : 16;
    return type < 0 ? -type - 1 : type - 2;
  }

  static boolean npcHit(int[] hit) {
    return hit[0] == 1 || hit[0] < 0;
  }

  static State snapshot(State original, int hp, boolean quiet) {
    State state = new State();
    state.actor = original.actor;
    state.npc = original.npc;
    state.camera = original.camera;
    state.hp = hp;
    state.max_hp = original.max_hp;
    state.prayer = original.prayer;
    state.visible = original.visible;
    if (!quiet) {
      state.hit = original.hit;
      state.hitPlayer = original.hitPlayer;
      state.shot = original.shot;
    }
    return state;
  }
}
