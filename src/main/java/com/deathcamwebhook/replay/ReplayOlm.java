package com.deathcamwebhook.replay;

import net.runelite.api.gameval.NpcID;
import net.runelite.api.gameval.ObjectID;

/** Olm's attack targets are NPCs. The visible models and animation frames live on scene objects. */
enum ReplayOlm {
  HEAD(NpcID.OLM_HEAD),
  LEFT(NpcID.OLM_HAND_LEFT),
  RIGHT(NpcID.OLM_HAND_RIGHT);

  final int npc;

  ReplayOlm(int npc) {
    this.npc = npc;
  }

  static ReplayOlm object(int id) {
    switch (id) {
      case ObjectID.OLM_HEAD_SPAWNING:
      case ObjectID.OLM_HEAD: return HEAD;
      case ObjectID.OLM_HAND_LEFT_SPAWNING:
      case ObjectID.OLM_HAND_LEFT: return LEFT;
      case ObjectID.OLM_HAND_RIGHT_SPAWNING:
      case ObjectID.OLM_HAND_RIGHT: return RIGHT;
      default: return null; // Includes the empty caves on the opposite wall.
    }
  }

  static ReplayOlm target(int id) {
    switch (id) {
      case NpcID.OLM_HEAD_SPAWNING:
      case NpcID.OLM_HEAD: return HEAD;
      case NpcID.OLM_HAND_LEFT_SPAWNING:
      case NpcID.OLM_HAND_LEFT_DYING:
      case NpcID.OLM_HAND_LEFT: return LEFT;
      case NpcID.OLM_HAND_RIGHT_SPAWNING:
      case NpcID.OLM_HAND_RIGHT_DYING:
      case NpcID.OLM_HAND_RIGHT: return RIGHT;
      default: return null;
    }
  }

  static ReplayOlm cave(int id) {
    switch (id) {
      case ObjectID.OLM_HEAD_CAVE: return HEAD;
      case ObjectID.OLM_HAND_LEFT_CAVE: return LEFT;
      case ObjectID.OLM_HAND_RIGHT_CAVE: return RIGHT;
      default: return null;
    }
  }
}
