package com.deathcamwebhook.replay;

import com.deathcamwebhook.DeathSignals;
import com.deathcamwebhook.FrameCost;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import net.runelite.api.*;
import net.runelite.api.GameState;
import net.runelite.api.coords.*;
import net.runelite.api.events.*;
import net.runelite.api.gameval.SpriteID;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.*;
import net.runelite.client.input.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Watches the game and records what happens as data. Runs on the game thread, so it only copies numbers;
 * the recorder runs elsewhere.
 */
public final class ReplayCapture implements AutoCloseable {
  public interface Listener {
    /** On the game thread, at the moment of a death or test. */
    void marked(boolean test);

    /** On the recording thread, once the clip is complete. */
    void recorded(ReplayClip clip);
  }

  private static final Logger LOG = LoggerFactory.getLogger(ReplayCapture.class);
  private final Client client;
  private final BooleanSupplier enabled;
  private final FrameCost cost;
  private final Listener listener;
  private final ReplayRecorder recorder = new ReplayRecorder();
  private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
    Thread thread = new Thread(task, "death-cam-3d-record");
    thread.setDaemon(true);
    return thread;
  });
  private final DeathSignals deaths = new DeathSignals();
  private NPC opponent;
  private ActorData lastPlayer, lastOpponent;
  private OverheadData lastOverheads;
  private int lastOpponentId = -1;
  private final IdentityHashMap<Projectile, Integer> shots = new IdentityHashMap<>();
  private final IdentityHashMap<Projectile, Player> pendingShots = new IdentityHashMap<>();
  private final ReplayCrowdCapture crowd = new ReplayCrowdCapture();
  private final ReplayLootCapture loot = new ReplayLootCapture();
  private final ReplayArenaCapture arena = new ReplayArenaCapture();
  private long lastPulse, nextMotion, nextArena, nextOpponentSearch;
  /** Set on the game thread when a clip starts, cleared by the worker when it is done. */
  private volatile boolean marked;

  public ReplayCapture(Client client, BooleanSupplier enabled, FrameCost cost, Listener listener) {
    this.client = client;
    this.enabled = enabled;
    this.cost = cost;
    this.listener = listener;
  }

  @Override public void close() { worker.shutdown(); }

  static long now() {
    return TimeUnit.NANOSECONDS.toMillis(System.nanoTime());
  }

  private boolean eligible() {
    return client.getGameState() == GameState.LOGGED_IN && client.getLocalPlayer() != null && enabled.getAsBoolean();
  }

  private void submit(Runnable task) {
    try {
      worker.execute(() -> {
        try {
          task.run();
        } catch (RuntimeException e) {
          LOG.warn("Could not record this moment", e);
          recorder.reset();
          marked = false;
        }
      });
    } catch (RejectedExecutionException closed) {
      LOG.debug("Recording stopped");
    }
  }

  private void clearCapture() {
    shots.clear();
    pendingShots.clear();
    crowd.reset();
    arena.reset();
    loot.reset();
    opponent = null;
    lastPlayer = null;
    lastOpponent = null;
    lastOverheads = null;
    lastOpponentId = -1;
  }

  static class ActorData {
    int x, y, yaw, seq, frame;
    MotionData motion;
    ReplayPrecision.Spot[] spots;

    static ActorData from(Actor a) {
      return from(a, false);
    }

    static ActorData from(Actor a, boolean precise) {
      ActorData d = new ActorData();
      WorldPoint p = renderedTile(a);
      d.x = p.getX();
      d.y = p.getY();
      d.yaw = a.getCurrentOrientation() & 2047;
      int seq = a.getAnimation();
      d.seq = seq >= 0 ? seq : a.getPoseAnimation();
      d.frame = Math.max(0, seq >= 0 ? a.getAnimationFrame() : a.getPoseAnimationFrame());
      LocalPoint point = precise ? a.getLocalLocation() : null;
      if (point != null && a.getWorldView() != null) {
        int movement = a.getPoseAnimation();
        int mask = Perspective.LOCAL_TILE_SIZE - 1;
        d.motion = new MotionData(point.getX() & mask, point.getY() & mask,
            seq >= 0 && movement != a.getIdlePoseAnimation() ? movement : -1,
            Math.max(0, a.getPoseAnimationFrame()), seq >= 0);
      }
      return d;
    }

    boolean changedFrom(ActorData previous) {
      if (previous == null || x != previous.x || y != previous.y || seq != previous.seq) return true;
      if (motion == null) return previous.motion != null;
      return yaw != previous.yaw || frame != previous.frame || !motion.sameAs(previous.motion);
    }

    float preciseX() { return x + motion.x / (float) Perspective.LOCAL_TILE_SIZE; }
    float preciseY() { return y + motion.y / (float) Perspective.LOCAL_TILE_SIZE; }
  }

  static final class MotionData {
    final int x, y, movement, frame;
    final boolean action;

    MotionData(int x, int y, int movement, int frame, boolean action) {
      this.x = x;
      this.y = y;
      this.movement = movement;
      this.frame = movement < 0 ? 0 : frame;
      this.action = action;
    }

    boolean sameAs(MotionData other) {
      return other != null && x == other.x && y == other.y && movement == other.movement
          && frame == other.frame && action == other.action;
    }
  }

  static WorldPoint renderedTile(Actor actor) {
    WorldPoint server = actor.getWorldLocation();
    LocalPoint point = actor.getLocalLocation();
    WorldView view = actor.getWorldView();
    return point == null || view == null
        ? server
        : WorldPoint.fromLocal(view, point.getX(), point.getY(), server.getPlane());
  }

  static int observedNpcModel(NPC npc) {
    return resolvedNpcModel(npc);
  }

  static int resolvedNpcModel(NPC npc) {
    NPCComposition base = npc.getComposition();
    if (base == null || base.getConfigs() == null) return npc.getId();
    NPCComposition current = npc.getTransformedComposition();
    return current == null ? -1 : current.getId();
  }

  static class NpcData {
    int id, hp, scale;
    int index = -1, crowdKey = -1;
    ActorData actor;
  }

  static class ShotData {
    int id, dx, dy, delay, duration;
    boolean outgoing;
  }

  static class State {
    // Scene-local actor key, remapped to a public fighter slot before sharing.
    int hitPlayer = -1;
    ActorData actor;
    NpcData npc;
    int[] camera;
    int hp, max_hp, prayer;
    int[] hit;
    ShotData shot;
    boolean visible = true;
  }

  static class Sample {
    int world, plane, revision;
    int[] chunks;
    String name;
    CacheRequest.Look look;
    ReplayCrowd.Observation[] crowd;
    ReplayCrowd.Shot crowdShot;
    List<ReplayLoot.Stack> loot = List.of();
    ReplayArena.Snapshot arena = ReplayArena.Snapshot.EMPTY;
    State state = new State();
    OverheadData overheads;
    boolean death, test;
  }

  static class OverheadData {
    private static final int[][] EMPTY = new int[0][];
    int[][] player, npc;
    boolean player_bar;

    static OverheadData capture(Player player, NPC opponent) {
      OverheadData data = new OverheadData();
      HeadIcon prayer = player.getOverheadIcon();
      int skull = player.getSkullIcon();
      List<int[]> head = new ArrayList<>(2);
      if (prayer != null) head.add(new int[] {SpriteID.HEADICONS_PRAYER, prayer.ordinal()});
      if (skull >= 0 && skull <= 255) head.add(new int[] {SpriteID.HEADICONS_PK, skull});
      data.player = head.isEmpty() ? EMPTY : head.toArray(EMPTY);
      data.player_bar = player.getHealthRatio() >= 0;
      data.npc = EMPTY;
      if (opponent != null) {
        int[] archives = opponent.getOverheadArchiveIds();
        short[] frames = opponent.getOverheadSpriteIds();
        if (archives != null && frames != null) {
          List<int[]> icons = new ArrayList<>();
          for (int i = 0; i < Math.min(archives.length, frames.length) && icons.size() < 8; i++) {
            if (archives[i] >= 0 && archives[i] <= 65535 && frames[i] >= 0 && frames[i] <= 255)
              icons.add(new int[] {archives[i], frames[i]});
          }
          if (!icons.isEmpty()) data.npc = icons.toArray(EMPTY);
        }
      }
      return data;
    }

    boolean changedFrom(OverheadData previous) {
      return previous == null
          || player_bar != previous.player_bar
          || !Arrays.deepEquals(player, previous.player)
          || !Arrays.deepEquals(npc, previous.npc);
    }
  }

  // RuneLite exposes camera angles in JAU14. Actor headings and the replay format use JAU11.
  static int replayAngle(int angle14) {
    return (angle14 & 16383) >>> 3;
  }

  static int[] chunks(Player p, ActorData rendered) {
    WorldView v = p.getWorldView();
    if (v == null || !v.isInstance()) return null;
    // ReplayRecorder stores the rendered tile as the origin. During a run the server tile
    // may already be across the next chunk boundary, shifting the whole map by eight tiles.
    int[][] map = v.getInstanceTemplateChunks()[p.getWorldLocation().getPlane()];
    int bx = (rendered.x - v.getBaseX()) >> 3, by = (rendered.y - v.getBaseY()) >> 3;
    int[] out = new int[25];
    for (int i = 0; i < 5; i++)
      for (int j = 0; j < 5; j++) {
        int x = bx + i - 2, y = by + j - 2;
        out[i * 5 + j] = x >= 0 && x < map.length && y >= 0 && y < map[x].length ? map[x][y] : -1;
      }
    return out;
  }

  /** Marks this moment as if the player had died. False if a clip is already being recorded. */
  public boolean test() {
    if (marked || !eligible()) return false;
    Sample sample = new Sample();
    sample.test = true;
    observe(sample, null, false);
    return marked;
  }

  private void observe() { observe(new Sample(), null, false); }

  // Resolve the live hit target on the game thread before handing off the sample.
  private void observe(Sample s, Player hitPlayer, boolean ownHit) {
    if (!eligible()) return;
    long t = now();
    State d = s.state;
    Player p = client.getLocalPlayer();
    if (p.getPlayerComposition() == null) return;
    // Keep the NPC associated with this shot even when the player has already retargeted.
    if (d.shot == null && p.getInteracting() instanceof NPC) opponent = (NPC) p.getInteracting();
    if (opponent != null && p.getWorldLocation().distanceTo(opponent.getWorldLocation()) > 24)
      opponent = null;
    if (opponent == null && p.getWorldView() != null && t >= nextOpponentSearch) {
      nextOpponentSearch = t + 200;
      for (NPC n : p.getWorldView().npcs())
        if (n.getInteracting() == p) {
          opponent = n;
          break;
        }
    }
    s.name = p.getName();
    if (s.name == null) return;
    s.world = client.getWorld();
    s.revision = client.getRevision();
    s.plane = p.getWorldLocation().getPlane();
    s.look = CacheRequest.Look.from(p.getPlayerComposition());
    if (d.actor == null) d.actor = ActorData.from(p, true);
    s.chunks = chunks(p, d.actor);
    d.hp = Math.max(0, client.getBoostedSkillLevel(Skill.HITPOINTS));
    d.max_hp = client.getRealSkillLevel(Skill.HITPOINTS);
    d.prayer = client.getBoostedSkillLevel(Skill.PRAYER);
    d.camera = new int[] {replayAngle(client.getCameraYaw()), replayAngle(client.getCameraPitch()),
        ReplayClip.standardCamera()[2]};
    s.overheads = OverheadData.capture(p, opponent);
    int opponentModel = opponent == null ? -1 : observedNpcModel(opponent);
    if (opponentModel >= 0) {
      NpcData n = new NpcData();
      n.id = opponentModel;
      n.hp = opponent.getHealthRatio();
      n.scale = opponent.getHealthScale();
      n.actor = ActorData.from(opponent, true);
      if (n.actor.motion != null) n.index = opponent.getIndex();
      d.npc = n;
    }
    if (opponent != null && opponentModel != lastOpponentId) crowd.sampleChanged();
    s.crowd = crowd.sample(p, opponent, t, client.getGameCycle(), ownHit ? hitPlayer : null);
    if (hitPlayer != null) {
      d.hitPlayer = crowd.playerTarget(hitPlayer, s.crowd);
      if (d.hitPlayer < 0) return; // A missing actor must never turn into damage on the recorder.
    }
    if (d.npc != null) d.npc.crowdKey = crowd.key(opponent);
    s.arena = arena.current();
    s.loot = loot.sample(p.getWorldView(), s.plane);
    lastPlayer = d.actor;
    lastOverheads = s.overheads;
    lastOpponent = d.npc == null ? null : d.npc.actor;
    lastOpponentId = d.npc == null ? -1 : d.npc.id;
    if ((s.death || s.test) && !marked) {
      marked = true;
      listener.marked(s.test);
    }
    submit(() -> recorder.sample(t, s));
  }

  @Subscribe
  public void onGameTick(GameTick e) {
    long started = System.nanoTime();
    shots.values().removeIf(t -> t < client.getGameCycle());
    observe();
    cost.add(System.nanoTime() - started);
  }

  // ClientTick already runs once per game cycle. A second wall-clock timer at 20 ms
  // would miss cycles when the client dispatches two ticks close together.
  static int motionInterval(Player player, NPC opponent) {
    if (player.getInteracting() != null || player.getHealthRatio() >= 0
        || opponent != null && opponent.getInteracting() == player) return 0;
    return 40;
  }

  @Subscribe
  public void onClientTick(ClientTick e) {
    long started = System.nanoTime();
    long t = now();
    if (eligible()) {
      if (!pendingShots.isEmpty()) retryShots();
      if (t >= nextMotion) sampleMotion(t);
    }
    if (marked && t - lastPulse >= 80) {
      lastPulse = t;
      submit(this::finish);
    }
    cost.add(System.nanoTime() - started);
  }

  private void finish() {
    if (!recorder.ready(now())) {
      if (!recorder.recording()) marked = false; // The death sample itself failed
      return;
    }
    ReplayClip clip = recorder.finish();
    marked = false;
    listener.recorded(clip);
  }

  private void sampleMotion(long t) {
    Player player = client.getLocalPlayer();
    nextMotion = t + motionInterval(player, opponent);
    int opponentModel = opponent == null ? -1 : observedNpcModel(opponent);
    boolean arenaChanged = false;
    if (t >= nextArena) {
      nextArena = t + 100;
      arenaChanged = arena.sample(client, player, opponent);
      boolean zulrah = ReplayCrowdCapture.zulrah(opponent) || ReplayCrowdCapture.zulrah(player.getInteracting());
      if (zulrah || player.getInteracting() != null) checkProjectiles(player, zulrah);
    }
    ActorData motion = ActorData.from(player, true);
    if (arenaChanged || loot.dirty() || crowd.needsSample(t) || motion.changedFrom(lastPlayer)
        || OverheadData.capture(player, opponent).changedFrom(lastOverheads)
        || opponentModel != lastOpponentId
        || (opponentModel >= 0 && ActorData.from(opponent, true).changedFrom(lastOpponent))) {
      Sample sample = new Sample();
      sample.state.actor = motion;
      observe(sample, null, false);
    }
  }

  @Subscribe
  public void onItemSpawned(ItemSpawned event) { loot.changed(event.getTile()); }

  @Subscribe
  public void onItemDespawned(ItemDespawned event) { loot.changed(event.getTile()); }

  @Subscribe
  public void onItemQuantityChanged(ItemQuantityChanged event) { loot.changed(event.getTile()); }

  @Subscribe
  public void onGameObjectSpawned(GameObjectSpawned e) {
    if (eligible()) arena.sceneObjectChanged(e.getGameObject());
  }

  @Subscribe
  public void onGameObjectDespawned(GameObjectDespawned e) {
    if (eligible()) arena.sceneObjectChanged(e.getGameObject());
  }

  @Subscribe
  public void onGroundObjectSpawned(GroundObjectSpawned e) {
    if (eligible()) arena.sceneObjectChanged(e.getGroundObject());
  }

  @Subscribe
  public void onGroundObjectDespawned(GroundObjectDespawned e) {
    if (eligible()) arena.sceneObjectChanged(e.getGroundObject());
  }

  @Subscribe
  public void onWallObjectSpawned(WallObjectSpawned e) {
    if (eligible()) arena.sceneObjectChanged(e.getWallObject());
  }

  @Subscribe
  public void onWallObjectDespawned(WallObjectDespawned e) {
    if (eligible()) arena.sceneObjectChanged(e.getWallObject());
  }

  @Subscribe
  public void onDecorativeObjectSpawned(DecorativeObjectSpawned e) {
    if (eligible()) arena.sceneObjectChanged(e.getDecorativeObject());
  }

  @Subscribe
  public void onDecorativeObjectDespawned(DecorativeObjectDespawned e) {
    if (eligible()) arena.sceneObjectChanged(e.getDecorativeObject());
  }

  @Subscribe
  public void onAnimationChanged(AnimationChanged e) {
    Player local = client.getLocalPlayer();
    if (local == null || !eligible()) return;
    Actor actor = e.getActor();
    if (actor instanceof Player && actor != local
        && (actor.getInteracting() == local || local.getInteracting() == actor)) {
      crowd.sampleChanged();
      observe();
    } else if (actor == local || actor == opponent) {
      if (actor == local && local.getInteracting() instanceof Player) crowd.sampleChanged();
      observe();
    }
  }

  @Subscribe
  public void onInteractingChanged(InteractingChanged e) {
    Player local = client.getLocalPlayer();
    if (local != null && ((e.getSource() == local && e.getTarget() instanceof Player)
        || (e.getTarget() == local && e.getSource() instanceof Player))) {
      crowd.rosterChanged();
      crowd.sampleChanged();
      observe();
    }
  }

  @Subscribe
  public void onHitsplatApplied(HitsplatApplied e) {
    if (!eligible()) return;
    Actor a = e.getActor();
    Player p = client.getLocalPlayer();
    Hitsplat splat = e.getHitsplat();
    Player target = null;
    if (a instanceof NPC && (a == opponent || a == p.getInteracting())) {
      opponent = (NPC) a;
    } else if (a != p) {
      if (!(a instanceof Player)) return;
      target = (Player) a;
      if (!ReplayCrowdCapture.relevantHit(p, target, splat.isMine()) && !crowd.recentlyFought(target, now())) return;
    }
    Sample sample = new Sample();
    sample.state.hit = hit(a instanceof NPC ? 1 : 0, splat);
    observe(sample, target, splat.isMine());
  }

  private static int[] hit(int target, Hitsplat hit) {
    int amount = hit.getAmount();
    int type = hit.getHitsplatType();
    int standard = amount == 0 ? ReplaySprites.BLOCK_ME : ReplaySprites.DAMAGE_ME;
    if (type == standard || type < 0 || type > 32765) return new int[] {target, amount};
    // Keep 0/1 compatible with old files. Use the other signed values for type and target.
    return new int[] {target == 0 ? type + 2 : -type - 1, amount};
  }

  @Subscribe
  public void onProjectileMoved(ProjectileMoved e) {
    if (eligible()) captureProjectile(e.getProjectile(), client.getLocalPlayer(), client.getGameCycle());
  }

  // The first move can precede interaction or the opponent's roster entry. Recheck only
  // our attacks and Zulrah's ground attacks, retaining the original game-cycle timing.
  private void checkProjectiles(Player player, boolean zulrah) {
    int cycle = client.getGameCycle();
    int checked = 0;
    Actor target = player.getInteracting();
    for (Projectile proj : client.getProjectiles()) {
      if (++checked > 32) break;
      if (proj.getEndCycle() <= cycle || shots.containsKey(proj)) continue;
      if (zulrah && ReplayCrowdCapture.zulrahEffect(proj.getId())
          || proj.getSourceActor() == player
          || target != null && proj.getTargetActor() == target && proj.getSourceActor() == null)
        captureProjectile(proj, player, cycle);
    }
  }

  // A tile projectile may only get one movement event. Recheck our unresolved
  // spells one cycle after launch even if the player is no longer interacting.
  private void retryShots() {
    if (!eligible()) {
      pendingShots.clear();
      return;
    }
    Player player = client.getLocalPlayer();
    int cycle = client.getGameCycle();
    var pending = pendingShots.entrySet().iterator();
    while (pending.hasNext()) {
      var entry = pending.next();
      Projectile shot = entry.getKey();
      if (entry.getValue() != player || shots.containsKey(shot) || shot.getEndCycle() <= cycle) {
        pending.remove();
      } else if (cycle > shot.getStartCycle()) {
        pending.remove();
        captureProjectile(shot, player, cycle);
      }
    }
  }

  private void captureProjectile(Projectile proj, Player p, int cycle) {
    if (shots.containsKey(proj)) return;
    Actor source = crowd.shooter(proj, p);
    if (source == p && proj.getTargetActor() == null && cycle <= proj.getStartCycle()
        && proj.getStartCycle() - cycle <= 250 && proj.getEndCycle() > proj.getStartCycle() + 1
        && ReplayCasts.boltBlastOrWave(proj.getId() - 1)
        && (pendingShots.size() < 4 || pendingShots.containsKey(proj))) {
      pendingShots.put(proj, p);
      return;
    }
    ReplayCrowd.Shot crowdShot = crowd.shot(proj, p, cycle, source);
    ShotData shot = playerShot(proj, p, cycle, crowdShot, source);
    if (shot == null && crowdShot == null) return;
    // A tile-only source can become identifiable once the NPC roster is sampled.
    if (shot == null && !crowdShot.npcShot && source == null
        && (ReplayCrowdCapture.zulrahEffect(proj.getId()) || proj.getTargetActor() != null && proj.getTargetActor() != p))
      return;
    shots.put(proj, proj.getEndCycle());
    if (shot == null && !crowd.acceptShot(cycle)) return;
    if (shot != null) {
      Actor npc = shot.outgoing ? proj.getTargetActor() : source;
      if (npc instanceof NPC) opponent = (NPC) npc;
    }
    Sample sample = new Sample();
    sample.state.shot = shot;
    if (shot == null) sample.crowdShot = crowdShot;
    observe(sample, null, false);
  }

  static ShotData playerShot(Projectile proj, Player p, int cycle, ReplayCrowd.Shot observed, Actor source) {
    boolean outgoing = source == p;
    Actor n = outgoing ? proj.getTargetActor() : source;
    if (!outgoing && proj.getTargetActor() != p) return null;
    WorldPoint other;
    if (n instanceof NPC) other = renderedTile(n);
    else if (!outgoing && n == null && observed != null && observed.npcShot) other = proj.getSourcePoint();
    else return null;
    WorldPoint pos = renderedTile(p);
    if (pos.distanceTo(other) > 24) return null;
    ShotData shot = new ShotData();
    shot.id = proj.getId();
    shot.dx = other.getX() - pos.getX();
    shot.dy = other.getY() - pos.getY();
    shot.outgoing = outgoing;
    shot.delay = (proj.getStartCycle() - cycle) * 20;
    shot.duration = (proj.getEndCycle() - proj.getStartCycle()) * 20;
    if (shot.duration <= 0 || shot.duration > 5000 || Math.abs(shot.delay) > 5000) return null;
    return shot;
  }

  @Subscribe
  public void onNpcSpawned(NpcSpawned e) { crowd.rosterChanged(); }

  @Subscribe
  public void onPlayerSpawned(PlayerSpawned e) { crowd.rosterChanged(); }

  @Subscribe
  public void onPlayerDespawned(PlayerDespawned e) { crowd.rosterChanged(); }

  @Subscribe
  public void onNpcDespawned(NpcDespawned e) {
    crowd.rosterChanged();
    if (e.getNpc() == opponent) opponent = null;
  }

  @Subscribe
  public void onActorDeath(ActorDeath e) {
    if (e.getActor() == client.getLocalPlayer()
        && deaths.death(client.getBoostedSkillLevel(Skill.HITPOINTS), now())) died();
  }

  // Can arrive before ActorDeath, or be the only signal before the respawn loads.
  @Subscribe
  public void onStatChanged(StatChanged e) {
    if (e.getSkill() == Skill.HITPOINTS && deaths.hitpoints(e.getBoostedLevel(), now())) died();
  }

  private void died() {
    if (marked) return;
    if (client.getGameState() == GameState.LOADING && client.getLocalPlayer() != null && enabled.getAsBoolean()) {
      long t = now();
      marked = true;
      listener.marked(false);
      submit(() -> recorder.diedBeforeLeaving(t));
      return;
    }
    Sample sample = new Sample();
    sample.death = true;
    observe(sample, null, false);
  }

  @Subscribe
  public void onGameStateChanged(GameStateChanged e) {
    GameState state = e.getGameState();
    if (state == GameState.LOGGED_IN) return;
    long t = now();
    clearCapture();
    if (state != GameState.LOADING) deaths.reset();
    submit(() -> recorder.leave(t));
  }
}
