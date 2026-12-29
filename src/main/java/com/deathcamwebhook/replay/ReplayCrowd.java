package com.deathcamwebhook.replay;

import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import com.deathcamwebhook.replay.ReplayCapture.ActorData;

/** The other players and NPCs nearby, and what they shot. Actors are only known by a number. */
final class ReplayCrowd {
  static final int STANDARD_PER_TYPE = 10;
  static final int NPC_LIMIT = 50;
  static final int PLAYER_LIMIT = 50;
  static final int ACTOR_LIMIT = NPC_LIMIT + PLAYER_LIMIT;
  static final int SAMPLE_MS = 100;
  static final int MAX_SNAPSHOTS = ReplayClip.LENGTH / SAMPLE_MS + 2;
  static final int MAX_SHOTS = 700;

  final List<Frame> frames = new ArrayList<>();
  final List<Shot> shots = new ArrayList<>();

  @AllArgsConstructor
  static final class Observation {
    final int key, npc;
    final CacheRequest.Look look;
    final ActorData actor;
  }

  @AllArgsConstructor
  static final class Member {
    final int key, model;
    final ActorData actor;
  }

  @AllArgsConstructor
  static final class Frame {
    final int time;
    final Member[] members;
  }

  @AllArgsConstructor
  static final class Shot {
    static final int TILE = -1, LOCAL = -2;
    final int time, effect, delay, duration, fromX, fromY, toX, toY;
    final boolean npcShot;
    final int target;

    Shot at(int time) { return new Shot(time, effect, delay, duration, fromX, fromY, toX, toY, npcShot, target); }
  }

  int frameAt(int time) {
    return ReplayClip.lastAt(frames, time, f -> f.time);
  }

  int playerIndex(int frame, int key) {
    if (frame < 0) return -1;
    Member[] members = frames.get(frame).members;
    for (int i = 0; i < members.length; i++)
      if (members[i].key == key && members[i].model < 0) return i;
    return -1;
  }
}
