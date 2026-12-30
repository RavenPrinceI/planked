package com.planked.replay;

import static com.planked.replay.ReplayClip.AFTER;
import static com.planked.replay.ReplayClip.BEFORE;
import static com.planked.replay.ReplayClip.snapshot;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import com.planked.replay.ReplayCapture.ActorData;
import com.planked.replay.ReplayCapture.OverheadData;
import com.planked.replay.ReplayCapture.Sample;
import com.planked.replay.ReplayCapture.State;
import com.planked.replay.ReplayCrowd.Member;

/** Keeps the last few seconds of samples, and turns them into a clip after a death. Not thread safe. */
final class ReplayRecorder {
  /** Outfits kept free for the player, so a crowd can never use them all. */
  private static final int RESERVED_LOOKS = 64;
  /** How late a death can be reported after the respawn, measured from the last moment before it. */
  private static final long LATE_DEATH_MILLIS = 5_000;
  /** How long Hitpoints can lag behind ActorDeath before a non-zero reading means a respawn. */
  private static final long HP_SYNC_MILLIS = 1_200;
  private Deque<Observation> history = new ArrayDeque<>();
  /** What was recorded before the player last left the scene, and when that was. */
  private Deque<Observation> parked;
  private long parkedAt;
  private Observation marker;
  private boolean zeroHpSeen;
  private long end;

  @RequiredArgsConstructor
  private static final class Observation {
    final long time;
    final Sample sample;
    final State state;

    /** False after a respawn, teleport, world hop or change of character. */
    boolean continues(Sample next) {
      ActorData from = state.actor, to = next.state.actor;
      return next.world == sample.world && next.revision == sample.revision && next.name.equals(sample.name)
          && next.plane == sample.plane && Math.max(Math.abs(to.x - from.x), Math.abs(to.y - from.y)) <= 24;
    }

    /** Like {@link #continues}, but for after a load, when an instance may have been rebuilt differently. */
    boolean resumes(Sample next) {
      return continues(next) && sameChunks(state.actor, sample.chunks, next.state.actor, next.chunks);
    }

    /** Compares the 5x5 map chunks around each position where they overlap. */
    private static boolean sameChunks(ActorData a, int[] from, ActorData b, int[] to) {
      if (from == null || to == null) return from == to;
      int dx = (b.x >> 3) - (a.x >> 3), dy = (b.y >> 3) - (a.y >> 3), known = 0;
      for (int i = 0; i < 5; i++)
        for (int j = 0; j < 5; j++) {
          int u = i - dx, v = j - dy;
          if (u < 0 || u >= 5 || v < 0 || v >= 5) continue;
          int before = from[i * 5 + j], after = to[u * 5 + v];
          if (before == -1 || after == -1) continue; // Empty, or past the edge of what was loaded
          if (before != after) return false;
          known++;
        }
      return known > 0;
    }
  }

  void reset() {
    history.clear();
    parked = null;
    marker = null;
    zeroHpSeen = false;
  }

  /**
   * The player left the scene. A clip in progress ends here. Otherwise the recording is set aside, in case the
   * player is still in the same place after a load, or turns out to have died just before.
   */
  void leave(long now) {
    if (marker != null) {
      end = Math.min(end, Math.max(marker.time + 1, now));
    } else if (!history.isEmpty()) {
      parked = history;
      parkedAt = now;
      history = new ArrayDeque<>();
    }
  }

  /** The player died, but had already left the scene. Marks the last moment before that. */
  void diedBeforeLeaving(long now) {
    if (marker != null || parked == null || now - parked.getLast().time > LATE_DEATH_MILLIS) return;
    history = parked;
    parked = null;
    Observation last = history.removeLast();
    marker = new Observation(last.time, last.sample, snapshot(last.state, 0, false));
    zeroHpSeen = true;
    history.addLast(marker);
    end = Math.min(marker.time + AFTER, Math.max(marker.time + 1, parkedAt));
  }

  /** Picks up what was set aside, if it belongs with this sample. True if that already covers this death. */
  private boolean resume(long now, Sample sample) {
    if (parked == null || marker != null) return false;
    Observation last = parked.getLast();
    if (now - last.time > BEFORE) {
      parked = null;
    } else if (history.isEmpty() && last.resumes(sample)) {
      history = parked;
      parked = null;
    } else if (sample.death && (sample.state.hp > 0 || last.state.hp == 0) && last.sample.name.equals(sample.name)) {
      // Alive again, or dead since before the move, so it didn't happen here
      diedBeforeLeaving(now);
      return marker != null;
    }
    return false;
  }

  boolean recording() { return marker != null; }

  boolean ready(long now) { return marker != null && now >= end; }

  void sample(long now, Sample sample) {
    if (marker != null && now >= end) return;
    Observation last = history.peekLast();
    if (last != null && !last.continues(sample)) {
      leave(now);
      if (marker != null) return;
    }
    if (resume(now, sample)) return;
    boolean clampZero = sample.death;
    if (marker != null && marker.sample.death) {
      if (sample.state.hp == 0) {
        zeroHpSeen = true;
      } else if (!zeroHpSeen && now - marker.time < HP_SYNC_MILLIS) {
        clampZero = true;
      }
    }
    State state = clampZero ? snapshot(sample.state, 0, false) : sample.state;
    Observation event = new Observation(now, sample, state);
    if (marker == null && (sample.death || sample.test)) {
      marker = event;
      zeroHpSeen = sample.death && sample.state.hp == 0;
      end = now + AFTER;
      parked = null;
    }
    if (marker == null) {
      long start = now - BEFORE;
      while (history.size() > 1) {
        Iterator<Observation> samples = history.iterator();
        samples.next();
        // Keep every event on the boundary plus one previous pose for interpolation.
        if (samples.next().time >= start) break;
        history.removeFirst();
      }
    }
    if (history.size() >= ReplayClip.MAX_FRAMES - 1) {
      // Shed ordinary motion before a burst can displace the death or a scene transition.
      Observation previous = null;
      Iterator<Observation> it = history.iterator();
      while (it.hasNext()) {
        Observation candidate = it.next();
        if (previous != null && candidate != marker && candidate.state.hit == null
            && candidate.state.shot == null && candidate.sample.crowdShot == null
            && previous.state.visible == candidate.state.visible && previous.state.hp == candidate.state.hp
            && previous.sample.look.sameAs(candidate.sample.look)) {
          it.remove();
          break;
        }
        previous = candidate;
      }
      if (history.size() >= ReplayClip.MAX_FRAMES - 1) {
        if (event != marker) return;
        history.removeFirst();
      }
    }
    history.addLast(event);
  }

  /** Call once {@link #ready}. Starts a new recording. */
  ReplayClip finish() {
    long start = marker.time - BEFORE;
    ReplayClip clip = new ReplayClip();
    clip.revision = marker.sample.revision;
    clip.duration = (int) (end - start);
    clip.origin = new ReplayClip.Location(0, marker.sample.plane, marker.state.actor.x, marker.state.actor.y,
        marker.sample.chunks);
    OverheadData icons = new OverheadData();
    icons.player = new int[0][];
    icons.npc = new int[0][];
    boolean expanded = history.stream().anyMatch(event -> event.time >= start
        && (event.sample.crowdShot != null || hasCrowd(event.sample.crowd)));
    ReplayCrowd.Observation[] previousCrowd = null;
    ReplayLoot.Recorder loot = new ReplayLoot.Recorder();
    Observation seed = null;
    for (Observation event : history) {
      if (event.time < start) {
        seed = event;
        continue;
      }
      if (event.time > end) break;
      if (seed != null && event.time > start) {
        icons = add(clip, seed, start, icons, loot);
        if (expanded) previousCrowd = addCrowd(clip, seed, start, previousCrowd);
      }
      seed = null;
      icons = add(clip, event, start, icons, loot);
      if (expanded) previousCrowd = addCrowd(clip, event, start, previousCrowd);
    }
    // At the actor/outfit limit a target can be missing. Lose only that splat, never
    // the whole recording, and do not modify states shared by simultaneous PKs.
    for (int i = 0; i < clip.frames.size(); i++) {
      ReplayClip.Frame f = clip.frames.get(i);
      if (f.state.hitPlayer < 0) continue;
      int at = clip.crowd.frameAt(f.time);
      if (clip.crowd.playerIndex(at, f.state.hitPlayer) >= 0
          && clip.sceneAt(clip.crowd.frames.get(at).time) == clip.sceneAt(f.time)) continue;
      State clean = snapshot(f.state, f.state.hp, false);
      clean.hit = null;
      clean.hitPlayer = -1;
      clip.frames.set(i, new ReplayClip.Frame(f.time, f.look, clean));
    }
    clip.loot.finish();
    clip.availableFrom = clip.frames.get(0).time;
    reset();
    return clip;
  }

  private static OverheadData add(ReplayClip clip, Observation event, long start, OverheadData icons,
      ReplayLoot.Recorder loot) {
    int outfit = outfit(clip, event.sample.look, ReplayClip.MAX_LOOKS);
    int time = (int) Math.max(0, event.time - start);
    State state = event.state;
    if (event.time < start) state = snapshot(state, state.hp, true);
    clip.frames.add(new ReplayClip.Frame(time, outfit, state));
    loot.observe(clip, time, event.sample.loot);
    clip.arena.observe(time, event.sample.arena);
    if (event.sample.overheads.changedFrom(icons)) {
      icons = event.sample.overheads;
      int last = clip.overheads.size() - 1;
      if (last >= 0 && clip.overheads.get(last).time == time) clip.overheads.remove(last);
      clip.overheads.add(new ReplayClip.Overheads(time, icons));
    }
    return icons;
  }

  private static boolean hasCrowd(ReplayCrowd.Observation[] crowd) {
    return crowd != null && (crowd.length > 1 || (crowd.length == 1 && crowd[0].look != null));
  }

  private static int outfit(ReplayClip clip, CacheRequest.Look look, int limit) {
    int index = 0;
    while (index < clip.looks.size() && !look.sameAs(clip.looks.get(index))) index++;
    if (index < clip.looks.size()) return index;
    if (index >= limit) return -1;
    clip.looks.add(look);
    return index;
  }

  private static ReplayCrowd.Observation[] addCrowd(ReplayClip clip, Observation event, long start,
      ReplayCrowd.Observation[] previous) {
    int time = (int) Math.max(0, event.time - start);
    ReplayCrowd.Observation[] current = event.sample.crowd;
    List<ReplayCrowd.Frame> frames = clip.crowd.frames;
    if (current != null && current != previous && (current.length > 0 || !frames.isEmpty())) {
      // Animation and projectile events may arrive much faster than the regular 100 ms clock.
      // Keep one pose per interval and scene, but still collect every fight and every shot.
      int last = frames.isEmpty() ? -1 : frames.get(frames.size() - 1).time;
      boolean record = last < 0 || last == time || last / ReplayCrowd.SAMPLE_MS != time / ReplayCrowd.SAMPLE_MS
          || clip.sceneAt(last) != clip.sceneAt(time);
      // The first hit can arrive between roster samples. Include the newly observed
      // player in this bucket without using an extra frame per hit.
      int newTarget = !record && event.state.hitPlayer >= 0
          && clip.crowd.playerIndex(frames.size() - 1, event.state.hitPlayer) < 0 ? event.state.hitPlayer : -1;
      List<Member> members = record ? new ArrayList<>(current.length) : null;
      for (ReplayCrowd.Observation observation : current) {
        if (!record && (newTarget < 0 || newTarget != observation.key || observation.look == null)) continue;
        int model = observation.npc;
        if (observation.look != null) {
          int index = outfit(clip, observation.look, ReplayClip.MAX_LOOKS - RESERVED_LOOKS);
          if (index < 0) continue;
          model = ~index;
        }
        Member member = new Member(observation.key, model, observation.actor);
        if (record) members.add(member);
        else {
          Member[] prior = frames.get(frames.size()-1).members;
          int players = 0;
          for (Member m : prior) if (m.model < 0) players++;
          if (players < ReplayCrowd.PLAYER_LIMIT) {
            Member[] merged = java.util.Arrays.copyOf(prior, prior.length+1);
            merged[prior.length] = member;
            frames.set(frames.size()-1, new ReplayCrowd.Frame(last, merged));
          }
        }
      }
      if (last == time) {
        retainHitPlayers(clip, time, members);
        frames.remove(frames.size() - 1);
      }
      if (record && frames.size() < ReplayCrowd.MAX_SNAPSHOTS)
        frames.add(new ReplayCrowd.Frame(time, members.toArray(new Member[0])));
    }
    if (event.time >= start && event.sample.crowdShot != null && clip.crowd.shots.size() < ReplayCrowd.MAX_SHOTS)
      clip.crowd.shots.add(event.sample.crowdShot.at(time));
    return current;
  }

  // A despawn or roster refresh can follow a hitsplat in the same millisecond.
  // Keep only the missing hit recipients for that pose, never across a scene cut.
  private static void retainHitPlayers(ReplayClip clip, int time, List<Member> members) {
    if (time > 0 && clip.sceneAt(time - 1) != clip.sceneAt(time)) return;
    int last = clip.crowd.frames.size() - 1;
    for (int i = clip.frames.size() - 2; i >= 0; i--) {
      ReplayClip.Frame f = clip.frames.get(i);
      if (f.time != time) break;
      int key = f.state.hitPlayer;
      if (key < 0) continue;
      int index = clip.crowd.playerIndex(last, key);
      if (index < 0) continue;
      int players = 0;
      boolean present = false;
      for (Member member : members) {
        if (member.key == key) present = true;
        if (member.model < 0) players++;
      }
      if (players >= ReplayCrowd.PLAYER_LIMIT) break;
      if (!present) members.add(clip.crowd.frames.get(last).members[index]);
    }
  }
}
