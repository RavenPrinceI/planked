package com.deathcamwebhook.replay;

import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import net.runelite.api.Client;
import net.runelite.api.Model;
import net.runelite.api.TextureProvider;

/** Only the receiving client's game thread can request RuneLite cache assets and native poses. */
final class AssetJob implements BooleanSupplier {
  private static final long SLICE_NANOS = 2_000_000L;
  private final Client client;
  private final CacheRequest request;
  private final SceneAssets assets;
  private final SceneModels models;
  private final ReplayLand[] maps;
  private final ReplaySprites sprites;
  private final LongSupplier clock;
  private final long deadline;
  private final Patience patience;
  private boolean ready;
  private int warmMap, warmLook, warmPose;
  private int missing;
  private boolean mapWaiting, playerMissing, playerReady;
  private final Set<Integer> crowdNpcs = new HashSet<>();
  private int index, mapIndex, pileIndex;
  private long pileDeadline;
  private final ReplayLootView.Item[] loot;
  private int hitsplatIndex, overheadIndex, effectIndex, propIndex;
  private final ModelQueue modelQueue = new ModelQueue(this::sendPose, this::sendEffect, this::sendProp);
  private long next;
  private long spriteDeadline;
  private long effectDeadline, propDeadline;

  AssetJob(Client client, SceneAssets assets, CacheRequest r) {
    this(client, assets, r, System::nanoTime);
  }

  AssetJob(Client client, SceneAssets assets, CacheRequest r, LongSupplier clock) {
    this.clock = clock;
    deadline = clock.getAsLong() + 18_000_000_000L;
    patience = new Patience(clock);
    this.client = client;
    this.assets = assets;
    assets.loadingTerrain(true);
    request = r;
    loot = new ReplayLootView.Item[r.loot.size()];
    models = new SceneModels(client);
    maps = new ReplayLand[r.maps.length];
    for (int i = 0; i < maps.length; i++) maps[i] = new ReplayLand(models, r.maps[i], assets, i, clock);
    sprites = new ReplaySprites(client, assets);
  }

  public boolean getAsBoolean() {
    if (!assets.active()) return true;
    if (!assets.canLoad() || client.getRevision() != request.revision || clock.getAsLong() > deadline) {
      return finish();
    }
    if (clock.getAsLong() < next) return false;
    try {
      long slice = clock.getAsLong() + SLICE_NANOS;
      if (!ready) {
        // Resume at the next item on the next client tick. Only a cache miss needs a new pass.
        while (warmMap < maps.length) {
          if (!assets.canLoad()) return finish();
          ReplayLand.Progress progress = maps[warmMap].prepare(slice);
          if (progress == ReplayLand.Progress.YIELD) return false;
          if (progress == ReplayLand.Progress.WAIT) mapWaiting = true;
          warmMap++;
          if (clock.getAsLong() >= slice) return false;
        }
        while (warmLook < request.looks.length) {
          if (!assets.canLoad()) return finish();
          if (models.player(request.looks[warmLook++]) == null) missing++;
          if (clock.getAsLong() >= slice) return false;
        }
        while (warmPose < request.poses.length) {
          if (!assets.canLoad()) return finish();
          CacheRequest.Pose p = request.poses[warmPose++];
          if (p.id >= ReplayScene.CROWD_MESH_START) {
            if (p.npc >= 0 && crowdNpcs.add(p.npc) && models.npc(p.npc) == null) missing++;
          } else {
            Model base = p.look >= 0 ? models.player(request.looks[p.look], p) : models.npc(p.npc);
            if (p.look >= 0) {
              if (base == null) playerMissing = true;
              else playerReady = true;
            }
            if (base == null) missing++;
            else if (p.elapsed == p.confirmed && p.seq >= 0) models.warmPose(base, p);
          }
          if (clock.getAsLong() >= slice) return false;
        }
        // Anything else can be left out, but there is no clip without the player
        boolean again = missing > 0 && !patience.ranOut(missing);
        if (again || mapWaiting || playerMissing && !playerReady) {
          warmMap = warmLook = warmPose = missing = 0;
          mapWaiting = playerMissing = false;
          crowdNpcs.clear();
          next = clock.getAsLong() + 150_000_000L;
          return false;
        }
        while (mapIndex < maps.length) {
          if (!assets.land(maps[mapIndex].terrain())) return false;
          mapIndex++;
          if (clock.getAsLong() >= slice) return false;
        }
        ready = true;
        assets.loadingTerrain(false);
        spriteDeadline = clock.getAsLong() + 3_000_000_000L;
        next = clock.getAsLong() + 300_000_000L;
        return false;
      }
      while (hitsplatIndex < request.hitsplats.length) {
        if (!sprites.hitsplat(request.hitsplats[hitsplatIndex], clock.getAsLong() < spriteDeadline))
          return false;
        hitsplatIndex++;
        if (clock.getAsLong() >= slice) return false;
      }
      while (overheadIndex < request.overhead_sprites.length) {
        int[] icon = request.overhead_sprites[overheadIndex];
        if (!sprites.overhead(icon[0], icon[1], clock.getAsLong() < spriteDeadline)) return false;
        overheadIndex++;
        if (clock.getAsLong() >= slice) return false;
      }
      while (index < request.poses.length || effectIndex < request.effects.length || propIndex < request.props.length) {
        if (!assets.canLoad()) return finish();
        if (!modelQueue.advance() || clock.getAsLong() >= slice) return false;
      }
      // Resolve ground models last. An unavailable item must not hold up the actual fight.
      if (pileDeadline == 0) pileDeadline = clock.getAsLong() + 400_000_000L;
      while (pileIndex < loot.length) {
        if (!assets.canLoad()) return finish();
        ReplayLoot.Drop drop = request.loot.get(pileIndex);
        try {
          loot[pileIndex] = models.pile(assets, drop, clock.getAsLong() < pileDeadline);
        } catch (RuntimeException missingItem) {
          loot[pileIndex] = new ReplayLootView.Item(drop.id);
        }
        if (loot[pileIndex] == null) return false;
        pileIndex++;
        if (clock.getAsLong() >= slice) return false;
      }
    } catch (OutOfMemoryError exhausted) {
      assets.exhausted();
      return true;
    } catch (RuntimeException e) {
      org.slf4j.LoggerFactory.getLogger(AssetJob.class)
          .warn("Could not read local cache assets", e);
    }
    return finish();
  }

  private boolean finish() {
    TextureProvider textures = client.getTextureProvider();
    return assets.ready(textures == null ? ReplayRaster.DEFAULT_BRIGHTNESS : textures.getBrightness(), loot);
  }

  private boolean sendPose() {
    if (index >= request.poses.length) return false;
    CacheRequest.Pose pose = request.poses[index];
    Model base = pose.look >= 0 ? models.player(request.looks[pose.look], pose) : models.npc(pose.npc);
    if (base != null && !models.sendMesh(assets, pose.id, models.pose(base, pose))) return false;
    index++;
    return true;
  }

  private boolean sendEffect() {
    if (effectIndex >= request.effects.length) return false;
    if (effectDeadline == 0) effectDeadline = clock.getAsLong() + 2_000_000_000L;
    if (!models.sendEffect(assets, request.effects[effectIndex], clock.getAsLong() < effectDeadline)) return false;
    effectIndex++;
    return true;
  }

  private boolean sendProp() {
    if (propIndex >= request.props.length) return false;
    if (propDeadline == 0) propDeadline = clock.getAsLong() + 2_000_000_000L;
    if (!models.sendProp(assets, request.props[propIndex], clock.getAsLong() < propDeadline)) return false;
    propIndex++;
    return true;
  }

  /** Rotate across client ticks, so a long animation cannot consume the entire scene budget first. */
  static final class ModelQueue {
    private final BooleanSupplier[] groups;
    private int next;

    ModelQueue(BooleanSupplier... groups) { this.groups = groups; }

    boolean advance() {
      for (int tried = 0; tried < groups.length; tried++) {
        BooleanSupplier group = groups[next];
        next = (next + 1) % groups.length;
        if (group.getAsBoolean()) return true;
      }
      return false;
    }
  }
}
