package com.deathcamwebhook.replay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import com.deathcamwebhook.FrameCost;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Hitsplat;
import net.runelite.api.IndexedObjectSet;
import net.runelite.api.NPC;
import net.runelite.api.NPCComposition;
import net.runelite.api.Player;
import net.runelite.api.PlayerComposition;
import net.runelite.api.Skill;
import net.runelite.api.WorldView;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.events.ActorDeath;
import net.runelite.api.events.ClientTick;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.HitsplatApplied;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/** Drives the capture with game events, up to a finished clip. */
public class ReplayCaptureTest {
  private final Client client = mock(Client.class);
  private final Player player = mock(Player.class);
  private final NPC boss = mock(NPC.class);
  private final LinkedBlockingQueue<ReplayClip> clips = new LinkedBlockingQueue<>();
  private final List<Boolean> marks = new CopyOnWriteArrayList<>();
  private volatile boolean enabled = true;
  private ReplayCapture capture;

  @SuppressWarnings("unchecked")
  private static <T> IndexedObjectSet<T> set(List<T> items) {
    IndexedObjectSet<T> set = mock(IndexedObjectSet.class);
    when(set.iterator()).thenAnswer(i -> items.iterator());
    return set;
  }

  @Before public void setUp() {
    WorldView view = mock(WorldView.class);
    doAnswer(i -> set(List.of(boss))).when(view).npcs();
    doAnswer(i -> set(List.of(player))).when(view).players();
    PlayerComposition look = mock(PlayerComposition.class);
    when(look.getEquipmentIds()).thenReturn(new int[12]);
    when(look.getColors()).thenReturn(new int[5]);
    when(look.getTransformedNpcId()).thenReturn(-1);
    when(player.getPlayerComposition()).thenReturn(look);
    when(player.getName()).thenReturn("Zezima");
    when(player.getSkullIcon()).thenReturn(-1);
    when(boss.getComposition()).thenReturn(mock(NPCComposition.class));
    when(boss.getId()).thenReturn(7416);
    when(boss.getInteracting()).thenReturn(player);
    when(player.getInteracting()).thenReturn(boss);
    for (var actor : List.of(player, boss)) {
      when(actor.getWorldView()).thenReturn(view);
      when(actor.getWorldLocation()).thenReturn(new WorldPoint(3095, 9832, 0));
      when(actor.getLocalLocation()).thenReturn(new LocalPoint(64, 64, -1));
      when(actor.getAnimation()).thenReturn(-1);
    }
    when(client.getGameState()).thenReturn(GameState.LOGGED_IN);
    when(client.getLocalPlayer()).thenReturn(player);
    when(client.getProjectiles()).thenReturn(new net.runelite.api.Deque<>() {
      @Override public java.util.Iterator<net.runelite.api.Projectile> iterator() { return List.<net.runelite.api.Projectile>of().iterator(); }
      @Override public void addLast(net.runelite.api.Projectile p) { }
      @Override public void clear() { }
    });
    when(client.getBoostedSkillLevel(Skill.HITPOINTS)).thenReturn(40);
    when(client.getRealSkillLevel(Skill.HITPOINTS)).thenReturn(99);
    when(client.getBoostedSkillLevel(Skill.PRAYER)).thenReturn(12);
    capture = new ReplayCapture(client, () -> enabled, new FrameCost(), new ReplayCapture.Listener() {
      @Override public void marked(boolean test) { marks.add(test); }
      @Override public void recorded(ReplayClip clip) { clips.add(clip); }
    });
  }

  @After public void tearDown() { capture.close(); }

  private void fight() {
    for (int i = 0; i < 5; i++) {
      capture.onGameTick(new GameTick());
      capture.onClientTick(new ClientTick());
    }
    Hitsplat splat = mock(Hitsplat.class);
    when(splat.getAmount()).thenReturn(40);
    when(splat.getHitsplatType()).thenReturn(ReplaySprites.DAMAGE_ME);
    HitsplatApplied hit = new HitsplatApplied();
    hit.setActor(player);
    hit.setHitsplat(splat);
    capture.onHitsplatApplied(hit);
  }

  private ReplayClip logOut() throws Exception {
    when(client.getGameState()).thenReturn(GameState.LOGIN_SCREEN);
    GameStateChanged event = new GameStateChanged();
    event.setGameState(GameState.LOGIN_SCREEN);
    capture.onGameStateChanged(event);
    TimeUnit.MILLISECONDS.sleep(100);
    capture.onClientTick(new ClientTick());
    return clips.poll(5, TimeUnit.SECONDS);
  }

  @Test public void anOrdinaryDeathBecomesAClip() throws Exception {
    fight();
    capture.onActorDeath(new ActorDeath(player));
    assertEquals(List.of(false), marks);
    ReplayClip clip = logOut();
    assertNotNull(clip);
    var last = clip.frames.get(clip.frames.size() - 1).state;
    assertEquals(0, last.hp);
    assertEquals(12, last.prayer);
    assertEquals(7416, last.npc.id);
    assertTrue(clip.frames.stream().anyMatch(f -> f.state.hit != null && f.state.hit[1] == 40));
  }

  @Test public void ignoresOtherDeaths() {
    fight();
    capture.onActorDeath(new ActorDeath(boss));
    assertTrue(marks.isEmpty());
  }

  @Test public void aTestClipNeedsNoDeath() throws Exception {
    fight();
    assertTrue(capture.test());
    assertFalse("only one clip at a time", capture.test());
    assertEquals(List.of(true), marks);
    ReplayClip clip = logOut();
    assertEquals(40, clip.frames.get(clip.frames.size() - 1).state.hp);
  }

  @Test public void recordsNothingWithoutAWebhook() throws Exception {
    enabled = false;
    fight();
    capture.onActorDeath(new ActorDeath(player));
    assertFalse(capture.test());
    assertTrue(marks.isEmpty());
    assertNull(clips.poll(200, TimeUnit.MILLISECONDS));
  }
}
