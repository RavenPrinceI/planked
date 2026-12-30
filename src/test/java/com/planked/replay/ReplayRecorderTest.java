package com.planked.replay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class ReplayRecorderTest {
  private final ReplayRecorder recorder = new ReplayRecorder();

  private static ReplayCapture.Sample at(int x) {
    ReplayCapture.Sample s = new ReplayCapture.Sample();
    s.name = "Zezima";
    s.look = new CacheRequest.Look();
    s.overheads = new ReplayCapture.OverheadData();
    s.overheads.player = s.overheads.npc = new int[0][];
    s.state.actor = new ReplayCapture.ActorData();
    s.state.actor.x = x;
    s.state.hp = 50;
    return s;
  }

  private void play(long from, long to) {
    for (long t = from; t <= to; t += 100) recorder.sample(t, at(3200));
  }

  private void die(long t) {
    ReplayCapture.Sample s = at(3200);
    s.death = true;
    recorder.sample(t, s);
  }

  @Test public void keepsTenSecondsBeforeAndFourAfter() {
    play(0, 29_900);
    assertFalse(recorder.recording());
    die(30_000);
    assertTrue(recorder.recording());
    play(30_100, 33_900);
    assertFalse(recorder.ready(33_999));
    assertTrue(recorder.ready(34_000));
    ReplayClip clip = recorder.finish();
    assertEquals(0, clip.availableFrom);
    assertEquals(14_000, clip.duration);
    assertEquals(0, clip.frames.get(clip.frameAt(10_000)).state.hp);
    assertEquals(50, clip.frames.get(clip.frameAt(9_999)).state.hp);
    assertFalse(recorder.recording());
  }

  @Test public void endsAtTheRespawn() {
    play(0, 11_900);
    die(12_000);
    play(12_100, 14_900);
    recorder.sample(15_000, at(3500));
    recorder.sample(15_100, at(3500));
    assertTrue(recorder.ready(15_100));
    ReplayClip clip = recorder.finish();
    assertEquals(13_000, clip.duration);
    assertTrue(clip.frames.stream().allMatch(f -> f.state.actor.x == 3200));
  }

  @Test public void endsWhenLoggingOut() {
    play(0, 11_900);
    die(12_000);
    recorder.leave(13_000);
    assertTrue(recorder.ready(13_000));
    assertEquals(11_000, recorder.finish().duration);
  }

  @Test public void dropsFootageFromBeforeATeleport() {
    recorder.sample(0, at(9000));
    play(5_000, 7_900);
    die(8_000);
    recorder.leave(12_000);
    ReplayClip clip = recorder.finish();
    assertEquals(7_000, clip.availableFrom);
  }

  @Test public void aBusyFightNeverLosesTheDeath() {
    for (int t = 0; t < 10_000; t += 5) recorder.sample(t, at(3200));
    die(10_000);
    for (int t = 10_001; t < 14_000; t += 2) recorder.sample(t, at(3200));
    ReplayClip clip = recorder.finish();
    assertTrue(clip.frames.size() <= ReplayClip.MAX_FRAMES);
    assertEquals(0, clip.frames.get(clip.frameAt(10_000)).state.hp);
  }

  @Test public void keepsTheFightWhenTheMapLoadsInTheSamePlace() {
    play(0, 24_900);
    recorder.leave(25_000);
    play(25_600, 29_900);
    die(30_000);
    recorder.leave(35_000);
    ReplayClip clip = recorder.finish();
    assertEquals(0, clip.availableFrom);
    assertEquals(14_000, clip.duration);
  }

  private static ReplayCapture.Sample inInstance(int x, int template) {
    ReplayCapture.Sample s = at(x);
    s.chunks = new int[25];
    for (int i = 0; i < 25; i++) s.chunks[i] = template + (x >> 3) + i / 5;
    return s;
  }

  @Test public void keepsAnInstanceOnlyIfItIsTheSameOne() {
    for (int template : new int[] {1000, 2000}) {
      recorder.reset();
      for (int t = 0; t < 5_000; t += 100) recorder.sample(t, inInstance(3207, 1000));
      recorder.leave(5_000);
      ReplayCapture.Sample s = inInstance(3208, template);
      s.death = true;
      s.state.hp = 0;
      recorder.sample(5_500, s);
      recorder.leave(9_600);
      assertEquals(template == 1000 ? 4_500 : 10_000, recorder.finish().availableFrom);
    }
  }

  @Test public void aDeathReportedAfterTheRespawnShowsTheFight() {
    play(0, 29_900);
    recorder.leave(30_000);
    for (long t = 30_600; t < 32_000; t += 100) recorder.sample(t, at(9000));
    ReplayCapture.Sample late = at(9000);
    late.death = true;
    recorder.sample(32_000, late);
    assertTrue(recorder.ready(32_000));
    ReplayClip clip = recorder.finish();
    assertEquals(10_100, clip.duration);
    assertEquals(0, clip.availableFrom);
    assertEquals(0, clip.frames.get(clip.frameAt(10_000)).state.hp);
    assertTrue(clip.frames.stream().allMatch(f -> f.state.actor.x == 3200));
  }

  @Test public void aDeathReportedDuringTheLoadShowsTheFight() {
    play(0, 29_900);
    recorder.leave(30_000);
    recorder.diedBeforeLeaving(30_200);
    assertTrue(recorder.ready(30_200));
    assertTrue(recorder.finish().frames.stream().allMatch(f -> f.state.actor.x == 3200));
  }

  @Test public void staleHitpointsRightAfterActorDeathDoesNotFreezeTheClip() {
    play(0, 9_900);
    // ActorDeath arrives while Hitpoints still reads 25, followed by another sample before StatChanged sets 0.
    ReplayCapture.Sample death = at(3200);
    death.death = true;
    death.state.hp = 25;
    recorder.sample(10_000, death);

    ReplayCapture.Sample stale = at(3200);
    stale.state.hp = 25;
    recorder.sample(10_020, stale);

    for (long t = 10_100; t <= 12_400; t += 100) {
      ReplayCapture.Sample falling = at(3200);
      falling.state.hp = 0;
      recorder.sample(t, falling);
    }
    // In-place respawn at 12_500 should still freeze right before the respawn, not at 10_000.
    ReplayCapture.Sample respawn = at(3200);
    respawn.state.hp = 99;
    recorder.sample(12_500, respawn);
    recorder.leave(12_600);

    ReplayClip clip = recorder.finish();
    assertEquals(0, clip.frames.get(clip.frameAt(10_020)).state.hp);
    assertEquals(12_400, clip.lastMoment());
  }

  @Test public void aDeathRightAfterATeleportStaysThere() {
    play(0, 29_900);
    recorder.leave(30_000);
    recorder.sample(30_600, at(9000));
    ReplayCapture.Sample dead = at(9000);
    dead.death = true;
    dead.state.hp = 0;
    recorder.sample(31_000, dead);
    recorder.leave(35_100);
    ReplayClip clip = recorder.finish();
    assertTrue(clip.frames.stream().allMatch(f -> f.state.actor.x == 9000));
  }
}
