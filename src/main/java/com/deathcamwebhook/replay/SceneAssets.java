package com.deathcamwebhook.replay;

import java.nio.ByteBuffer;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BooleanSupplier;
import net.runelite.api.Model;

/**
 * Receives models from the game thread and unpacks them on the render thread. Methods return false when the
 * caller should try again on a later tick.
 */
final class SceneAssets {
  private static final long MIB = 1024L * 1024;
  private static final long ASSET_BUDGET = 32 * MIB;
  private static final long QUEUED_ASSET_BUDGET = 2 * MIB;
  private static final long TERRAIN_BUDGET = 24 * MIB;
  private enum AssetAdmission { LOAD, RETRY, SKIP }

  private final ReplayScene target;
  private final Executor worker;
  private final BooleanSupplier running;
  private final Runnable whenReady;
  private final ReplayMesh.FaceCache faces = new ReplayMesh.FaceCache();
  // Animation frames normally share the same packed length. Recycle only fully consumed
  // buffers from this scene and keep at most 512 KiB outside the in-flight queue.
  private final ByteBuffer[] spareModels = new ByteBuffer[4];
  private int nextSpare;
  private long assetBytes, queuedBytes;
  private long assetLimit = ASSET_BUDGET;
  private int queuedAssets;
  private volatile boolean exhausted;

  SceneAssets(ReplayScene target, Executor worker, BooleanSupplier running, Runnable whenReady) {
    this.target = target;
    this.worker = worker;
    this.running = running;
    this.whenReady = whenReady;
  }

  boolean active() { return running.getAsBoolean(); }

  boolean canLoad() { return active() && !exhausted; }

  // Terrain warms first. Leave room for actor poses and projectiles on dense maps.
  void loadingTerrain(boolean loading) {
    assetLimit = loading ? TERRAIN_BUDGET : ASSET_BUDGET;
  }

  /** Out of memory: draw with whatever has arrived. */
  void exhausted() { exhausted = true; }

  private boolean accept(Runnable task) {
    if (!active()) return true;
    try {
      worker.execute(() -> {
        if (active()) task.run();
      });
    } catch (RejectedExecutionException stopped) {
      return true;
    }
    return true;
  }

  private synchronized AssetAdmission reserve(long bytes) {
    if (!canLoad()) return AssetAdmission.SKIP;
    if (bytes > assetLimit - assetBytes) {
      // Pending models may still release part of their reservation when duplicate faces are shared.
      return queuedAssets == 0 ? AssetAdmission.SKIP : AssetAdmission.RETRY;
    }
    // A single large model may pass when idle. Otherwise let the worker drain first.
    if (queuedAssets > 0 && bytes > QUEUED_ASSET_BUDGET - queuedBytes) return AssetAdmission.RETRY;
    queuedBytes += bytes;
    assetBytes += bytes;
    queuedAssets++;
    return AssetAdmission.LOAD;
  }

  private boolean submitReserved(long bytes, Runnable task) {
    return accept(() -> {
      try {
        task.run();
      } finally {
        settle(bytes);
      }
    });
  }

  private synchronized void settle(long bytes) {
    queuedBytes -= bytes;
    queuedAssets--;
  }

  private synchronized void refund(long bytes) { assetBytes -= bytes; }

  private boolean asset(long bytes, Runnable task) {
    AssetAdmission admission = reserve(bytes);
    return admission == AssetAdmission.LOAD ? submitReserved(bytes, task) : admission == AssetAdmission.SKIP;
  }

  boolean ready(double brightness, ReplayLootView.Item[] loot) {
    return accept(() -> {
      for (int i = 0; i < loot.length; i++)
        if (loot[i] == null) loot[i] = new ReplayLootView.Item(target.clip.loot.drops.get(i).id);
      target.loot = loot;
      target.brightness = brightness;
      whenReady.run();
    });
  }

  boolean land(ReplayLand.Terrain map) {
    long bytes = 576L * map.heights.length + 96L * map.props.size();
    return asset(bytes, () -> target.ground[map.index] = new ReplayGround(map, target.clip.location(map.index)));
  }

  boolean style(ReplaySprites.Style style) {
    return accept(() -> target.hitsplats.put(style.id, style));
  }

  boolean sprite(int id, int width, int height, int x, int y, int advance, int[] pixels) {
    if (!active()) return true;
    return asset(96L + pixels.length * 4L, () -> target.sprites.put(id,
        new ReplayDecoration.Sprite(width, height, x, y, advance, pixels)));
  }

  boolean texture(int id, int side, int[] pixels) {
    return texture(id, side, pixels, 0, 0);
  }

  boolean texture(int id, int side, int[] pixels, int direction, int speed) {
    return asset(ReplayMesh.Texture.estimatedBytes(side),
        () -> target.textures.put(id, new ReplayMesh.Texture(side, pixels, direction, speed)));
  }

  private synchronized ByteBuffer modelBuffer(int size) {
    for (int i = 0; i < spareModels.length; i++) {
      ByteBuffer buffer = spareModels[i];
      if (buffer != null && buffer.capacity() == size) {
        spareModels[i] = null;
        return buffer.clear();
      }
    }
    return ByteBuffer.allocate(size);
  }

  private synchronized void recycleModel(ByteBuffer buffer) {
    if (buffer.capacity() > 128 * 1024) return;
    spareModels[nextSpare] = buffer;
    nextSpare = (nextSpare + 1) % spareModels.length;
  }

  boolean model(int id, Model model) {
    return model(id, model, 128, 128, 0);
  }

  boolean model(int id, Model model, int scaleXZ, int scaleY, int rotationDegrees) {
    if (!active() || model == null) return true;
    int n = model.getVerticesCount(), f = model.getFaceCount();
    if (n < 0 || f < 0 || n > 65536 || f > 100000) return true;
    short[] tex = model.getFaceTextures();
    int textured = 0;
    if (tex != null) {
      for (int i = 0; i < f; i++) if (tex[i] != -1) textured++;
    }
    long estimated = ReplayMesh.estimatedBytes(n, f, textured);
    AssetAdmission admission = reserve(estimated);
    if (admission != AssetAdmission.LOAD) return admission == AssetAdmission.SKIP;
    // Exact packed size avoids resizing the buffer and copying it again on the game thread.
    ByteBuffer payload = modelBuffer(8 + n * 12 + f * 28 + textured * 12);
    payload.putInt(n);
    payload.putInt(f);
    float[] x = model.getVerticesX(), y = model.getVerticesY(), z = model.getVerticesZ();
    float factorXZ = scaleXZ / 128f, factorY = scaleY / 128f;
    double radians = Math.toRadians(rotationDegrees);
    float sin = (float) Math.sin(radians), cos = (float) Math.cos(radians);
    for (int i = 0; i < n; i++) {
      payload.putFloat((x[i] * cos + z[i] * sin) * factorXZ);
      payload.putFloat(y[i] * factorY);
      payload.putFloat((z[i] * cos - x[i] * sin) * factorXZ);
    }
    int[] a = model.getFaceIndices1(), b = model.getFaceIndices2(), c = model.getFaceIndices3();
    int[] p = model.getFaceColors1(), q = model.getFaceColors2(), r = model.getFaceColors3();
    byte[] alpha = model.getFaceTransparencies(), mapping = model.getTextureFaces();
    byte[] priorities = model.getFaceRenderPriorities();
    int[] ta = model.getTexIndices1(), tb = model.getTexIndices2(), tc = model.getTexIndices3();
    for (int i = 0; i < f; i++) {
      payload.putInt(a[i]);
      payload.putInt(b[i]);
      payload.putInt(c[i]);
      payload.putInt(p[i]);
      payload.putInt(q[i]);
      payload.putInt(r[i]);
      int material = tex == null || tex[i] == -1 ? 0 : (tex[i] & 65535) + 1;
      int priority = priorities == null || i >= priorities.length ? 0 : Math.min(11, priorities[i] & 255);
      payload.putInt((alpha == null ? 0 : alpha[i] & 255) | (material << 8) | (priority << 25));
      if (material == 0) continue;
      int t = mapping == null || mapping[i] == -1 ? -1 : mapping[i] & 255;
      boolean mapped = t >= 0 && ta != null && tb != null && tc != null
          && t < ta.length && t < tb.length && t < tc.length;
      payload.putInt(mapped ? ta[t] : a[i]);
      payload.putInt(mapped ? tb[t] : b[i]);
      payload.putInt(mapped ? tc[t] : c[i]);
    }
    payload.flip();
    return submitReserved(estimated, () -> {
      ReplayMesh mesh = new ReplayMesh(payload, faces);
      recycleModel(payload);
      target.meshes.put(id, mesh);
      refund(mesh.sharedFaceBytes());
    });
  }
}
