package com.deathcamwebhook.replay;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import java.util.concurrent.atomic.AtomicBoolean;
import net.runelite.api.Client;
import net.runelite.api.IndexDataBase;
import net.runelite.api.Model;
import net.runelite.api.ModelData;
import net.runelite.api.NPCComposition;
import org.junit.Before;
import org.junit.Test;

/** Loads a clip's models from a made-up game cache with pieces missing. */
public class AssetJobTest {
  private static final int SQUARE = 50 << 8 | 50;
  private final Client client = mock(Client.class);
  private final IndexDataBase maps = mock(IndexDataBase.class);
  private final AtomicBoolean done = new AtomicBoolean();
  private long clock;
  private ReplayScene scene;

  /** A flat map square: every tile has a height of 1, and nothing else. */
  private static byte[] terrain() {
    byte[] bytes = new byte[4 * 64 * 64 * 3];
    for (int i = 0; i < bytes.length; i += 3) {
      bytes[i + 1] = 1;
      bytes[i + 2] = 1;
    }
    return bytes;
  }

  @Before public void setUp() {
    when(client.getIndex(5)).thenReturn(maps);
    when(client.getIndexConfig()).thenReturn(mock(IndexDataBase.class));
    when(maps.getFileIds(anyInt())).thenReturn(new int[] {0, 1});
    when(maps.loadData(SQUARE, 0)).thenReturn(terrain());
    when(maps.loadData(SQUARE, 1)).thenReturn(new byte[] {0});
  }

  /** The player is shaped like NPC 7, so that no outfit is needed. */
  private void loadPlayer() {
    NPCComposition npc = mock(NPCComposition.class);
    when(npc.getModels()).thenReturn(new int[] {70});
    when(npc.getWidthScale()).thenReturn(128);
    when(npc.getHeightScale()).thenReturn(128);
    when(client.getNpcDefinition(7)).thenReturn(npc);
    Model model = mock(Model.class);
    when(model.getVerticesCount()).thenReturn(3);
    when(model.getFaceCount()).thenReturn(1);
    for (float[] points : new float[][] {{0, 1, 0}}) {
      when(model.getVerticesX()).thenReturn(points);
      when(model.getVerticesY()).thenReturn(points);
      when(model.getVerticesZ()).thenReturn(points);
    }
    when(model.getFaceIndices1()).thenReturn(new int[] {0});
    when(model.getFaceIndices2()).thenReturn(new int[] {1});
    when(model.getFaceIndices3()).thenReturn(new int[] {2});
    when(model.getFaceColors1()).thenReturn(new int[1]);
    when(model.getFaceColors2()).thenReturn(new int[1]);
    when(model.getFaceColors3()).thenReturn(new int[1]);
    ModelData data = mock(ModelData.class, i -> i.getMethod().getReturnType() == ModelData.class ? i.getMock()
        : i.getMethod().getReturnType() == Model.class ? model : null);
    when(client.loadModelData(70)).thenReturn(data);
  }

  /** Runs the job with 20 ms between ticks, as in the game. Returns how many seconds it took. */
  private double run() {
    ReplayRecorder recorder = new ReplayRecorder();
    for (int t = 0; t <= 200; t += 100) {
      ReplayCapture.Sample s = new ReplayCapture.Sample();
      s.name = "Zezima";
      s.look = new CacheRequest.Look();
      s.look.morph = 7;
      s.look.slots = new int[12];
      s.look.colors = new int[5];
      s.look.dyes = s.look.textures = new short[12][];
      s.overheads = new ReplayCapture.OverheadData();
      s.overheads.player = s.overheads.npc = new int[0][];
      s.state.actor = new ReplayCapture.ActorData();
      s.state.actor.x = s.state.actor.y = 50 * 64 + 32;
      s.state.actor.seq = -1;
      s.death = t == 200;
      recorder.sample(t, s);
    }
    recorder.leave(300);
    scene = new ReplayScene(recorder.finish());
    AssetJob job = new AssetJob(client, new SceneAssets(scene, Runnable::run, () -> true, () -> done.set(true)),
        scene.assets(), () -> clock);
    for (int tick = 0; tick < 2_000; tick++, clock += 20_000_000L)
      if (job.getAsBoolean()) return clock / 1e9;
    throw new AssertionError("never finished");
  }

  @Test public void loadsACompleteSceneWithoutWaiting() {
    loadPlayer();
    double seconds = run();
    assertTrue("took " + seconds, seconds < 3);
    assertTrue(done.get());
    assertTrue(scene.hasPlayerModel());
    assertNotNull(scene.ground[0]);
  }

  @Test public void drawsWithoutObjectsThatNeverLoad() {
    loadPlayer();
    when(maps.loadData(SQUARE, 1)).thenReturn(null);
    double seconds = run();
    assertTrue("took " + seconds, seconds > 3 && seconds < 6);
    assertTrue(scene.hasPlayerModel());
    assertNotNull(scene.ground[0]);
  }

  @Test public void drawsWithoutAMapThatNeverLoads() {
    loadPlayer();
    when(maps.loadData(SQUARE, 0)).thenReturn(null);
    double seconds = run();
    assertTrue("took " + seconds, seconds < 6);
    assertTrue(scene.hasPlayerModel());
  }

  @Test public void drawsWithoutAMapItCannotRead() {
    loadPlayer();
    when(maps.loadData(SQUARE, 0)).thenReturn(new byte[] {0, 1, 1});
    double seconds = run();
    assertTrue("took " + seconds, seconds < 3);
    assertTrue(scene.hasPlayerModel());
  }

  @Test public void waitsLongerForThePlayer() {
    double seconds = run();
    assertTrue("took " + seconds, seconds > 17);
    assertFalse(scene.hasPlayerModel());
  }

  @Test public void onlyGivesUpWithoutProgress() {
    Patience patience = new Patience(() -> clock);
    for (int missing = 10; missing > 0; missing--, clock += 2_000_000_000L) assertFalse(patience.ranOut(missing));
    assertFalse(patience.ranOut(1));
    clock += 1_000_000_000L;
    assertTrue(patience.ranOut(1));
  }
}
