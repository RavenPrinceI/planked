package com.planked.replay;

import static org.junit.Assert.assertEquals;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.image.BufferedImage;
import java.util.List;
import org.junit.Test;

/** When a clip ends, and what it says there. */
public class ReplayVideoTest {
  /** One sample a second, with no hitpoints left from the given time. */
  private static ReplayClip clip(int duration, int noHitpointsFrom) {
    ReplayClip clip = new ReplayClip();
    clip.duration = duration;
    for (int t = 0; t <= duration; t += 1000) {
      ReplayCapture.State state = new ReplayCapture.State();
      state.visible = true;
      state.hp = t >= noHitpointsFrom ? 0 : 50;
      clip.frames.add(new ReplayClip.Frame(t, 0, state));
    }
    return clip;
  }

  @Test public void diesWhenHitpointsRunOut() {
    assertEquals(8_000, clip(14_000, 8_000).deathTime());
    assertEquals(10_000, clip(14_000, 10_000).deathTime());
    assertEquals("a test clip has no death", 10_000, clip(14_000, 99_000).deathTime());
  }

  @Test public void stopsBeforeARespawn() {
    ReplayClip clip = clip(14_000, 10_000);
    assertEquals(14_000, clip.lastMoment());
    clip.frames.get(13).state.hp = 99;
    assertEquals(12_000, clip.lastMoment());
    assertEquals(14_000, clip(14_000, 99_000).lastMoment());
  }

  @Test public void wrapsLongLinesWithoutLosingWords() {
    FontMetrics fm = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics()
        .getFontMetrics(new Font(Font.DIALOG, Font.PLAIN, 12));
    String text = "you fight like a 2005 account with 2025 gear";
    assertEquals(List.of("gg"), ReplayVideo.wrap(" gg ", fm, 1));
    List<String> lines = ReplayVideo.wrap(text, fm, fm.stringWidth("you fight like a 2005"));
    assertEquals("you fight like a 2005", lines.get(0));
    assertEquals(text, String.join(" ", lines));
  }
}
