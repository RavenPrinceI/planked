package com.deathcamwebhook.replay;

import java.util.*;
import java.util.function.LongSupplier;
import net.runelite.api.Model;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.deathcamwebhook.replay.cache.definitions.*;
import com.deathcamwebhook.replay.cache.definitions.loaders.*;
import com.deathcamwebhook.replay.cache.region.*;

/** Rebuild the recorded map window from JS5 map groups on the receiving client. */
final class ReplayLand {
  private static final Logger LOG = LoggerFactory.getLogger(ReplayLand.class);
  private static final int SIZE = ReplayGround.SIDE;
  final SceneModels bank;
  final CacheRequest.TerrainMap request;
  final SceneAssets assets;
  final int startX, startY;
  private final int index;
  final int[][] heights = new int[SIZE + 1][SIZE + 1],
      floor = new int[SIZE][SIZE],
      top = new int[SIZE][SIZE],
      shape = new int[SIZE][SIZE],
      texture = new int[SIZE][SIZE];
  private final boolean[] bridges = new boolean[SIZE * SIZE];
  private final int[][] bridgeHeights = new int[SIZE + 1][SIZE + 1];
  private final boolean[] paintsBelow = new boolean[SIZE * SIZE];
  final List<Scenery> scenery = new ArrayList<>();
  private final Map<Integer, Region> regions = new HashMap<>();
  private final Map<Integer, List<Location>> locations = new HashMap<>();
  private final Map<Integer, Integer> colours = new HashMap<>();
  private final Map<Integer, OverlayDefinition> overlays = new HashMap<>();
  private final Map<Model, Integer> meshes = new IdentityHashMap<>();
  private int[] regionIds;
  private int nextRegion, nextRow, nextObject;
  private int missing;
  private final LongSupplier clock;
  private final Patience squares, ground, objects;

  ReplayLand(SceneModels bank, CacheRequest.TerrainMap request, SceneAssets assets, int index, LongSupplier clock) {
    this.clock = clock;
    squares = new Patience(clock);
    ground = new Patience(clock);
    objects = new Patience(clock);
    this.bank = bank;
    this.request = request;
    this.assets = assets;
    this.index = index;
    startX = request.x - ReplayGround.RADIUS;
    startY = request.y - ReplayGround.RADIUS;
    for (int[] row : floor) Arrays.fill(row, -1);
    for (int[] row : top) Arrays.fill(row, -1);
    for (int[] row : texture) Arrays.fill(row, -1);
  }

  static final class Scenery {
    int id, type, rotation, x, y, templateRotation, contour = -1;
    double centerX, centerY, shadow;
    Integer mesh;
    boolean absent, below, bridge;
  }

  /** Reads a map square, or returns null while it is still loading. Partial means it may come without objects. */
  private Region region(int id, boolean partial) {
    if (regions.containsKey(id)) return regions.get(id);
    net.runelite.api.IndexDataBase maps = bank.client.getIndex(5);
    if (maps == null) return null;
    int[] files = maps.getFileIds(id);
    if (files == null || Arrays.binarySearch(files, 0) < 0) {
      // This square is empty. Distinguish it from a cache group that is still loading.
      regions.put(id, null);
      return null;
    }
    byte[] terrain = maps.loadData(id, 0);
    if (terrain == null) return null;
    byte[] locs = null;
    if (Arrays.binarySearch(files, 1) >= 0) {
      locs = maps.loadData(id, 1);
      if (locs == null && !partial) return null;
    }
    Region region = decode(id, terrain, locs);
    if (region == null && locs != null) region = decode(id, terrain, null);
    if (region == null) {
      regions.put(id, null);
      return null;
    }
    for (Location l : region.getLocations()) {
      Position pos = l.getPosition();
      locations
          .computeIfAbsent(key(pos.getX(), pos.getY(), pos.getZ()), k -> new ArrayList<>())
          .add(l);
    }
    regions.put(id, region);
    return region;
  }

  /** Null if the game's data can't be read, so that one bad map square doesn't lose the clip. */
  private static Region decode(int id, byte[] terrain, byte[] locs) {
    try {
      Region region = new Region(id);
      region.loadTerrain(new MapLoader().load(id >> 8, id & 255, terrain));
      if (locs != null) region.loadLocations(new LocationsLoader().load(id >> 8, id & 255, locs));
      return region;
    } catch (RuntimeException unreadable) {
      LOG.debug("Can't read map square {}", id, unreadable);
      return null;
    }
  }

  private static int key(int x, int y, int plane) {
    return plane << 28 | x << 14 | y;
  }

  private boolean matches(ReplayArena.PropKey landmark, int x, int y, int plane) {
    List<Location> list = locations.get(key(x, y, plane));
    if (list == null) return false;
    for (Location object : list)
      if (object.getId() == landmark.id && object.getType() == landmark.type) return true;
    return false;
  }

  enum Progress { YIELD, WAIT, READY }

  /** True to try the missing pieces again, false to carry on without them. */
  private boolean retry(Patience patience) {
    boolean again = missing > 0 && !patience.ranOut(missing);
    missing = 0;
    return again;
  }

  // Keep the cursor between client ticks. Only a genuine cache miss needs a delayed retry.
  Progress prepare(long deadline) {
    if (regionIds == null) {
      Set<Integer> ids = new HashSet<>();
      for (int[] t : request.tiles)
        if (t != null) ids.add((t[0] >> 6) << 8 | t[1] >> 6);
      regionIds = ids.stream().mapToInt(Integer::intValue).toArray();
    }
    while (nextRegion < regionIds.length) {
      int id = regionIds[nextRegion++];
      region(id, false);
      if (!regions.containsKey(id)) missing++;
      else if (regionIds.length == 1 && !request.landmarks.isEmpty())
        ReplayInstanceAlignment.align(request, this::matches);
      if (clock.getAsLong() >= deadline) return Progress.YIELD;
    }
    if (missing > 0 && nextRow == 0 && nextObject == 0) {
      if (retry(squares)) {
        nextRegion = 0;
        return Progress.WAIT;
      }
      for (int id : regionIds)
        if (region(id, true) == null) regions.put(id, null);
    }
    while (nextRow <= SIZE) {
      int i = nextRow++;
      for (int j = 0; j <= SIZE; j++) {
        int[] t = request.tiles[i * (SIZE + 1) + j];
        if (t == null) continue;
        Region region = regions.get((t[0] >> 6) << 8 | t[1] >> 6);
        if (region == null) continue;
        int x = t[0] & 63, y = t[1] & 63, plane = t[2];
        // Bridge flags belong to tiles. A shared corner needs both physical heights,
        // even at the edge of a map square (e.g. the pillars on Zulrah's island).
        heights[i][j] = -region.getTileHeight(plane, x, y);
        bridgeHeights[i][j] = -region.getTileHeight(Math.min(3, plane + 1), x, y);
        if (i == SIZE || j == SIZE) continue;
        boolean bridge = plane < 3 && (region.getTileSetting(1, x, y) & 2) != 0;
        bridges[i * SIZE + j] = bridge;
        int z = bridge ? plane + 1 : plane;
        boolean paintReady = paintTile(region, x, y, z, i, j, t[3]);
        boolean showsBelow = z != plane && floor[i][j] == -1 && top[i][j] == -1 && texture[i][j] == -1;
        paintsBelow[i * SIZE + j] = showsBelow;
        if (showsBelow) paintReady = paintTile(region, x, y, plane, i, j, t[3]);
        if (!paintReady) missing++;
        if (showsBelow) collectScenery(t, plane, i, j, true);
        collectScenery(t, z, i, j, false);
      }
      if (clock.getAsLong() >= deadline) return Progress.YIELD;
    }
    if (missing > 0 && nextObject == 0 && retry(ground)) {
      nextRow = 0;
      scenery.clear();
      return Progress.WAIT;
    }
    while (nextObject < scenery.size()) {
      if (assets != null && !assets.canLoad()) return Progress.WAIT;
      Scenery prop = scenery.get(nextObject++);
      try {
        if (!prepareObject(prop)) missing++;
      } catch (RuntimeException unreadable) {
        LOG.debug("Can't read object {}", prop.id, unreadable);
        prop.absent = true;
      }
      if (clock.getAsLong() >= deadline) return Progress.YIELD;
    }
    if (!retry(objects)) return Progress.READY;
    nextObject = 0;
    return Progress.WAIT;
  }

  private boolean prepareObject(Scenery p) {
    if (p.absent || p.mesh != null) return true;
    ObjectDefinition def = bank.object(p.id);
    if (def == null) return false;
    if (bank.objectParts(def, p.type) == null) {
      p.absent = true;
      return true;
    }
    Model model = bank.prop(def, p.type);
    if (model == null) return false;
    p.mesh = meshes.get(model);
    if (p.mesh == null) {
      int key = (index + 1) * 100_000 + meshes.size();
      if (!bank.sendMesh(assets, key, model)) return false;
      meshes.put(model, key);
      p.mesh = key;
    }
    double dx = (p.rotation % 2 == 0 ? def.getSizeX() : def.getSizeY()) * .5 - .5;
    double dy = (p.rotation % 2 == 0 ? def.getSizeY() : def.getSizeX()) * .5 - .5;
    for (int j = 0; j < p.templateRotation; j++) {
      double v = dx;
      dx = dy;
      dy = -v;
    }
    p.centerX = startX + p.x + .5 + dx;
    p.centerY = startY + p.y + .5 + dy;
    p.contour = def.getContouredGround();
    if (def.isShadow() && p.type != 22) {
      float height = 0;
      for (int v = 0; v < model.getVerticesCount(); v++)
        height = Math.max(height, -model.getVerticesY()[v]);
      if (height >= 32) p.shadow = Math.min(2.4, .45 + height / 230.0);
    }
    return true;
  }

  private void collectScenery(int[] tile, int plane, int x, int y, boolean below) {
    List<Location> list = locations.get(key(tile[0], tile[1], plane));
    if (list == null) return;
    for (Location location : list) {
      // Roofs would obscure the replay.
      if (location.getType() >= 12 && location.getType() <= 17) continue;
      Scenery prop = new Scenery();
      prop.x = x;
      prop.y = y;
      prop.id = location.getId();
      prop.type = location.getType();
      prop.rotation = location.getOrientation();
      prop.templateRotation = tile[3];
      prop.below = below;
      prop.bridge = plane != tile[2];
      scenery.add(prop);
    }
  }

  private boolean paintTile(Region region, int x, int y, int plane, int i, int j, int rotation) {
    int overlayId = region.getOverlayId(plane, x, y);
    floor[i][j] = colour(region.getUnderlayId(plane, x, y), false);
    top[i][j] = colour(overlayId, true);
    OverlayDefinition overlay = overlays.get(overlayId);
    texture[i][j] = overlay == null ? -1 : overlay.getTexture();
    shape[i][j] = region.getOverlayPath(plane, x, y) << 2
        | (region.getOverlayRotation(plane, x, y) + rotation & 3);
    return floor[i][j] != -2 && top[i][j] != -2
        && (texture[i][j] < 0 || bank.sendTexture(assets, texture[i][j]));
  }

  private int colour(int id, boolean overlay) {
    if (id <= 0) return -1;
    int key = id | (overlay ? 65536 : 0);
    Integer cached = colours.get(key);
    if (cached != null) return cached;
    byte[] bytes = bank.config(overlay ? 4 : 1, id - 1);
    if (bytes == null) return -2;
    int rgb;
    if (overlay) {
      OverlayDefinition d = new OverlayLoader().load(id - 1, bytes);
      overlays.put(id, d);
      rgb = d.getRgbColor();
      if (d.getTexture() >= 0) {
        int[] pixels = bank.client.getTextureProvider().load(d.getTexture());
        if (pixels != null && pixels.length > 0) {
          int r = 0, g = 0, b = 0, n = 0;
          for (int i = 0; i < pixels.length; i += 17)
            if (pixels[i] != 0) {
              r += pixels[i] >> 16 & 255;
              g += pixels[i] >> 8 & 255;
              b += pixels[i] & 255;
              n++;
            }
          if (n > 0) rgb = (r / n) << 16 | (g / n) << 8 | b / n;
        }
      }
      if (d.getTexture() >= 0 && rgb == 0xff00ff) rgb = d.getSecondaryRgbColor();
      if (rgb == 0xff00ff) rgb = -1;
    } else rgb = new UnderlayLoader().load(id - 1, bytes).getColor();
    colours.put(key, rgb);
    return rgb;
  }

  static class Terrain {
    int index;
    int[] heights, bridgeHeights, floor, top, shape, texture;
    boolean[] bridges, paintsBelow;
    List<TerrainProp> props = new ArrayList<>();
  }

  static final class TerrainProp {
    final int mesh, yaw, contour;
    final ReplayArena.PropKey key;
    final float x, y, shadow;
    final boolean below, bridge;

    TerrainProp(Scenery prop, int startX, int startY) {
      mesh = prop.mesh;
      key = new ReplayArena.PropKey(startX + prop.x, startY + prop.y, prop.id, prop.type);
      yaw = ((prop.rotation + prop.templateRotation) & 3) * 512;
      contour = prop.contour;
      x = (float) prop.centerX;
      y = (float) prop.centerY;
      shadow = (float) prop.shadow;
      below = prop.below;
      bridge = prop.bridge;
    }
  }

  private static int[] flatten(int[][] matrix) {
    return Arrays.stream(matrix).flatMapToInt(Arrays::stream).toArray();
  }

  /** Colours that never loaded are left unpainted. */
  private static int[] painted(int[][] colours) {
    return Arrays.stream(flatten(colours)).map(c -> Math.max(-1, c)).toArray();
  }

  Terrain terrain() {
    Terrain t = new Terrain();
    t.index = index;
    t.heights = flatten(heights);
    t.bridgeHeights = flatten(bridgeHeights);
    t.bridges = bridges.clone();
    t.paintsBelow = paintsBelow.clone();
    t.floor = painted(floor);
    t.top = painted(top);
    t.shape = flatten(shape);
    t.texture = flatten(texture);
    for (Scenery p : scenery) if (p.mesh != null) t.props.add(new TerrainProp(p, startX, startY));
    return t;
  }
}
