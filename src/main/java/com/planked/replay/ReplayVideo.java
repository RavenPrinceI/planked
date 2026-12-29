package com.planked.replay;

import com.planked.VideoSource;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.awt.image.Raster;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.runelite.api.Client;
import net.runelite.client.callback.ClientThread;

/** Redraws a recorded clip in 3D, one video frame at a time. */
public final class ReplayVideo implements VideoSource {
  private static final Color SHADE = new Color(0, 0, 0, 0xA0);
  private static final int[] RGB_MASKS = {0xff0000, 0xff00, 0xff};
  private static final Color INSULT = new Color(0xFFD000);
  /** Milliseconds from death to the insult and death count, and to the end of a clip that has either. */
  private static final int TEXT_AFTER = 1000, TEXT_END = 4000, SLAM = 160;
  private final ReplayClip clip;
  private final String insult, count;
  private final int death, hold, end;
  private final ReplayScene scene;
  private final ReplayRaster raster = new ReplayRaster();
  private final BufferedImage image;
  private final Font font;
  private final int fps;

  private ReplayVideo(ReplayClip clip, String insult, String count, int fps, Font font) {
    this.clip = clip;
    this.insult = insult;
    this.count = count;
    boolean plain = insult.isEmpty() && count.isEmpty();
    // With something to read, a clip cut short by a respawn stays on its last moment long enough to read it
    death = clip.deathTime();
    hold = plain ? clip.duration : clip.lastMoment();
    end = plain ? clip.duration : Math.max(clip.duration, death + TEXT_END);
    this.fps = fps;
    this.font = font;
    scene = new ReplayScene(clip);
    // Text is drawn straight onto the renderer's own pixels
    image = new BufferedImage(new java.awt.image.DirectColorModel(24, 0xff0000, 0xff00, 0xff),
        Raster.createPackedRaster(new DataBufferInt(raster.rgb, raster.rgb.length),
            ReplayRaster.WIDTH, ReplayRaster.HEIGHT, ReplayRaster.WIDTH, RGB_MASKS, null), false, null);
  }

  /**
   * Collects models from the game's cache, a couple of milliseconds per tick on the game thread, then hands over
   * the video on the worker. Gives null if the player's model could not be loaded.
   */
  public static void load(ReplayClip clip, boolean followCamera, String insult, String count, int fps, Font font, Client client, ClientThread game,
      FrameTimer cost, Executor worker, BooleanSupplier running, Consumer<ReplayVideo> done) {
    clip.followCamera = followCamera;
    worker.execute(() -> {
      ReplayVideo video = new ReplayVideo(clip, insult, count, fps, font);
      CacheRequest request = video.scene.assets();
      game.invokeLater(() -> {
        AssetJob job = new AssetJob(client, new SceneAssets(video.scene, worker, running, () -> {
          video.scene.prepareFlights();
          done.accept(video.scene.hasPlayerModel() ? video : null);
        }), request);
        game.invokeLater(() -> cost.time(job));
      });
    });
  }

  /** Runs a step and records how long it held up the game. */
  public interface FrameTimer {
    boolean time(BooleanSupplier step);
  }

  @Override public int width() { return ReplayRaster.WIDTH; }

  @Override public int height() { return ReplayRaster.HEIGHT; }

  @Override public int count() { return Math.max(1, (end - clip.availableFrom) * fps / 1000); }

  @Override public void read(int index, int[] argb) {
    int time = (int) Math.min(end, clip.availableFrom + index * 1000L / fps);
    scene.renderPixels(raster, Math.min(hold, time));
    caption(time);
    if (time >= death + TEXT_AFTER) verdict(time - death - TEXT_AFTER);
    System.arraycopy(raster.rgb, 0, argb, 0, argb.length);
  }

  /** The insult slams in along the top, clear of the player in the middle, with the death count below it. */
  private void verdict(int age) {
    Graphics2D g = image.createGraphics();
    int y = insult.isEmpty() ? 0 : insult(g, age);
    if (!count.isEmpty() && (insult.isEmpty() || age >= SLAM)) {
      g.setFont(font.deriveFont(font.getSize2D() * 2));
      FontMetrics fm = g.getFontMetrics();
      text(g, count, y + (y == 0 ? fm.getHeight() / 2 : 0) + fm.getAscent(), 2, Color.WHITE);
    }
    g.dispose();
  }

  /** Returns where the text ends. */
  private int insult(Graphics2D g, int age) {
    int room = ReplayRaster.WIDTH * 9 / 10, size = 4;
    List<String> lines;
    do {
      g.setFont(font.deriveFont(font.getSize2D() * --size));
      lines = wrap(insult, g.getFontMetrics(), room);
    } while (lines.size() > 2 && size > 1);
    // The game's font is made of whole pixels, so it is drawn without smoothing
    g.setFont(font.deriveFont(font.getSize2D() * size * (1 + Math.max(0, 1 - age / (float) SLAM))));
    FontMetrics fm = g.getFontMetrics();
    int y = fm.getHeight() / 2 + fm.getAscent();
    for (String line : lines) {
      text(g, line, y, size, INSULT);
      y += fm.getHeight();
    }
    return y - fm.getAscent();
  }

  private static void text(Graphics2D g, String line, int y, int shadow, Color color) {
    int x = (ReplayRaster.WIDTH - g.getFontMetrics().stringWidth(line)) / 2;
    g.setColor(Color.BLACK);
    g.drawString(line, x + shadow, y + shadow);
    g.setColor(color);
    g.drawString(line, x, y);
  }

  static List<String> wrap(String text, FontMetrics fm, int width) {
    List<String> lines = new ArrayList<>();
    String line = "";
    for (String word : text.trim().split("\\s+")) {
      String longer = line.isEmpty() ? word : line + " " + word;
      if (!line.isEmpty() && fm.stringWidth(longer) > width) {
        lines.add(line);
        line = word;
      } else {
        line = longer;
      }
    }
    lines.add(line);
    return lines;
  }

  private void caption(int time) {
    ReplayCapture.State state = clip.frames.get(clip.frameAt(Math.min(hold, time))).state;
    Graphics2D g = image.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    g.setFont(font);
    FontMetrics fm = g.getFontMetrics();
    int pad = fm.getHeight() / 3, bar = fm.getHeight() + pad * 2;
    int baseline = ReplayRaster.HEIGHT - bar + pad + fm.getAscent();
    g.setColor(SHADE);
    g.fillRect(0, ReplayRaster.HEIGHT - bar, ReplayRaster.WIDTH, bar);
    String hp = "HP " + state.hp + "/" + state.max_hp;
    g.setColor(new Color(0xFF5B4A));
    g.drawString(hp, pad * 2, baseline);
    g.setColor(new Color(0x7FD6FF));
    g.drawString("Prayer " + state.prayer, pad * 6 + fm.stringWidth(hp), baseline);
    double seconds = (time - clip.eventTime()) / 1000.0;
    String clock = String.format(Locale.ROOT, "%+.1fs", seconds);
    g.setColor(Color.WHITE);
    g.drawString(clock, ReplayRaster.WIDTH - pad * 2 - fm.stringWidth(clock), baseline);
    g.dispose();
  }
}
